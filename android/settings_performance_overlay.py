"""Minimise settings focus work while preserving the existing native form."""
def apply(root, here):
    base = root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    tests = root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main'
    def edit(path, pairs):
        s = path.read_text()
        for old,new in pairs:
            assert s.count(old)==1, (str(path),old[:100],s.count(old))
            s=s.replace(old,new,1)
        path.write_text(s)

    edit(base/'AppSettings.kt',[
        ('    override val bridgeColorsAvailable: Boolean get() = BridgeNativeColors.available()',
         '    private val bridgeColorProfiles by lazy { BridgeColorProfiles(config.prefs) }\n    override val bridgeColorsAvailable: Boolean get() = BridgeNativeColors.available()'),
        ('get() = BridgeColorProfiles(config.prefs).state().fingerprint','get() = bridgeColorProfiles.state().fingerprint'),
        ('get() = BridgeColorProfiles(config.prefs).state().name','get() = bridgeColorProfiles.state().name'),
        ('?.let { BridgeColorProfiles(config.prefs).state().working[it] }','?.let { bridgeColorProfiles.state().working[it] }'),
    ])
    edit(base/'view/SettingsScreenView.kt',[
        ('    private var shownPage: Category? = null', """    private var shownPage: Category? = null
    // The rail follows focus immediately, independently of the coalesced card.
    // Observer renders from the current page cannot reactivate a stale category.
    private val railPreview = com.phlox.tvwebbrowser.activity.main.BridgeSettingsRailPreview<Category>()
    private var activatedPage: Category? = null
    private fun updateRailActivation() {
        val next = railPreview.active
        if (next == activatedPage) return
        categoryViews[activatedPage]?.isActivated = false
        activatedPage = next
        categoryViews[next]?.isActivated = true
    }
    private val pagePreview = Runnable {
        val target = railPreview.takePending()
        if (target != null) {
            if (isAttachedToWindow && isOpen && categoryViews[target]?.hasFocus() == true)
                navigator.open(target)
            else if (railPreview.blur(target)) updateRailActivation()
        }
    }
    private fun cancelCategoryPreview() {
        removeCallbacks(pagePreview)
        railPreview.cancelPending()
    }
    private fun previewCategory(category: Category) {
        cancelCategoryPreview()
        val needsPreview = railPreview.focus(category, navigator.page)
        updateRailActivation()
        if (needsPreview) postDelayed(pagePreview, 90L)
    }
    private fun leaveCategory(category: Category) {
        // Android may report the previous row losing focus after the new row
        // gained focus. A stale blur must not cancel the newer target.
        if (railPreview.blur(category)) {
            removeCallbacks(pagePreview)
            updateRailActivation()
        }
    }
    private fun openCategoryNow(category: Category) {
        cancelCategoryPreview()
        navigator.open(category)
    }"""),
        ('row.setOnFocusChangeListener { _, focused -> if (focused) navigator.open(category) }',
         'row.setOnFocusChangeListener { _, focused ->\n                if (focused) previewCategory(category) else leaveCategory(category)\n            }'),
        ('                navigator.open(category)\n                vb.vRows.firstFocusable()?.requestFocus()',
         '                openCategoryNow(category)\n                vb.vRows.firstFocusable()?.requestFocus()'),
        ('        vb.vRows.commitFields()\n        popupMenu.hide()',
         '        cancelCategoryPreview()\n        vb.vRows.commitFields()\n        popupMenu.hide()'),
        ('        val next = FocusFinder.getInstance().findNextFocus(this, focused, direction)\n        if (focused != null && inRail(focused) && direction == towardCard) {',
         '''        if (focused != null && inRail(focused) && direction == towardCard) {
            categoryViews.entries.firstOrNull { it.value === focused || isDescendant(it.value, focused) }
                ?.key?.let(::openCategoryNow)'''),
        ('        if (focused != null && inCard(focused) && (next == null || !inCard(next))) {',
         '        val next = FocusFinder.getInstance().findNextFocus(this, focused, direction)\n        if (focused != null && inCard(focused) && (next == null || !inCard(next))) {'),
        ('    private fun render(screen: SettingsNavigator.Screen) {',
         '    private fun render(screen: SettingsNavigator.Screen) {\n        railPreview.render(screen.page)\n        updateRailActivation()'),
        ('            view.isActivated = item.category == screen.page',''),
        ('        navigator.onHidden()', '        navigator.onHidden()\n        railPreview.reset()\n        updateRailActivation()'),
        ('            badge.text = item.badge','            if (badge.text.toString() != item.badge.orEmpty()) badge.text = item.badge'),
        ('        vb.tvCategoryTitle.text = page?.let { context.getString(it.title) }',
         '        val caption = page?.let { context.getString(it.title) }.orEmpty()\n        if (vb.tvCategoryTitle.text.toString() != caption) vb.tvCategoryTitle.text = caption'),
    ])
    edit(base/'view/SettingsRowsView.kt',[
        ('    fun render(sections: List<Section>) {', """    private var rendering = false
    private var pendingRender: List<Section>? = null
    fun render(sections: List<Section>) {
        pendingRender = sections
        if (rendering) return
        rendering = true
        try {
            while (true) {
                val next = pendingRender ?: break
                pendingRender = null
                renderCurrent(next)
            }
        } finally { rendering = false }
    }

    private fun renderCurrent(sections: List<Section>) {"""),
        ('    private var structure: List<Pair<String?, List<String>>> = emptyList()', '''    private var structure: List<Pair<String?, List<String>>> = emptyList()
    private val headers = ArrayList<TextView>()'''),
        ("""        val shown = HashSet<String>()
        for (section in sections) for (row in section.rows) {
            shown += row.id
            var holder = holders[row.id]
            if (holder == null || !holder.accepts(row)) {
                holder = createHolder(row)
                holders[row.id] = holder
            }
            BridgeAdaptiveMenus.bind(holder.view)
            holder.bind(row)
        }
        holders.keys.retainAll(shown)
        val newStructure = sections.map { section -> section.title to section.rows.map { it.id } }
        if (newStructure == structure) return
        structure = newStructure
        //the focused row is taken out with the others and gets the focus back
        val focusedId = holders.entries.firstOrNull { it.value.view.hasFocus() }?.key
        val focusedChild = holders[focusedId]?.view?.findFocus()
        for (holder in holders.values) (holder.view.parent as? ViewGroup)?.removeView(holder.view)
        removeAllViews()""",
         """        val rows = sections.flatMap { it.rows }
        val newStructure = sections.map { section -> section.title to section.rows.map { it.id } }
        if (newStructure == structure && rows.all { holders[it.id]?.accepts(it) == true }) {
            // Ordinary setting changes keep their native views/focus and never
            // rewrite unchanged controls. Fields retain upstream normalization.
            for (row in rows) holders.getValue(row.id).bindIfChanged(row)
            return
        }
        val focusedId = holders.entries.firstOrNull { it.value.view.hasFocus() }?.key
        val focusedChild = holders[focusedId]?.view?.findFocus()
        val old = LinkedHashMap(holders)
        val wanted = rows.mapTo(HashSet()) { it.id }
        // Only recycle compatible outgoing TV views for the NEXT category.
        // Never retain whole hidden categories or recycle editable fields across IDs.
        val available: MutableList<Holder> = if (touch) mutableListOf() else old.entries
            .filter { (id, holder) -> id !in wanted && holder !is FieldHolder && !holder.view.hasFocus() }
            .mapTo(ArrayList()) { it.value }
        val oldHeaders = if (touch) ArrayDeque<TextView>() else ArrayDeque(headers)
        headers.clear()
        structure = newStructure
        val next = LinkedHashMap<String, Holder>()
        for (row in rows) {
            val existing = old[row.id]?.takeIf { it.accepts(row) }
            val reused = if (existing == null && row !is Row.Field) available.firstOrNull { it.accepts(row) } else null
            reused?.let { available.remove(it) }
            next[row.id] = existing ?: reused ?: createHolder(row)
        }
        // Detach before a recycled holder is rebound; never commit another row's old field.
        for (holder in old.values) (holder.view.parent as? ViewGroup)?.removeView(holder.view)
        removeAllViews()
        holders.clear()
        holders.putAll(next)
        for (row in rows) holders.getValue(row.id).bindIfChanged(row)"""),
        ('                val title = BridgeAdaptiveMenus.inflate(inflater, R.layout.view_settings_group, this, false) as TextView',
         '''                val title = oldHeaders.removeFirstOrNull()
                    ?: BridgeAdaptiveMenus.inflate(inflater, R.layout.view_settings_group, this, false) as TextView
                headers.add(title)'''),
        ('        if (focusedChild != null && focusedChild.isAttachedToWindow) {',
         '        if (focusedChild != null && focusedId != null && holders[focusedId] === old[focusedId] && focusedChild.isAttachedToWindow) {'),
        ('        abstract fun accepts(row: Row): Boolean',
         '''        abstract fun accepts(row: Row): Boolean

        fun bindIfChanged(next: Row) {
            BridgeAdaptiveMenus.bind(view)
            if (!::row.isInitialized || row != next || this is FieldHolder) bind(next)
        }'''),
        ('segment.setOnClickListener { callback.choose(row.key, i) }',
         'segment.setOnClickListener { callback.choose((this.row as Row.Choice).key, i) }'),
    ])

    # Add real Android JVM regression source; only CI can execute this suite.
    edit(tests/'view/SettingsRowsViewTest.kt',[
        ('    private fun field(text: String, busy: Boolean)', '''    @Test
    fun reusingCompatibleActionsAcrossPagesUsesNewIdentityAndDoesNotWriteOnFocus() {
        fun page(key: Key) = listOf(Section("Section", listOf(Row.Action(key, "Action", null, "Open"))))
        rows.render(page(Key.BRIDGE_COLOR_PROFILES))
        idle()
        val first = rows.findViewById<View>(R.id.btnAction)
        first.performClick()
        assertEquals(listOf("act BRIDGE_COLOR_PROFILES"), log)
        // Move focus out of the outgoing panel before changing rail category.
        rows.isFocusableInTouchMode = true
        assertTrue(rows.requestFocus())
        rows.render(page(Key.BRIDGE_COLOR_RESET))
        idle()
        val second = rows.findViewById<View>(R.id.btnAction)
        org.junit.Assert.assertSame(first, second)
        second.performClick()
        assertEquals(listOf("act BRIDGE_COLOR_PROFILES", "act BRIDGE_COLOR_RESET"), log)
        rows.render(page(Key.BRIDGE_COLOR_RESET))
        org.junit.Assert.assertSame(second, rows.findViewById<View>(R.id.btnAction))
    }

    private fun field(text: String, busy: Boolean)'''),
    ])
    for name in ('BridgeSettingsMemo.kt',):
        (base/name).write_bytes((here/name).read_bytes())
    (tests/'BridgeSettingsMemoTest.kt').write_bytes((here/'BridgeSettingsMemoTest.kt').read_bytes())
