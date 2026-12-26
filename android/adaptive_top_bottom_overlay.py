"""Explicit TV chrome palette bindings (update50). Apply after the existing source overlay."""
from pathlib import Path

def apply(root, here):
    root, here = Path(root), Path(here)
    main = root / "app/src/main/java/com/phlox/tvwebbrowser/activity/main"
    view = main / "view"
    layout = root / "app/src/main/res/layout"
    def edit(path, edits):
        s = path.read_text()
        for old, new in edits:
            if s.count(old) != 1:
                raise RuntimeError(f"top/bottom overlay anchor {path.name}: {old[:120]!r}, count={s.count(old)}")
            s = s.replace(old, new, 1)
        path.write_text(s)
    (main / "BridgeAdaptiveTopBottom.kt").write_bytes((here / "BridgeAdaptiveTopBottom.kt").read_bytes())
    test_pkg = root / "app/src/test/java/com/phlox/tvwebbrowser/activity/main"
    test_pkg.mkdir(parents=True, exist_ok=True)
    (test_pkg / "BridgeAdaptiveTopBottomTest.kt").write_bytes((here / "BridgeAdaptiveTopBottomTest.kt").read_bytes())
    edit(layout / "view_actionbar.xml", [
        ('    <View style="@style/Widget.TVBro.FieldDivider" />',
         '    <View style="@style/Widget.TVBro.FieldDivider" android:id="@+id/vBridgeSiteDivider" />'),
    ])
    edit(layout / "activity_main.xml", [
        ('        <!-- the bottom edge of the bar; the tabs are drawn over it -->\n        <View',
         '        <!-- the bottom edge of the bar; the tabs are drawn over it -->\n        <View android:id="@+id/vBridgeToolbarEdge"'),
        ('        <ImageView\n            android:layout_width="@dimen/ds_tab_hint_icon"',
         '        <ImageView android:id="@+id/ivBridgeTabHint"\n            android:layout_width="@dimen/ds_tab_hint_icon"'),
        ('        <TextView\n            style="@style/Widget.TVBro.Text.TabTitle"',
         '        <TextView android:id="@+id/tvBridgeTabHint"\n            style="@style/Widget.TVBro.Text.TabTitle"'),
    ])
    edit(view / "ActionBar.kt", [
        ('import com.phlox.tvwebbrowser.activity.main.AddressSuggestions',
         'import com.phlox.tvwebbrowser.activity.main.AddressSuggestions\n'
         'import com.phlox.tvwebbrowser.activity.main.BridgeAdaptivePalette\n'
         'import com.phlox.tvwebbrowser.activity.main.BridgeAdaptiveTopBottom\n'
         'import com.phlox.tvwebbrowser.activity.main.BridgeAdaptiveTopBottom.Background\n'
         'import com.phlox.tvwebbrowser.utils.themeColor'),
        ('    private val buttons = LinkedHashMap<BrowserAction, BarButton>()',
         '''    private val buttons = LinkedHashMap<BrowserAction, BarButton>()
    private val bridgeSeparators = mutableListOf<View>()
    private var bridgePalette: BridgeAdaptivePalette? = null
    private var bridgeSiteInsecure = false
    private val bridgeAddressHighlight = vb.etUrl.highlightColor

    /** Rebind named toolbar roles; layout, focus stop and manual profile are untouched. */
    internal fun setBridgeAdaptivePalette(palette: BridgeAdaptivePalette?) {
        if (bridgePalette == palette) return
        bridgePalette = palette
        applyBridgePalette()
    }

    private fun applyBridgePalette() {
        val p = bridgePalette
        with(BridgeAdaptiveTopBottom) {
            paintBackground(vb.ibMenu, Background.STANDALONE, p)
            paintBackground(vb.llNavigation, Background.GROUP, p)
            paintBackground(vb.llFunctions, Background.GROUP, p)
            paintBackground(vb.llAddress, Background.ADDRESS, p)
            paintBackground(vb.ibSite, Background.FIELD_BUTTON, p)
            paintBackground(vb.ibVoiceSearch, Background.FIELD_BUTTON, p)
            paintBackground(vb.ibMore, Background.SEGMENT, p)
            paintIcon(vb.ibMenu, p?.text)
            paintIcon(vb.ibMore, p?.text)
            paintIcon(vb.ibVoiceSearch, p?.text)
            // Do not tint security warning icons with the page’s colour.
            paintIcon(vb.ibSite, p?.text?.takeUnless { bridgeSiteInsecure })
            paintText(vb.etUrl, p?.text, R.attr.tbColorDsInk)
            vb.etUrl.setHintTextColor(p?.secondary ?: context.themeColor(R.attr.tbColorDsInkFaint))
            vb.etUrl.highlightColor = p?.selected ?: bridgeAddressHighlight
            paintSurface(vb.vBridgeSiteDivider, p?.line, R.attr.tbColorDsDivider)
            paintSurface(vb.vVoiceSearchDivider, p?.line, R.attr.tbColorDsDivider)
            bridgeSeparators.forEach { paintSurface(it, p?.line, R.attr.tbColorDsLineStrong) }
            for (entry in buttons.values) {
                paintBackground(entry.button, Background.SEGMENT, p)
                paintIcon(entry.button, p?.text)
                paintBackground(entry.badge, Background.BADGE, p)
                paintText(entry.badge, p?.toolbar, R.attr.tbColorDsOnBadge)
            }
        }
        // Reapply dimmed state under the active palette; no disabled action becomes enabled.
        showState()
    }
'''),
        ('        buttons.clear()\n        vb.ibMenu.isVisible = close',
         '        buttons.clear()\n        bridgeSeparators.clear()\n        vb.ibMenu.isVisible = close'),
        ('        showState()\n        focusedAction?.let',
         '        if (bridgePalette != null) applyBridgePalette() else showState()\n        focusedAction?.let'),
        ('    private fun separator(): View = LayoutInflater.from(context).inflate(R.layout.view_bar_separator, this, false)',
         '    private fun separator(): View = LayoutInflater.from(context).inflate(R.layout.view_bar_separator, this, false)\n        .also { bridgeSeparators.add(it) }'),
        ('    private fun applyDimmedIcon(button: android.widget.ImageButton, active: Boolean) {\n        val custom',
         '''    private fun applyDimmedIcon(button: android.widget.ImageButton, active: Boolean) {
        bridgePalette?.let { p ->
            BridgeAdaptiveTopBottom.paintIcon(button, if (active) p.text else p.secondary)
            // Preserve the established strong dimmed/unavailable indication.
            button.imageAlpha = if (active) OPAQUE else DIMMED
            return
        }
        val custom'''),
        ('        vb.ibSite.showSiteConnection(host, connection)\n        vb.ibSite.imageAlpha',
         '''        bridgeSiteInsecure = connection.insecure
        vb.ibSite.showSiteConnection(host, connection)
        if (bridgePalette != null)
            BridgeAdaptiveTopBottom.paintIcon(vb.ibSite, bridgePalette?.text?.takeUnless { bridgeSiteInsecure })
        vb.ibSite.imageAlpha'''),
    ])
    edit(root / "app/src/test/java/com/phlox/tvwebbrowser/activity/main/view/ActionBarLayoutTest.kt", [
        ('    fun stateSurvivesARebuild() {', '''    fun adaptivePaletteSurvivesLayoutRebuildAndOffRestoresManualRoles() {
        bar.setLayout(BarLayout.DEFAULT) { true }
        bar.setNavigationState(false, true, false)
        fun restingFill(view: View): Int? {
            val bg = view.background as android.graphics.drawable.StateListDrawable
            bg.setState(intArrayOf())
            return (bg.current as android.graphics.drawable.GradientDrawable).color?.defaultColor
        }
        val before = restingFill(bar.buttonOf(BrowserAction.NAVIGATE_BACK)!!)
        val p = com.phlox.tvwebbrowser.activity.main.BridgeAdaptivePalette.fromRgb(0x19bb43)
        bar.setBridgeAdaptivePalette(p)
        val first = bar.buttonOf(BrowserAction.NAVIGATE_BACK) as android.widget.ImageButton
        assertEquals(p.button, restingFill(first))
        assertEquals(102, first.imageAlpha)
        assertEquals(android.graphics.PorterDuffColorFilter(p.secondary, android.graphics.PorterDuff.Mode.SRC_IN), first.colorFilter)
        bar.setLayout(BarLayout.DEFAULT.copy(start = listOf(BrowserAction.REFRESH_PAGE, BrowserAction.NAVIGATE_BACK))) { true }
        val rebuilt = bar.buttonOf(BrowserAction.NAVIGATE_BACK) as android.widget.ImageButton
        assertEquals(p.button, restingFill(rebuilt))
        assertEquals(102, rebuilt.imageAlpha)
        assertTrue(rebuilt.isEnabled && rebuilt.isClickable && rebuilt.isFocusable)
        bar.setBridgeAdaptivePalette(null)
        assertEquals(before, restingFill(rebuilt))
        assertEquals(102, rebuilt.imageAlpha)
    }

    @Test
    fun stateSurvivesARebuild() {'''),
    ])
    edit(view / "tabs/TabsView.kt", [
        ('import com.phlox.tvwebbrowser.R\n',
         '''import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.activity.main.BridgeAdaptivePalette
import com.phlox.tvwebbrowser.activity.main.BridgeAdaptiveTopBottom
'''),
        ('  private val adapter: TabsAdapter = TabsAdapter(this)',
         '''  private val adapter: TabsAdapter = TabsAdapter(this)
  private var bridgePalette: BridgeAdaptivePalette? = null

  internal fun setBridgeAdaptivePalette(palette: BridgeAdaptivePalette?) {
    if (bridgePalette == palette) return
    bridgePalette = palette
    BridgeAdaptiveTopBottom.paintBackground(vb.btnAdd, BridgeAdaptiveTopBottom.Background.NEW_TAB, palette)
    BridgeAdaptiveTopBottom.paintIcon(vb.btnAdd, palette?.text)
    adapter.setBridgeAdaptivePalette(palette)
  }'''),
    ])
    edit(view / "tabs/TabsAdapter.kt", [
        ('import com.phlox.tvwebbrowser.R\n',
         '''import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.activity.main.BridgeAdaptivePalette
import com.phlox.tvwebbrowser.activity.main.BridgeAdaptiveTopBottom
'''),
        ('        const val PAYLOAD_UPDATE = "update"',
         '        const val PAYLOAD_UPDATE = "update"\n        private const val PAYLOAD_BRIDGE_PALETTE = "bridge_palette"'),
        ('    var controller: BrowserController? = null',
         '''    private var bridgePalette: BridgeAdaptivePalette? = null

    internal fun setBridgeAdaptivePalette(palette: BridgeAdaptivePalette?) {
        if (bridgePalette == palette) return
        bridgePalette = palette
        if (itemCount > 0) notifyItemRangeChanged(0, itemCount, PAYLOAD_BRIDGE_PALETTE)
    }

    var controller: BrowserController? = null'''),
        ('    override fun getItemCount(): Int {\n        return tabsCopy.size\n    }',
         '''    override fun onBindViewHolder(holder: TabViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == PAYLOAD_BRIDGE_PALETTE })
            holder.applyBridgePalette(bridgePalette)
        else super.onBindViewHolder(holder, position, payloads)
    }

    override fun getItemCount(): Int {
        return tabsCopy.size
    }'''),
        ('        val vb = ViewHorizontalWebtabItemBinding.bind(itemView)',
         '''        val vb = ViewHorizontalWebtabItemBinding.bind(itemView)
        private var appliedBridgePalette: BridgeAdaptivePalette? = null

        internal fun applyBridgePalette(palette: BridgeAdaptivePalette?) {
            if (appliedBridgePalette == palette) return
            appliedBridgePalette = palette
            BridgeAdaptiveTopBottom.paintBackground(vb.root, BridgeAdaptiveTopBottom.Background.TAB, palette)
            BridgeAdaptiveTopBottom.paintText(vb.tvTitle, palette?.text, R.attr.tbColorDsInk)
            // The favicon is the page’s image, not browser chrome.
        }'''),
        ('            vb.root.isActivated = tabState == controller?.currentTab?.value',
         '            vb.root.isActivated = tabState == controller?.currentTab?.value\n            applyBridgePalette(bridgePalette)'),
    ])
    edit(main / "TvShell.kt", [
        ('    // Native, non-focusable zoom notice anchored above the lower toolbar.\n',
         '''    // One explicit binding path for the top chrome, tab strip and dynamically created bottom tools.
    private var bridgeTopBottomPalette: BridgeAdaptivePalette? = null
    private var bridgePageToolsView: android.widget.LinearLayout? = null
    private val bridgePageToolButtons = mutableListOf<android.widget.ImageButton>()
    private val bridgePageToolDividers = mutableListOf<View>()

    private fun applyBridgeTopBottomPalette(palette: BridgeAdaptivePalette?) {
        if (bridgeTopBottomPalette == palette) return
        bridgeTopBottomPalette = palette
        vb.vActionBar.setBridgeAdaptivePalette(palette)
        vb.vTabs.setBridgeAdaptivePalette(palette)
        with(BridgeAdaptiveTopBottom) {
            paintSurface(vb.rlActionBar, palette?.toolbar, R.attr.tbColorDsBgChrome)
            paintSurface(vb.vBridgeToolbarEdge, palette?.line, R.attr.tbColorDsLine)
            paintProgress(vb.progressBar, palette)
            paintBackground(vb.llTabOptionsHint, BridgeAdaptiveTopBottom.Background.HINT, palette)
            paintIcon(vb.ivBridgeTabHint, palette?.text)
            paintText(vb.tvBridgeTabHint, palette?.text, R.attr.tbColorDsInk)
        }
        applyBridgeBottomPalette()
    }

    private fun applyBridgeBottomPalette() {
        val p = bridgeTopBottomPalette
        with(BridgeAdaptiveTopBottom) {
            bridgePageToolsView?.let { paintBackground(it, BridgeAdaptiveTopBottom.Background.GROUP, p) }
            bridgePageToolButtons.forEach {
                paintBackground(it, BridgeAdaptiveTopBottom.Background.SEGMENT, p)
                paintPageToolIcon(it, p)
            }
            bridgePageToolDividers.forEach { paintSurface(it, p?.line, R.attr.tbColorDsLineStrong) }
            bridgeZoomNotice?.let {
                paintBackground(it, BridgeAdaptiveTopBottom.Background.GROUP, p)
                paintText(it, p?.text, R.attr.tbColorDsInk)
            }
        }
    }

    // Native, non-focusable zoom notice anchored above the lower toolbar.
'''),
        ('        }.also { bridgeZoomNotice = it }\n        notice.text',
         '        }.also { bridgeZoomNotice = it; if (bridgeTopBottomPalette != null) applyBridgeBottomPalette() }\n        notice.text'),
        ('                    isFocusable = false\n                }, android.widget.LinearLayout.LayoutParams(hairline, controlHeight - 2 * hairline))',
         '                    isFocusable = false\n                    bridgePageToolDividers.add(this)\n                }, android.widget.LinearLayout.LayoutParams(hairline, controlHeight - 2 * hairline))'),
        ('                    setOnClickListener { action() }\n                }, android.widget.LinearLayout.LayoutParams(controlWidth, controlHeight - 2 * hairline))',
         '                    setOnClickListener { action() }\n                    bridgePageToolButtons.add(this)\n                }, android.widget.LinearLayout.LayoutParams(controlWidth, controlHeight - 2 * hairline))'),
        ('            vb.rlRoot.addView(this, params)\n        }\n    }\n\n    private fun bridgeRevealPageTools()',
         '''            vb.rlRoot.addView(this, params)
            bridgePageToolsView = this
            if (bridgeTopBottomPalette != null) applyBridgeBottomPalette()
        }
    }

    private fun bridgeRevealPageTools()'''),
    ])

    # Update50: avoid no-op widget work; existing bindings above establish the roles.
    edit(view / "ActionBar.kt", [
        ('    private var bridgeSiteInsecure = false',
         '''    private var bridgeSiteInsecure = false
    private var bridgeSiteHost: String? = null
    private var bridgeLastSiteConnection: SiteConnection? = null
    private var bridgeRefreshIcon: Int? = null'''),
        ('            vb.etUrl.setHintTextColor(p?.secondary ?: context.themeColor(R.attr.tbColorDsInkFaint))\n            vb.etUrl.highlightColor = p?.selected ?: bridgeAddressHighlight',
         '''            paintHint(vb.etUrl, p?.secondary, R.attr.tbColorDsInkFaint)
            val highlight = p?.selected ?: bridgeAddressHighlight
            if (vb.etUrl.highlightColor != highlight) vb.etUrl.highlightColor = highlight'''),
        ('            for (entry in buttons.values) {\n                paintBackground(entry.button, Background.SEGMENT, p)\n                paintIcon(entry.button, p?.text)',
         '''            for ((action, entry) in buttons) {
                paintBackground(entry.button, Background.SEGMENT, p)
                // showState() owns these dimmed controls; avoid painting them twice.
                when (action) {
                    BrowserAction.NAVIGATE_BACK, BrowserAction.NAVIGATE_FORWARD,
                    BrowserAction.PAGE_VIDEOS, BrowserAction.DOWNLOADS -> Unit
                    else -> paintIcon(entry.button, p?.text)
                }'''),
        ('        bridgeSeparators.clear()\n        vb.ibMenu.isVisible = close',
         '        bridgeSeparators.clear()\n        bridgeRefreshIcon = null\n        vb.ibMenu.isVisible = close'),
        ('            // Preserve the established strong dimmed/unavailable indication.\n            button.imageAlpha = if (active) OPAQUE else DIMMED',
         '            val alpha = if (active) OPAQUE else DIMMED\n            if (button.imageAlpha != alpha) button.imageAlpha = alpha'),
        ('        if (custom == null) {\n            button.clearColorFilter()\n            button.imageAlpha = if (active) OPAQUE else DIMMED\n        } else {\n            button.setColorFilter(custom, android.graphics.PorterDuff.Mode.SRC_IN)\n            button.imageAlpha = OPAQUE\n        }',
         '''        BridgeAdaptiveTopBottom.paintIcon(button, custom)
        val alpha = if (custom != null || active) OPAQUE else DIMMED
        if (button.imageAlpha != alpha) button.imageAlpha = alpha'''),
        ('                activeDownloads = count\n                showState()',
         '''                if (activeDownloads != count) {
                    activeDownloads = count
                    showState()
                }'''),
        ('    fun setPageVideoCount(count: Int) {\n        pageVideoCount = count',
         '    fun setPageVideoCount(count: Int) {\n        if (pageVideoCount == count) return\n        pageVideoCount = count'),
        ('    fun setNavigationState(canGoBack: Boolean, canGoForward: Boolean, loading: Boolean) {\n        this.canGoBack = canGoBack',
         '    fun setNavigationState(canGoBack: Boolean, canGoForward: Boolean, loading: Boolean) {\n        if (this.canGoBack == canGoBack && this.canGoForward == canGoForward && this.loading == loading) return\n        this.canGoBack = canGoBack'),
        ('            it.setImageResource(action.icon)\n            it.contentDescription = context.getString(action.titleResId)',
         '''            if (bridgeRefreshIcon != action.icon) {
                it.setImageResource(action.icon)
                bridgeRefreshIcon = action.icon
                if (bridgePalette != null) BridgeAdaptiveTopBottom.paintIcon(it, bridgePalette?.text)
            }
            val label = context.getString(action.titleResId)
            if (it.contentDescription != label) it.contentDescription = label'''),
        ('            it.button.contentDescription = if (pageVideoCount > 0) {',
         '            val label = if (pageVideoCount > 0) {'),
        ('                context.getString(R.string.videos_on_page)\n            }',
         '                context.getString(R.string.videos_on_page)\n            }\n            if (it.button.contentDescription != label) it.button.contentDescription = label'),
        ('            it.button.contentDescription = if (activeDownloads > 0) {',
         '            val label = if (activeDownloads > 0) {'),
        ('            if (newDownloadReady) it.button.contentDescription = "${it.button.contentDescription} • ${context.getString(R.string.download_complete)}"',
         '            val description = if (newDownloadReady) "$label • ${context.getString(R.string.download_complete)}" else label\n            if (it.button.contentDescription != description) it.button.contentDescription = description'),
        ('        buttons[BrowserAction.INCOGNITO]?.button?.isActivated = incognitoMode',
         '        buttons[BrowserAction.INCOGNITO]?.button?.let { if (it.isActivated != incognitoMode) it.isActivated = incognitoMode }'),
        ('        button.badge.visibility = if (count > 0) VISIBLE else GONE\n        button.badge.text = count.toString()',
         '''        val visibility = if (count > 0) VISIBLE else GONE
        if (button.badge.visibility != visibility) button.badge.visibility = visibility
        val text = count.toString()
        if (button.badge.text.toString() != text) button.badge.text = text'''),
        ('        bridgeSiteInsecure = connection.insecure\n        vb.ibSite.showSiteConnection(host, connection)',
         '''        if (bridgeSiteHost == host && bridgeLastSiteConnection == connection) return
        bridgeSiteHost = host
        bridgeLastSiteConnection = connection
        bridgeSiteInsecure = connection.insecure
        vb.ibSite.showSiteConnection(host, connection)'''),
        ('        vb.ibSite.imageAlpha = if (host.isNotEmpty()) OPAQUE else DIMMED',
         '        val alpha = if (host.isNotEmpty()) OPAQUE else DIMMED\n        if (vb.ibSite.imageAlpha != alpha) vb.ibSite.imageAlpha = alpha'),
    ])
    edit(view / "tabs/TabsView.kt", [
        ('    adapter.setBridgeAdaptivePalette(palette)\n  }',
         '''    adapter.setBridgeAdaptivePalette(palette)
    // Palette changes do not rebind tab metadata, listeners or favicon work.
    for (index in 0 until vb.rvTabs.childCount) {
      val holder = vb.rvTabs.getChildViewHolder(vb.rvTabs.getChildAt(index)) as? TabsAdapter.TabViewHolder
      holder?.applyBridgePalette(palette)
    }
  }'''),
    ])
    edit(view / "tabs/TabsAdapter.kt", [
        ('        private const val PAYLOAD_BRIDGE_PALETTE = "bridge_palette"\n', ''),
        ('        bridgePalette = palette\n        if (itemCount > 0) notifyItemRangeChanged(0, itemCount, PAYLOAD_BRIDGE_PALETTE)',
         '        bridgePalette = palette'),
        ('''    override fun onBindViewHolder(holder: TabViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == PAYLOAD_BRIDGE_PALETTE })
            holder.applyBridgePalette(bridgePalette)
        else super.onBindViewHolder(holder, position, payloads)
    }''',
         '''    override fun onViewAttachedToWindow(holder: TabViewHolder) {
        super.onViewAttachedToWindow(holder)
        holder.applyBridgePalette(bridgePalette)
    }'''),
    ])
    edit(main / "TvShell.kt", [
        ('        }.also { bridgeZoomNotice = it; if (bridgeTopBottomPalette != null) applyBridgeBottomPalette() }\n        notice.text = activity.getString(R.string.zoom_percent, zoom)',
         '''        }.also { notice ->
            bridgeZoomNotice = notice
            bridgeTopBottomPalette?.let { p ->
                BridgeAdaptiveTopBottom.paintBackground(notice, BridgeAdaptiveTopBottom.Background.GROUP, p)
                BridgeAdaptiveTopBottom.paintText(notice, p.text, R.attr.tbColorDsInk)
            }
        }
        val zoomText = activity.getString(R.string.zoom_percent, zoom)
        if (notice.text != zoomText) notice.text = zoomText'''),
    ])
    edit(root / "app/src/test/java/com/phlox/tvwebbrowser/activity/main/view/ActionBarLayoutTest.kt", [
        ('    fun stateSurvivesARebuild() {', """    fun repeatedStateRetainsDrawablesAndRefreshAndSecurityTransitionsStillWork() {
        bar.setLayout(BarLayout.DEFAULT) { true }
        val p = com.phlox.tvwebbrowser.activity.main.BridgeAdaptivePalette.fromRgb(0xd832aa)
        bar.setBridgeAdaptivePalette(p)
        bar.setNavigationState(false, true, false)
        val back = bar.buttonOf(BrowserAction.NAVIGATE_BACK) as android.widget.ImageButton
        val refresh = bar.buttonOf(BrowserAction.REFRESH_PAGE) as android.widget.ImageButton
        val backFilter = back.colorFilter
        val refreshIcon = refresh.drawable
        val refreshBg = refresh.background
        repeat(10) {
            bar.setNavigationState(false, true, false)
            bar.setPageVideoCount(0)
            bar.setNewDownloadReady(false)
        }
        assertSame(backFilter, back.colorFilter)
        assertSame(refreshIcon, refresh.drawable)
        assertSame(refreshBg, refresh.background)
        bar.setNavigationState(false, true, true)
        assertEquals(activity.getString(R.string.stop_loading), refresh.contentDescription)
        assertSame(backFilter, back.colorFilter)

        val site = bar.findViewById<android.widget.ImageButton>(R.id.ibSite)
        bar.setSiteState("example.org", com.phlox.tvwebbrowser.browser.SiteConnection.SECURE)
        val secureIcon = site.drawable
        repeat(10) { bar.setSiteState("example.org", com.phlox.tvwebbrowser.browser.SiteConnection.SECURE) }
        assertSame(secureIcon, site.drawable)
        assertEquals(android.graphics.PorterDuffColorFilter(p.text, android.graphics.PorterDuff.Mode.SRC_IN), site.colorFilter)
        bar.setSiteState("example.org", com.phlox.tvwebbrowser.browser.SiteConnection.HTTP)
        assertNull(site.colorFilter)
        assertTrue(site.contentDescription.toString().contains("example.org"))
        bar.setSiteState("example.org", com.phlox.tvwebbrowser.browser.SiteConnection.SECURE)
        assertEquals(android.graphics.PorterDuffColorFilter(p.text, android.graphics.PorterDuff.Mode.SRC_IN), site.colorFilter)
    }

    @Test
    fun stateSurvivesARebuild() {"""),
    ])
