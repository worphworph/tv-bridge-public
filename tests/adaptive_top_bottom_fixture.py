"""Test-only source anchor fixtures for adaptive_top_bottom_overlay.py."""
from pathlib import Path

def augment(root):
    root = Path(root)
    main = root / 'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    layout = root / 'app/src/main/res/layout'
    actionbar = main / 'view/ActionBar.kt'
    with actionbar.open('a') as f:
        f.write('''
import com.phlox.tvwebbrowser.activity.main.AddressSuggestions
    private val buttons = LinkedHashMap<BrowserAction, BarButton>()
        buttons.clear()
        vb.ibMenu.isVisible = close
        showState()
        focusedAction?.let
    private fun separator(): View = LayoutInflater.from(context).inflate(R.layout.view_bar_separator, this, false)
        vb.ibSite.showSiteConnection(host, connection)
        vb.ibSite.imageAlpha = if (host.isNotEmpty()) OPAQUE else DIMMED
                activeDownloads = count
                showState()
    fun setPageVideoCount(count: Int) {
        pageVideoCount = count
    fun setNavigationState(canGoBack: Boolean, canGoForward: Boolean, loading: Boolean) {
        this.canGoBack = canGoBack
            it.setImageResource(action.icon)
            it.contentDescription = context.getString(action.titleResId)
            it.button.contentDescription = if (pageVideoCount > 0) {
                context.getString(R.string.videos_on_page)
            }
            it.button.contentDescription = if (activeDownloads > 0) {
        buttons[BrowserAction.INCOGNITO]?.button?.isActivated = incognitoMode
        button.badge.visibility = if (count > 0) VISIBLE else GONE
        button.badge.text = count.toString()
''')
    tabs = main/'view/tabs'
    tabs.mkdir(parents=True, exist_ok=True)
    (tabs/'TabsView.kt').write_text('''import com.phlox.tvwebbrowser.R
  private val adapter: TabsAdapter = TabsAdapter(this)
''')
    (tabs/'TabsAdapter.kt').write_text('''import com.phlox.tvwebbrowser.R
        const val PAYLOAD_UPDATE = "update"
    var controller: BrowserController? = null
    override fun getItemCount(): Int {
        return tabsCopy.size
    }
        val vb = ViewHorizontalWebtabItemBinding.bind(itemView)
            vb.root.isActivated = tabState == controller?.currentTab?.value
''')
    (layout/'view_actionbar.xml').write_text('    <View style="@style/Widget.TVBro.FieldDivider" />\n')
    (layout/'activity_main.xml').write_text('''        <!-- the bottom edge of the bar; the tabs are drawn over it -->
        <View
        <ImageView
            android:layout_width="@dimen/ds_tab_hint_icon"
        <TextView
            style="@style/Widget.TVBro.Text.TabTitle"
''')

def verify(root):
    root = Path(root)
    main = root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    shell=(main/'TvShell.kt').read_text()
    action=(main/'view/ActionBar.kt').read_text()
    tabs=(main/'view/tabs/TabsAdapter.kt').read_text()
    binder=(main/'BridgeAdaptiveTopBottom.kt').read_text()
    assert 'private fun applyBridgeTopBottomPalette(palette: BridgeAdaptivePalette?)' in shell
    assert 'bridgePageToolsView = this' in shell
    assert 'bridgePageToolButtons.add(this)' in shell and 'bridgePageToolDividers.add(this)' in shell
    assert 'paintPageToolIcon(it, p)' in shell and 'bridgeZoomNotice?.let' in shell
    assert 'vb.vTabs.setBridgeAdaptivePalette(palette)' in shell
    assert 'paintBackground(vb.llAddress, Background.ADDRESS, p)' in action
    assert 'paintIcon(vb.ibSite, p?.text?.takeUnless { bridgeSiteInsecure })' in action
    assert 'PAYLOAD_BRIDGE_PALETTE' not in tabs and 'holder.applyBridgePalette(bridgePalette)' in tabs
    assert 'notifyItemRangeChanged' not in tabs
    tabs_view=(main/'view/tabs/TabsView.kt').read_text()
    assert 'holder?.applyBridgePalette(palette)' in tabs_view
    assert 'bridgeLastSiteConnection == connection' in action
    assert 'this.loading == loading) return' in action
    assert 'bridgeRefreshIcon != action.icon' in action
    assert 'previous.apply(palette)' in binder and 'shape.setStroke(strokeWidth, next)' in binder
    assert 'view.setBackgroundResource(role.resource)' in binder
    assert 'paintPageToolIcon(view: ImageView, palette: BridgeAdaptivePalette?)' in binder
    # A new palette changes known semantic state drawables, not matching old ARGB.
    assert 'mapColor(' not in binder and 'getChildAt(' not in binder
    assert 'BridgeAdaptiveTopBottomTest.kt' in '\n'.join(str(p) for p in root.rglob('BridgeAdaptiveTopBottomTest.kt'))
