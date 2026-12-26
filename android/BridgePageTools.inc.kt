    private var bridgeContextTab: BrowserTab? = null
    private var bridgeContextUrl: String? = null
    private var bridgeContextX = 0
    private var bridgeContextY = 0
    private var bridgeContextAt = 0L
    private var bridgeContextHandled = false
    private var bridgeContextJob: Job? = null

    // Native focus navigation for the two bars; no second synthetic pointer.
    private fun bridgeBarKey(event: KeyEvent): Boolean {
        if (!vb.rlActionBar.isVisible) return false
        val arrows = setOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A)
        if (menuOverlayClosing) return event.keyCode in arrows
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return false
        val focused = activity.currentFocus ?: return false
        if (bridgePageTools.hasFocus() && event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            vb.vActionBar.focusOnOpen()
            return true
        }
        if (vb.rlActionBar.hasFocus() && !vb.vActionBar.isEditingAddress() &&
            event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && bridgePageTools.isShown) {
            val next = focused.focusSearch(View.FOCUS_DOWN)
            var parent: android.view.ViewParent? = next?.parent
            while (parent != null) {
                if (parent === vb.rlActionBar) return false
                parent = parent.parent
            }
            if (next !== vb.rlActionBar &&
                listOf(vb.vFindBar, vb.vSitePanel, vb.vTabMenu, vb.vPopupMenu,
                    vb.vBookmarksPanel, vb.vDownloadsPanel, vb.vVideosPanel,
                    vb.vDownloadsScreen, vb.vHistoryScreen, vb.vSendScreen,
                    vb.vSettingsScreen, vb.vPlayerScreen, vb.vVideoChoice).none { it.isVisible }) {
                return bridgePageTools.getChildAt(0)?.requestFocus() == true
            }
        }
        return false
    }

    // Only harmless chrome is dismissed automatically; preserve editor, modal and player ownership.
    override fun bridgePreparePageInput(): String {
        if (!activity.hasWindowFocus() || fullscreen || vb.vPlayerScreen.isOpen ||
            vb.vVideoChoice.isOpen || videoMode.isActive || vb.vActionBar.isEditingAddress() ||
            listOf(vb.vFindBar, vb.vDownloadsScreen, vb.vHistoryScreen, vb.vSendScreen,
                vb.vSettingsScreen, vb.vCursorMenu, vb.progressBarGeneric).any { it.isVisible }) return "blocked"
        if (bridgeDrawer?.opened == true) bridgeCloseDrawer(false)
        // Do not dispatch a page command during the exit animation: the bar
        // still owns focus until hideMenuOverlay's completion restores the page.
        if (menuOverlayClosing) return "closing"
        if (vb.rlActionBar.isVisible) {
            hideMenuOverlay()
            return "closing"
        }
        return if (isPageUnderOverlay() || takesDpad()) "blocked" else "ready"
    }

    override fun bridgeReaderReady(): Boolean =
        !isPageUnderOverlay() && !takesDpad() && !fullscreen && !menuOverlayClosing

    private fun bridgeStartReader() {
        val playing = host.bridgeReaderPlaying()
        showPage()
        if (playing) host.bridgeReaderToggle() else host.bridgeReadPage()
    }

    // One native choice per recent tab/page; never let a page flood modal dialogs.
    private val bridgePopupPromptAt = java.util.WeakHashMap<BrowserTab, Long>()
    private var bridgePopupPromptOpen = false

    private fun bridgeOfferPopupPermission(event: com.phlox.tvwebbrowser.browser.BrowserUiEvent.PopupBlocked): Boolean {
        val tab = event.tab ?: return false
        val url = event.pageUrl ?: return false
        val origin = runCatching { BridgeVault.pageOrigin(url) }.getOrNull() ?: return false
        if (policy.kids || tab.incognito || !BridgeRuntime.readerAllowed(activity)) return false
        fun valid() = controller.currentTab.value === tab && tab.url == url &&
            !policy.kids && !tab.incognito && !activity.isFinishing && !activity.isDestroyed &&
            !fullscreen && !takesDpad() && !isPageUnderOverlay()
        if (!valid() || !activity.hasWindowFocus() || bridgePopupPromptOpen) return false
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - (bridgePopupPromptAt[tab] ?: -60000L) < 60000L) return false
        bridgePopupPromptAt[tab] = now
        val kind = if (event.windowRequest) "popups" else "dialogs"
        val title = if (event.windowRequest) "Zablokowano wyskakujące okno" else "Zablokowano komunikat strony"
        val subject = if (event.windowRequest) "Ponów logowanie lub otwieranie okna po zezwoleniu." else "Ponów czynność po zezwoleniu."
        val deadline = now + 30000L
        val choices = arrayOf("Zezwól na 5 minut", "Zezwól zawsze dla tej strony", "Pozostaw zablokowane")
        var choice = -1
        val dialog = android.app.AlertDialog.Builder(activity)
            .setTitle(title + "\n" + origin + "\n" + subject)
            .setItems(choices) { _, which -> choice = which }
            .setNegativeButton("Anuluj", null)
            .create()
        bridgePopupPromptOpen = true
        BridgeRuntime.showProtected(activity, dialog) {
            bridgePopupPromptOpen = false
            if (choice !in 0..1 || !valid() ||
                android.os.SystemClock.elapsedRealtime() >= deadline) return@showProtected
            if (choice == 0) {
                BridgeSiteLeases.grant(tab,origin,kind,300)
                controller.bridgeRefreshSitePolicy()
                android.widget.Toast.makeText(activity, "Zezwolono na 5 minut. Ponów czynność.", android.widget.Toast.LENGTH_LONG).show()
                lifecycleScope.launch {
                    kotlinx.coroutines.delay(300100L)
                    controller.bridgeRefreshSitePolicy()
                }
            } else lifecycleScope.launch {
                if (valid() && android.os.SystemClock.elapsedRealtime() < deadline) {
                    controller.changePopupBlockingLevel(com.phlox.tvwebbrowser.model.HostConfig.POPUP_BLOCK_NONE, tab)
                    android.widget.Toast.makeText(activity, "Zezwolono dla tej strony. Ponów czynność.", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
        return true
    }

    private fun bridgeShowFilterLists() {
        val tab = controller.currentTab.value ?: return
        if (policy.kids || tab.incognito || !BridgeRuntime.readerAllowed(activity)) return
        val service = com.phlox.tvwebbrowser.TVBro.container.adBlock
        val catalog = com.phlox.tvwebbrowser.browser.adblock.FilterListCatalog
        val state = service.status.value
        if (!state.loaded || state.updating) {
            android.widget.Toast.makeText(activity, "Listy filtrów są aktualizowane", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val savedSelection = state.lists.filter { it.enabled && catalog.find(it.id) != null }.map { it.id }.toSet()
        val selected = savedSelection.toMutableSet()
        val savedCustom = state.customSources
        val custom = savedCustom.toMutableList()
        val density = activity.resources.displayMetrics.density
        fun dp(n: Int) = (n*density+.5f).toInt()
        fun valid() = !policy.kids && !tab.incognito && !activity.isFinishing && !activity.isDestroyed &&
            controller.currentTab.value === tab
        fun column() = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(20),dp(8),dp(20),dp(8))
            descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        fun theme(attr: Int, fallback: Int): Int {
            val value = android.util.TypedValue()
            if (!activity.theme.resolveAttribute(attr,value,true)) return fallback
            return if (value.resourceId != 0) runCatching { activity.getColor(value.resourceId) }.getOrDefault(fallback)
                else value.data
        }
        // Explicit high-contrast focus border; the checked mark is independent of D-pad focus.
        fun style(control: android.widget.TextView) {
            val base = theme(R.attr.tbColorDsControl,0xff20242a.toInt()) or 0xff000000.toInt()
            val focus = theme(R.attr.tbColorDsControlFocused,0xff36597c.toInt()) or 0xff000000.toInt()
            fun ink(c: Int) = if (androidx.core.graphics.ColorUtils.calculateLuminance(c) > 0.179) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            val preferred = theme(R.attr.tbColorDsFocus,android.graphics.Color.WHITE) or 0xff000000.toInt()
            val outline = if (androidx.core.graphics.ColorUtils.calculateContrast(preferred,focus) >= 3.0) preferred else ink(focus)
            fun shape(color: Int, stroke: Int?) = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(5).toFloat()
                setColor(color)
                if(stroke != null) setStroke(dp(3),stroke)
            }
            control.backgroundTintList = null
            control.background = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused),shape(focus,outline))
                addState(intArrayOf(),shape(base,null))
            }
            val colors = android.content.res.ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf(android.R.attr.state_focused),intArrayOf()),
                intArrayOf(0xff777777.toInt(),ink(focus),ink(base)))
            control.setTextColor(colors)
            if (control is android.widget.CompoundButton) control.buttonTintList = colors
            if (control is android.widget.EditText) control.setHintTextColor(colors)
            control.setPadding(dp(12),dp(5),dp(12),dp(5))
            control.minHeight = dp(48)
            control.isFocusable = true
            if (control.id == View.NO_ID) control.id = View.generateViewId()
        }
        fun isDirty() = selected != savedSelection || custom != savedCustom
        fun button(label: String) = android.widget.Button(activity).apply { text = label; isAllCaps = false; textSize = 15f }
        fun label(textValue: String) = android.widget.TextView(activity).apply { text = textValue; textSize = 14f; setPadding(dp(8),dp(8),dp(8),dp(8)) }
        lateinit var showMain: () -> Unit
        var focusCustomId: String? = null

        fun showEditor(existing: com.phlox.tvwebbrowser.browser.adblock.BridgeCustomFilterSource?) {
            if (!valid()) return
            val body = column()
            val input = android.widget.EditText(activity).apply {
                hint = "Adres HTTPS listy filtrów"
                setSingleLine(true)
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
                imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                setText(existing?.url.orEmpty())
                isFocusableInTouchMode = true
                setSelectAllOnFocus(true)
            }
            val enabled = android.widget.CheckBox(activity).apply {
                text = "Włącz listę"
                isChecked = existing?.enabled ?: true
                textSize = 15f
            }
            body.addView(label("Wpisz pełny adres listy. Po dodaniu zapisz wybór wszystkich list."))
            body.addView(input)
            body.addView(enabled)
            val dialog = android.app.AlertDialog.Builder(activity)
                .setTitle(if(existing == null) "Dodaj własną listę" else "Edytuj własną listę")
                .setView(body)
                .setPositiveButton(if(existing == null) "Dodaj" else "Zachowaj", null)
                .setNegativeButton("Wróć", null)
                .apply { if(existing != null) setNeutralButton("Usuń listę",null) }
                .create()
            BridgeRuntime.showProtected(activity,dialog) { if(valid()) showMain() }
            style(input); style(enabled)
            val positive = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
            val negative = dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE)
            val neutral = dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)
            style(positive); style(negative); if(existing != null) style(neutral)
            input.nextFocusDownId = enabled.id
            enabled.nextFocusUpId = input.id
            enabled.nextFocusDownId = positive.id
            positive.nextFocusUpId = enabled.id
            negative.nextFocusUpId = enabled.id
            if(existing != null) neutral.nextFocusUpId = enabled.id
            input.setOnEditorActionListener { _, action, _ ->
                if(action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                    (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                        ?.hideSoftInputFromWindow(input.windowToken,0)
                    enabled.requestFocus()
                    true
                } else false
            }
            positive.setOnClickListener {
                val address = input.text.toString().trim()
                val matchingCatalog = catalog.lists.firstOrNull { it.url == address }
                val duplicate = custom.any { it.url == address && it.id != existing?.id }
                val validAddress = com.phlox.tvwebbrowser.browser.adblock.BridgeCustomFilterPolicy.validUrl(address)
                val message = when {
                    !validAddress -> "Wpisz poprawny adres HTTPS."
                    duplicate -> "Ta lista została już dodana."
                    matchingCatalog != null && existing?.url != address -> "Ta lista jest już w katalogu: " + matchingCatalog.title
                    existing == null && custom.size >= com.phlox.tvwebbrowser.browser.adblock.BridgeCustomFilterPolicy.MAX_LISTS -> "Osiągnięto limit własnych list."
                    else -> null
                }
                if(message != null) { input.error = message; input.requestFocus(); return@setOnClickListener }
                val id = existing?.id ?: com.phlox.tvwebbrowser.browser.adblock.BridgeCustomFilterPolicy.newId()
                val entry = com.phlox.tvwebbrowser.browser.adblock.BridgeCustomFilterSource(id,address,enabled.isChecked)
                val index = custom.indexOfFirst { it.id == id }
                if(index < 0) custom.add(entry) else custom[index] = entry
                focusCustomId = id
                dialog.dismiss()
            }
            if(existing != null) neutral.setOnClickListener {
                custom.removeAll { it.id == existing.id }
                focusCustomId = null
                dialog.dismiss()
            }
            input.setOnClickListener {
                input.requestFocus()
                (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                    ?.showSoftInput(input,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
            input.requestFocus()
            dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            input.post {
                if(dialog.isShowing && input.hasFocus()) {
                    (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                        ?.showSoftInput(input,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                }
            }
        }

        showMain = main@{
            if (!valid()) return@main
            val layout = column()
            val summary = label("")
            fun count() {
                summary.text = "Wybrane listy: ${selected.size + custom.count { it.enabled }} · " +
                    if (isDirty()) "Niezapisane zmiany" else "Zapisany wybór"
            }
            layout.addView(summary)
            fun addSpacedRow(view: android.view.View, height: Int = 48) {
                layout.addView(view, android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, dp(height)
                ).apply { bottomMargin = dp(6) })
            }
            fun sectionTitle(value: String) {
                layout.addView(label(value).apply {
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding(dp(8),dp(12),dp(8),dp(6))
                    isFocusable = false
                })
            }
            sectionTitle("Własne listy")
            val focusRows = mutableListOf<android.widget.TextView>()
            val editControls = mutableListOf<Pair<android.widget.TextView,android.widget.Button>>()
            var next: (() -> Unit)? = null
            lateinit var dismissMain: () -> Unit
            var save = false
            var refreshLists = false
            val add = button("Dodaj własną listę")
            addSpacedRow(add)
            focusRows += add
            val remembered = mutableMapOf<String,android.widget.TextView>()
            for(entry in custom) {
                val row = android.widget.LinearLayout(activity).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    isFocusable = false
                }
                val accepted = state.customSources.firstOrNull { it.id == entry.id }
                val currentDetail = if (accepted == entry) state.customListDisplay(entry.id)?.second.orEmpty()
                    else if(entry.enabled) "Włączona po zapisie" else "Wyłączona po zapisie"
                val address = runCatching { java.net.URI(entry.url) }.getOrNull()
                val fileName = address?.path?.trimEnd('/')?.substringAfterLast('/').orEmpty()
                val title = fileName.ifBlank { address?.host.orEmpty().ifBlank { "Własna lista" } }.take(42)
                val check = android.widget.CheckBox(activity).apply {
                    text = "$title\n$currentDetail"
                    textSize = 15f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    isChecked = entry.enabled
                }
                val edit = button("Edytuj")
                row.addView(check,android.widget.LinearLayout.LayoutParams(0,android.view.ViewGroup.LayoutParams.MATCH_PARENT,1f))
                row.addView(edit,android.widget.LinearLayout.LayoutParams(dp(104),android.view.ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    marginStart = dp(8)
                })
                addSpacedRow(row,64)
                focusRows += check
                editControls += check to edit
                remembered[entry.id] = check
                check.setOnClickListener {
                    val i = custom.indexOfFirst { it.id == entry.id }
                    if(i >= 0) {
                        custom[i] = custom[i].copy(enabled = check.isChecked)
                        check.text = "$title\n" + if(check.isChecked) "Włączona po zapisie" else "Wyłączona po zapisie"
                    }
                    count()
                }
                edit.setOnClickListener {
                    val current = custom.firstOrNull { it.id == entry.id } ?: return@setOnClickListener
                    next = { showEditor(current) }
                    dismissMain()
                }
            }
            sectionTitle("Listy domyślne")
            val defaults = button("Domyślne (PL + EN)")
            addSpacedRow(defaults)
            focusRows += defaults
            val checks = catalog.lists.associate { item ->
                item.id to android.widget.CheckBox(activity).apply {
                    val info = state.lists.firstOrNull { it.id == item.id }
                    text = item.title + if (info?.failed == true) " — błąd aktualizacji" else ""
                    textSize = 15f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    isChecked = item.id in selected
                    setOnClickListener { if (isChecked) selected.add(item.id) else selected.remove(item.id); count() }
                    addSpacedRow(this,56)
                    focusRows += this
                }
            }
            defaults.setOnClickListener {
                selected.clear(); selected.addAll(catalog.recommended())
                checks.forEach { (id,check) -> check.isChecked = id in selected }
                count()
            }
            count()
            val scroll = android.widget.ScrollView(activity).apply {
                isFocusable = false
                descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
                addView(layout)
            }
            val dialog = android.app.AlertDialog.Builder(activity)
                .setTitle("AdBlock — listy filtrów")
                .setView(scroll)
                .setPositiveButton("Zapisz i odśwież", null)
                .setNegativeButton("Anuluj", null)
                .setNeutralButton("Aktualizuj zapisane",null)
                .create()
            add.setOnClickListener {
                if (custom.size >= com.phlox.tvwebbrowser.browser.adblock.BridgeCustomFilterPolicy.MAX_LISTS) {
                    bridgePickerNotice("Osiągnięto limit własnych list")
                } else {
                    next = { showEditor(null) }
                    dialog.dismiss()
                }
            }
            dismissMain = { dialog.dismiss() }
            BridgeRuntime.showProtected(activity,dialog) {
                if (valid()) {
                    val deferred = next
                    if(deferred != null) deferred()
                    else if(refreshLists) lifecycleScope.launch {
                        val ok = service.update(force=true,expectedGeneration=state.generation)
                        if(valid()) bridgePickerNotice(if(ok) "Listy zaktualizowane" else "Aktualizacja nieudana — poprzedni zestaw zachowany")
                    } else if(save) {
                        val ids = selected.toSet()
                        val subscriptions = custom.toList()
                        val url = tab.url
                        lifecycleScope.launch {
                            val ok = service.applyMultiListSelection(ids,state.generation,subscriptions)
                            if(valid() && tab.url == url) {
                                if(ok) controller.reload()
                                else bridgePickerNotice("Nie zapisano — poprzedni zestaw zachowany: " +
                                        (service.status.value.error ?: "stan list zmienił się").take(120))
                            }
                        }
                    }
                }
            }
            val positive = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
            val negative = dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE)
            val neutral = dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)
            (focusRows + editControls.map { it.second } + listOf(positive,negative,neutral)).forEach(::style)
            focusRows.forEachIndexed { index,control ->
                if(index > 0) control.nextFocusUpId = focusRows[index-1].id
                control.nextFocusDownId = focusRows.getOrNull(index+1)?.id ?: positive.id
                control.nextFocusRightId = positive.id
                control.setOnFocusChangeListener { _,focused ->
                    if(focused) positive.nextFocusLeftId = control.id
                }
            }
            editControls.forEach { (check,edit) ->
                check.nextFocusRightId = edit.id
                edit.nextFocusLeftId = check.id
                edit.nextFocusUpId = check.nextFocusUpId
                edit.nextFocusDownId = check.nextFocusDownId
            }
            positive.nextFocusUpId = focusRows.last().id
            neutral.nextFocusUpId = focusRows.last().id
            negative.nextFocusUpId = focusRows.last().id
            positive.setOnClickListener { save = true; dialog.dismiss() }
            neutral.setOnClickListener {
                if(isDirty()) bridgePickerNotice("Najpierw wybierz Zapisz i odśwież")
                else { refreshLists = true; dialog.dismiss() }
            }
            (focusCustomId?.let(remembered::get) ?: add).requestFocus()
        }
        showMain()
    }

    // Local-only panel: reuses native per-host policy and existing request counters.
    private fun bridgeShowAdBlockDetails() {
        val tab = controller.currentTab.value ?: return
        if (policy.kids || tab.incognito || !tab.isWebEngineCreated || !BridgeRuntime.readerAllowed(activity)) return
        val url = tab.url
        val uri = android.net.Uri.parse(url)
        val site = uri.host ?: return
        if (uri.scheme !in listOf("https", "http")) return
        val enabled = controller.isAdBlockEnabled(tab)
        val details = BridgeAdStats.snapshot(tab)
        val hosts = details.getJSONArray("blocked_hosts")
        val message = buildString {
            append(site).append("\n")
            append(BridgeEngineSelection.label(BridgeEngineSelection.active)).append("\n\n")
            append(if (enabled) "Blokowanie aktywne" else "Blokowanie wyłączone").append("\n")
            append("Zablokowane żądania: ").append(tab.blockedAds).append("\n")
            append("Zablokowane okna: ").append(tab.blockedPopups).append("\n")
            if (hosts.length() > 0) {
                append("\nDomeny zablokowanych żądań:\n")
                for (i in 0 until minOf(hosts.length(), 8)) {
                    val item = hosts.getJSONObject(i)
                    append(item.getString("host")).append(": ").append(item.getInt("blocked_requests")).append("\n")
                }
            }
            val filters = BridgeAdStats.filterStatus()
            append("\nSilnik filtrów: ").append(if (filters.optBoolean("engine_ready")) "gotowy" else "niegotowy")
            append("\nBackend: ").append(filters.optString("backend")).append(" ").append(filters.optString("backend_version"))
            append("\nGeneracja: ").append(filters.optLong("generation"))
            append("\nScriptlety w bibliotece: ").append(filters.optJSONObject("snapshot")?.optInt("scriptlet_resources") ?: 0)
            val lists = filters.getJSONArray("lists")
            for (i in 0 until lists.length()) {
                val list = lists.getJSONObject(i)
                if (list.optBoolean("enabled")) {
                    append("\n").append(list.getString("title"))
                        .append(": ").append(if(list.optBoolean("active")) "aktywna" else "nieaktywna")
                    if (list.optBoolean("update_failed")) append(" (błąd aktualizacji)")
                }
            }
            val coverage=filters.optJSONObject("snapshot")?.optJSONArray("lists")
            if(coverage!=null){
                append("\n\nZgodność list (analiza składni, nie liczba zablokowanych reklam):")
                for(i in 0 until minOf(coverage.length(),32)){
                    val row=coverage.optJSONObject(i) ?: continue
                    val audit=row.optJSONObject("scriptlet_coverage") ?: continue
                    val missing=audit.optInt("unbundled_name_lines")
                    val nested=audit.optInt("nested_procedural_candidates")
                    val converted=row.optInt("direct_child_compatibility_lines")
                    if(missing==0&&nested==0&&converted==0)continue
                    append("\n").append(row.optString("id")).append(": brak scriptletów w ").append(missing)
                        .append(" regułach, zagnieżdżone: ").append(nested).append(", przekształcone: ").append(converted)
                    val names=audit.optJSONArray("top_unbundled_names")
                    if(names!=null)for(j in 0 until minOf(names.length(),3)){
                        val item=names.optJSONObject(j) ?: continue
                        append("\n  ").append(item.optString("name")).append(": ").append(item.optInt("lines"))
                    }
                }
            }
            append("\n\nModuły (bieżąca domena):")
            val modules = BridgeAdStats.modules(BridgeAdStats.siteHost(uri))
            for ((key, label) in listOf("network" to "Sieć", "cosmetic" to "CSS", "popup_filters" to "Filtry popup", "navigation" to "Przekierowania reklamowe", "procedural_text" to "Filtry proceduralne", "scriptlets" to "Scriptlety")) {
                append("\n").append(label).append(": ").append(if (modules.optBoolean(key)) "ON" else "OFF")
            }
            append("\n\nLicznik nie obejmuje elementów ukrytych przez CSS.")
        }
        fun samePage() = controller.currentTab.value === tab && tab.url == url &&
            !tab.incognito && !policy.kids && tab.isWebEngineCreated
        var reopenModules = false
        val dialog = android.app.AlertDialog.Builder(activity)
            .setTitle("AdBlock — bieżąca witryna")
            .setMessage(message)
            .setPositiveButton(if (enabled) "Wyłącz tutaj" else "Włącz tutaj") { _, _ ->
                if (samePage() && controller.isAdBlockEnabled(tab) == enabled) {
                    controller.setSiteAdBlock(tab, !enabled)
                }
            }
            .setNeutralButton("Moduły") { _, _ ->
                reopenModules = true
            }
            .setNegativeButton("Zamknij", null)
            .create()
        BridgeRuntime.showProtected(activity, dialog) { if (reopenModules && samePage()) bridgeShowAdBlock() }
    }

    // Directly editable module screen, with explicit site/global scope and deferred commit.

    private var bridgePickTab: BrowserTab? = null
    private var bridgePickUrl = ""
    private var bridgePickUntil = 0L
    private fun bridgePickerNotice(message:String) {
        android.widget.Toast.makeText(activity,message,android.widget.Toast.LENGTH_LONG).show()
    }
    private fun bridgeStartPicker(tab:BrowserTab,url:String){
        if(controller.currentTab.value!==tab||tab.url!=url||tab.incognito||policy.kids||
            !tab.isWebEngineCreated||!BridgeRuntime.readerAllowed(activity))return
        if(runCatching{BridgeVault.pageOrigin(url)}.isFailure){
            bridgePickerNotice("Wybieranie elementów jest dostępne na stronach HTTPS.");return
        }
        bridgePickTab=tab;bridgePickUrl=url
        bridgePickUntil=android.os.SystemClock.elapsedRealtime()+60000L
        showPage()
        bridgePickerNotice("Wskaż element kursorem i przytrzymaj OK (60 sekund).")
    }
    private fun bridgePickContext(tab:BrowserTab,url:String,x:Int,y:Int):Boolean{
        val armed=bridgePickTab ?: return false
        bridgePickTab=null
        if(armed!==tab||bridgePickUrl!=url||android.os.SystemClock.elapsedRealtime()>bridgePickUntil)return false
        val view=tab.webEngine.getView()
        if(view==null||view.width<=0||view.height<=0)return true
        val fx=x.toDouble()/view.width;val fy=y.toDouble()/view.height
        if(fx<0||fx>=1||fy<0||fy>=1)return true
        fun valid()=controller.currentTab.value===tab&&tab.url==url&&!tab.incognito&&!policy.kids&&
            tab.isWebEngineCreated&&!tab.loading&&!activity.isFinishing&&!activity.isDestroyed
        lifecycleScope.launch {
            if(!valid())return@launch
            val result=tab.webEngine.bridgeDocument(org.json.JSONObject().put("action","picker_at")
                .put("expected_url",url).put("x",fx).put("y",fy))
            val items=result.optJSONArray("targets")
            if(!valid()||items==null||items.length()==0||!activity.hasWindowFocus()){
                bridgePickerNotice("Nie udało się wskazać elementu.");return@launch
            }
            val labels=Array(items.length()){i->
                val row=items.getJSONObject(i)
                (if(i==0)"Wskazany element: " else "Kontener $i: ")+row.optString("tag")+
                    " · "+row.optInt("width")+" × "+row.optInt("height")
            }
            var index=-1
            val dialog=android.app.AlertDialog.Builder(activity).setTitle("AdBlock — wybierz element")
                .setItems(labels){_,which->index=which}.setNegativeButton("Anuluj",null).create()
            BridgeRuntime.showProtected(activity,dialog){
                if(index in labels.indices&&valid()){
                    var mode=-1
                    val action=android.app.AlertDialog.Builder(activity).setTitle("Ukryć wybrany element?")
                        .setItems(arrayOf("Tylko do odświeżenia","Zapisz filtr dla tej strony")){_,which->mode=which}
                        .setNegativeButton("Anuluj",null).create()
                    BridgeRuntime.showProtected(activity,action){
                        if(mode in 0..1&&valid())lifecycleScope.launch {
                            if(!valid())return@launch
                            val applied=tab.webEngine.bridgeDocument(org.json.JSONObject().put("action","picker_apply")
                                .put("expected_url",url).put("expected_document_id",result.optString("document_id"))
                                .put("picker_id",result.optString("picker_id")).put("index",index))
                            if(!valid()||!applied.optBoolean("hidden")){
                                bridgePickerNotice("Element zmienił się lub nie został ukryty.");return@launch
                            }
                            if(mode==1){
                                val saved=BridgeUserFilters.add(url,applied.optString("selector"))
                                bridgePickerNotice(if(saved)"Filtr zapisany dla tej strony." else "Ukryto tymczasowo — nie zapisano filtra.")
                            }else bridgePickerNotice("Element ukryty do odświeżenia.")
                        }
                    }
                }
            }
        }
        return true
    }
    private fun bridgeManagePicker(tab:BrowserTab,url:String){
        fun valid()=controller.currentTab.value===tab&&tab.url==url&&!tab.incognito&&!policy.kids&&tab.isWebEngineCreated
        if(!valid())return
        val rules=BridgeUserFilters.selectors(url)
        val labels=arrayOf("Wybierz element kursorem","Cofnij tymczasowe ukrywanie","Usuń wszystkie własne filtry tej strony")+
            rules.mapIndexed{i,selector->"Usuń filtr "+(i+1)+": "+selector}.toTypedArray()
        var choice=-1
        val dialog=android.app.AlertDialog.Builder(activity).setTitle("AdBlock — własne filtry ("+rules.size+")")
            .setItems(labels){_,which->choice=which}.setNegativeButton("Zamknij",null).create()
        BridgeRuntime.showProtected(activity,dialog){
            if(valid()&&choice in labels.indices)when(choice){
                0->bridgeStartPicker(tab,url)
                1->lifecycleScope.launch{
                    val reply=tab.webEngine.bridgeDocument(org.json.JSONObject().put("action","picker_undo").put("expected_url",url))
                    bridgePickerNotice(if(reply.has("error"))"Nie udało się cofnąć." else "Przywrócono elementy: "+reply.optInt("restored"))
                }
                else->{
                    val saved=BridgeUserFilters.remove(url,if(choice==2)null else rules[choice-3])
                    bridgePickerNotice(if(saved)"Filtr usunięty. Odśwież stronę, aby przywrócić element." else "Nie zapisano zmiany.")
                }
            }
        }
    }

    private fun bridgeShowAdBlock() {
        val tab = controller.currentTab.value ?: return
        val url = tab.url
        val site = BridgeAdStats.siteHost(android.net.Uri.parse(url)) ?: return
        fun samePage() = controller.currentTab.value === tab && tab.url == url &&
            !tab.incognito && !policy.kids && tab.isWebEngineCreated
        if (!samePage() || !BridgeRuntime.readerAllowed(activity)) return
        val revision = BridgeAdStats.revision()
        val initialEnabled = controller.isAdBlockEnabled(tab)
        val bits = intArrayOf(BridgeAdStats.NETWORK, BridgeAdStats.COSMETIC,
            BridgeAdStats.POPUP_FILTERS, BridgeAdStats.NAVIGATION, BridgeAdStats.PROCEDURAL_TEXT, BridgeAdStats.SCRIPTLETS)
        val labels = arrayOf("Żądania sieciowe", "Ukrywanie CSS", "Filtry popup",
            "Nawigacja reklamowa", "Filtry proceduralne", "Scriptlety (eksperymentalne)")
        var global = false
        var reset = false
        var closingAction: (() -> Unit)? = null
        val density = activity.resources.displayMetrics.density
        fun dp(n: Int) = (n*density + .5f).toInt()
        val layout = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(20),dp(8),dp(20),dp(8))
        }
        val scope = android.widget.Button(activity).apply { isAllCaps = false }
        val resetButton = android.widget.Button(activity).apply { text = "Przywróć domyślne"; isAllCaps = false }
        val summary = android.widget.TextView(activity).apply { textSize = 13f }
        val checks = labels.map { label -> android.widget.CheckBox(activity).apply {
            text = label; textSize = 15f; minHeight = dp(40); isFocusable = true
        } }
        fun refresh(value: Int) {
            scope.text = if (global) "Zakres: globalnie (OK zmienia)" else "Zakres: $site (OK zmienia)"
            checks.forEachIndexed { i, check -> check.isChecked = (value and bits[i]) != 0 }
            summary.text = if (reset) "Zapis przywróci ustawienia domyślne" else "Zmiany zostaną zastosowane po zapisaniu"
        }
        scope.setOnClickListener {
            global = !global
            reset = false
            refresh(BridgeAdStats.configuredMask(if (global) null else site))
        }
        checks.forEach { check -> check.setOnClickListener {
            reset = false
            summary.text = "Zmiany zostaną zastosowane po zapisaniu"
        } }
        resetButton.setOnClickListener {
            reset = true
            refresh(if (global) BridgeAdStats.ALL else BridgeAdStats.configuredMask(null))
        }
        layout.addView(scope)
        checks.forEach { layout.addView(it) }
        layout.addView(resetButton)
        layout.addView(summary)
        val details = android.widget.Button(activity).apply { text = "Statystyki"; isAllCaps = false }
        val siteSwitch = android.widget.Button(activity).apply {
            text = if (initialEnabled) "Wyłącz AdBlock tutaj" else "Włącz AdBlock tutaj"
            isAllCaps = false
        }
        layout.addView(details)
        val pickerButton=android.widget.Button(activity).apply{text="Ukryj element / własne filtry";isAllCaps=false}
        layout.addView(pickerButton)
        val consentButton=android.widget.Button(activity).apply{
            text="Automatyczna odmowa cookies: "+if(BridgeConsentPolicy.active())"ON" else "OFF"
            isAllCaps=false
        }
        layout.addView(consentButton)
        layout.addView(siteSwitch)
        refresh(BridgeAdStats.configuredMask(site))
        val scroll = android.widget.ScrollView(activity).apply {
            isFocusable = false
            addView(layout)
        }
        val dialog = android.app.AlertDialog.Builder(activity)
            .setTitle("AdBlock — moduły")
            .setView(scroll)
            .setPositiveButton("Zapisz i odśwież") { _, _ ->
                val value = if (reset) null else bits.indices.fold(0) { mask, i ->
                    if (checks[i].isChecked) mask or bits[i] else mask
                }
                val host = if (global) null else site
                closingAction = {
                    if (samePage()) {
                        if (runCatching { BridgeAdStats.configure(revision, host, value) }.isSuccess) controller.reload()
                        else android.widget.Toast.makeText(activity, "Ustawienia zmieniły się — otwórz panel ponownie", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Anuluj", null)
            .create()
        details.setOnClickListener {
            closingAction = { if (samePage()) bridgeShowAdBlockDetails() }
            dialog.dismiss()
        }
        consentButton.setOnClickListener {
            val enable=!BridgeConsentPolicy.active()
            closingAction={
                if(samePage()){
                    val confirmation=android.app.AlertDialog.Builder(activity)
                        .setTitle(if(enable)"Włączyć automatyczną odmowę cookies?" else "Wyłączyć automatyczną odmowę cookies?")
                        .setMessage("Ustawienie globalne. Obsługiwane są tylko rozpoznane przyciski odmowy; nigdy automatyczna akceptacja. Zmiana działa od następnego ładowania strony.")
                        .setPositiveButton("Zapisz"){_,_->
                            if(samePage()){
                                val saved=BridgeConsentPolicy.configure(enable)
                                bridgePickerNotice(if(saved)"Zapisano. Odśwież stronę, aby zastosować." else "Nie zapisano ustawienia.")
                            }
                        }.setNegativeButton("Anuluj",null).create()
                    BridgeRuntime.showProtected(activity,confirmation)
                }
            }
            dialog.dismiss()
        }
        pickerButton.setOnClickListener {
            closingAction={if(samePage())bridgeManagePicker(tab,url)}
            dialog.dismiss()
        }
        siteSwitch.setOnClickListener {
            closingAction = {
                if (samePage() && controller.isAdBlockEnabled(tab) == initialEnabled)
                    controller.setSiteAdBlock(tab, !initialEnabled)
            }
            dialog.dismiss()
        }
        BridgeRuntime.showProtected(activity, dialog) { closingAction?.invoke() }
        checks.first().requestFocus()
    }

    // Native, non-focusable zoom notice anchored above the lower toolbar.
    private var bridgeZoomNotice: android.widget.TextView? = null
    private val bridgeHideZoomNotice = Runnable { bridgeZoomNotice?.visibility = View.GONE }
    private fun bridgeShowZoomNotice(zoom: Int) {
        val tools = bridgePageTools
        if (!tools.isShown || menuOverlayClosing) return
        val notice = bridgeZoomNotice ?: android.widget.TextView(activity).apply {
            isFocusable = false
            isClickable = false
            textSize = 16f
            gravity = android.view.Gravity.CENTER
            setTextColor(BridgeVideoDrawer.themeColor(activity, R.attr.tbColorDsInk))
            background = activity.getDrawable(R.drawable.ds_control_group_bg)
            val d = resources.displayMetrics.density
            setPadding((16*d).toInt(), (8*d).toInt(), (16*d).toInt(), (8*d).toInt())
            elevation = 8*d
            visibility = View.GONE
            vb.rlRoot.addView(this, android.widget.RelativeLayout.LayoutParams(-2, -2).apply {
                addRule(android.widget.RelativeLayout.ABOVE, tools.id)
                addRule(android.widget.RelativeLayout.CENTER_HORIZONTAL)
                bottomMargin = (12*d).toInt()
            })
        }.also { bridgeZoomNotice = it }
        notice.text = activity.getString(R.string.zoom_percent, zoom)
        notice.visibility = View.VISIBLE
        uiHandler.removeCallbacks(bridgeHideZoomNotice)
        uiHandler.postDelayed(bridgeHideZoomNotice, 1500L)
    }

    private val bridgePageTools by lazy {
        val density = activity.resources.displayMetrics.density
        fun dp(n: Int) = (n * density + .5f).toInt()
        android.widget.LinearLayout(activity).apply {
            id = View.generateViewId()
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
            elevation = dp(5).toFloat()
            background = activity.getDrawable(R.drawable.ds_control_group_bg)
            clipToOutline = true
            val hairline = resources.getDimensionPixelSize(R.dimen.ds_border_hairline)
            setPadding(hairline, hairline, hairline, hairline)
            visibility = View.GONE
            val controlHeight = resources.getDimensionPixelSize(R.dimen.ds_size_chrome_control)
            val controlWidth = resources.getDimensionPixelSize(R.dimen.ds_size_toolbar_segment)
            val iconSize = dp(32)
            fun button(icon: Int, title: String, action: () -> Unit) {
                if (childCount > 0) addView(View(activity).apply {
                    setBackgroundColor(BridgeVideoDrawer.themeColor(activity, R.attr.tbColorDsLineStrong))
                    isFocusable = false
                }, android.widget.LinearLayout.LayoutParams(hairline, controlHeight - 2 * hairline))
                addView(android.widget.ImageButton(activity).apply {
                    setImageResource(icon)
                    contentDescription = title
                    isFocusable = true
                    isClickable = true
                    scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                    val horizontal = ((controlWidth - iconSize) / 2).coerceAtLeast(0)
                    val vertical = ((controlHeight - 2 * hairline - iconSize) / 2).coerceAtLeast(0)
                    setPadding(horizontal, vertical, horizontal, vertical)
                    background = activity.getDrawable(R.drawable.ds_control_bg)
                    setColorFilter(BridgeVideoDrawer.themeColor(activity, R.attr.tbColorDsIcon))
                    setOnClickListener { action() }
                }, android.widget.LinearLayout.LayoutParams(controlWidth, controlHeight - 2 * hairline))
            }
            button(R.drawable.ic_zoom_in, "Powiększ") {
                val tab = controller.currentTab.value
                if (tab != null && tab.isWebEngineCreated) {
                    controller.zoomIn(tab) { zoom ->
                        bridgeShowZoomNotice(zoom)
                    }
                    // Keep both toolbars and the current DPAD focus for repeated zoom.
                }
            }
            button(R.drawable.ic_zoom_out, "Pomniejsz") {
                val tab = controller.currentTab.value
                if (tab != null && tab.isWebEngineCreated) {
                    controller.zoomOut(tab) { zoom ->
                        bridgeShowZoomNotice(zoom)
                    }
                    // Keep both toolbars and the current DPAD focus for repeated zoom.
                }
            }
            button(R.drawable.ic_dpad_mode, "Tryb D-pad") { toggleDirectNavigation() }
            button(R.drawable.ic_bridge_select_text, "Zaznacz tekst") {
                val tab = controller.currentTab.value
                if (tab != null && tab.isWebEngineCreated) {
                    val url = tab.url
                    showPage()
                    lifecycleScope.launch {
                        kotlinx.coroutines.delay(400)
                        if (controller.currentTab.value !== tab || tab.url != url || !activity.hasWindowFocus() ||
                            isPageUnderOverlay() || menuOverlayClosing || fullscreen || takesDpad()) return@launch
                        val cursor = tab.webEngine.virtualCursor
                        cursor?.setVirtualCursorMode(true)
                        val delegate = cursor?.getCursorDrawerDelegate()
                        val armed = delegate?.bridgeArmSelection() == true
                        bridgePickerNotice(if (armed) "Wskaż początek tekstu i naciśnij OK. Przesuń kursor, OK zakończy."
                            else "Zaznaczanie myszą niedostępne w tym silniku.")
                    }
                }
            }
            button(R.drawable.ic_bridge_reader, "Lektor — czytaj stronę / pauza") {
                bridgeStartReader()
            }
            if (!policy.kids) {
                button(R.drawable.ic_bridge_adblock, "AdBlock — moduły i statystyki") { bridgeShowAdBlock() }
                button(R.drawable.ic_bridge_filter_lists, "AdBlock — listy filtrów") { bridgeShowFilterLists() }
            }
            button(R.drawable.ic_site, "Ustawienia witryny") { showSitePanel() }
            val params = android.widget.RelativeLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            params.addRule(android.widget.RelativeLayout.ALIGN_PARENT_BOTTOM)
            params.addRule(android.widget.RelativeLayout.CENTER_HORIZONTAL)
            params.bottomMargin = dp(12)
            vb.rlRoot.addView(this, params)
        }
    }

    private fun bridgeRevealPageTools() {
        val tools = bridgePageTools
        tools.animate().cancel()
        tools.visibility = View.VISIBLE
        tools.alpha = 0f
        tools.translationY = 56f * activity.resources.displayMetrics.density
        tools.animate().translationY(0f).alpha(1f).setDuration(300)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    private fun bridgeHidePageTools() {
        uiHandler.removeCallbacks(bridgeHideZoomNotice)
        bridgeHideZoomNotice.run()
        val tools = bridgePageTools
        tools.animate().cancel()
        tools.animate().translationY(tools.height.toFloat()).alpha(0f).setDuration(300)
            .setInterpolator(DecelerateInterpolator()).withEndAction {
                tools.visibility = View.GONE
            }.start()
    }

