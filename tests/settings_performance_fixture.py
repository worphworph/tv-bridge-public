"""Synthetic source anchors for settings performance overlay (real upstream is independently verified)."""
from pathlib import Path
ANCHORS = {'view/SettingsRowsView.kt': ['    fun render(sections: List<Section>) {', '    private var structure: List<Pair<String?, List<String>>> = emptyList()',
                              '        val shown = HashSet<String>()\n'
                              '        for (section in sections) for (row in section.rows) {\n'
                              '            shown += row.id\n'
                              '            var holder = holders[row.id]\n'
                              '            if (holder == null || !holder.accepts(row)) {\n'
                              '                holder = createHolder(row)\n'
                              '                holders[row.id] = holder\n'
                              '            }\n'
                              '            holder.bind(row)\n'
                              '        }\n'
                              '        holders.keys.retainAll(shown)\n'
                              '        val newStructure = sections.map { section -> section.title to '
                              'section.rows.map { it.id } }\n'
                              '        if (newStructure == structure) return\n'
                              '        structure = newStructure\n'
                              '        //the focused row is taken out with the others and gets the focus '
                              'back\n'
                              '        val focusedId = holders.entries.firstOrNull { '
                              'it.value.view.hasFocus() }?.key\n'
                              '        val focusedChild = holders[focusedId]?.view?.findFocus()\n'
                              '        for (holder in holders.values) (holder.view.parent as? '
                              'ViewGroup)?.removeView(holder.view)\n'
                              '        removeAllViews()',
                              '                val title = inflater.inflate(R.layout.view_settings_group, '
                              'this, false) as TextView',
                              '        if (focusedChild != null && focusedChild.isAttachedToWindow) {',
                              '        abstract fun accepts(row: Row): Boolean',
                              'segment.setOnClickListener { callback.choose(row.key, i) }'],
 'view/SettingsRowsViewTest.kt': ['    private fun field(text: String, busy: Boolean)'],
 'view/SettingsScreenView.kt': ['    private var shownPage: Category? = null',
                                'row.setOnFocusChangeListener { _, focused -> if (focused) '
                                'navigator.open(category) }',
                                '                navigator.open(category)\n'
                                '                vb.vRows.firstFocusable()?.requestFocus()',
                                '        vb.vRows.commitFields()\n        popupMenu.hide()',
                                '        val next = FocusFinder.getInstance().findNextFocus(this, focused, '
                                'direction)\n'
                                '        if (focused != null && inRail(focused) && direction == towardCard) '
                                '{',
                                '        if (focused != null && inCard(focused) && (next == null || '
                                '!inCard(next))) {',
                                '    private fun render(screen: SettingsNavigator.Screen) {',
                                '        navigator.onHidden()',
                                '            view.isActivated = item.category == screen.page',
                                '            badge.text = item.badge',
                                '        vb.tvCategoryTitle.text = page?.let { context.getString(it.title) '
                                '}']}
def augment(root):
    base = root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    tests = root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main'
    for name, snippets in ANCHORS.items():
        path = (tests if name.endswith('Test.kt') else base)/name
        path.parent.mkdir(parents=True, exist_ok=True)
        text = path.read_text() if path.exists() else ''
        for snippet in snippets:
            if snippet not in text:
                text += '\n' + snippet + '\n'
        path.write_text(text)
def verify(root):
    base = root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    settings=(base/'AppSettings.kt').read_text()
    screen=(base/'view/SettingsScreenView.kt').read_text()
    rows=(base/'view/SettingsRowsView.kt').read_text()
    assert 'private val bridgeColorProfiles by lazy' in settings
    assert 'bridgeColorProfiles.state().working' in settings
    assert 'postDelayed(pagePreview, 90L)' in screen and '?.key?.let(::openCategoryNow)' in screen
    assert 'railPreview.render(screen.page)' in screen
    assert 'categoryViews[activatedPage]?.isActivated = false' in screen
    assert 'categoryViews[next]?.isActivated = true' in screen
    assert 'railPreview.blur(category)' in screen and 'railPreview.reset()' in screen
    assert 'view.isActivated = item.category == screen.page' not in screen
    assert 'bindIfChanged' in rows and 'holder !is FieldHolder' in rows
    assert 'callback.choose((this.row as Row.Choice).key, i)' in rows
