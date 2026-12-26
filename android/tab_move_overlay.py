"""TV tab strip draft/reorder source overlay. Apply AFTER all other v53 overlays."""
import xml.etree.ElementTree as ET

def apply(root, here):
    main=root/'app/src/main/java/com/phlox/tvwebbrowser'
    pkg=main/'activity/main'
    def edit(path,pairs):
        text=path.read_text()
        for old,new in pairs:
            assert text.count(old)==1,(str(path),old[:150],text.count(old))
            text=text.replace(old,new,1)
        path.write_text(text)

    edit(main/'browser/BrowserController.kt', [
        ('    fun moveTab(tab: BrowserTab, offset: Int): Boolean {',
         '''    /** Commit one validated whole order, once. Selection and engines are untouched. */
    internal fun commitTabMove(expected: List<BrowserTab>, order: List<BrowserTab>): Boolean {
        if (!BridgeTabMove.sameOrder(tabsStates, expected) ||
            !BridgeTabMove.sameMembers(expected, order)) return false
        if (!BridgeTabMove.sameOrder(expected, order)) tabsStates.replaceAll(order)
        return true
    }

    fun moveTab(tab: BrowserTab, offset: Int): Boolean {'''),
    ])
    edit(pkg/'view/TabMenuView.kt', [
        ('New tab to the right, Move left, Move right.', 'New tab to the right, Move tab.'),
        ('        fun moveTab(tab: BrowserTab, offset: Int)', '        fun beginMoveTab(tab: BrowserTab)'),
        ('''        onRow(vb.llMoveLeft) { callback?.moveTab(it, -1) }
        onRow(vb.llMoveRight) { callback?.moveTab(it, 1) }''',
         '        onRow(vb.llMoveTab) { callback?.beginMoveTab(it) }'),
        ('''        setUsable(vb.llMoveLeft, index > 0)
        setUsable(vb.llMoveRight, index < count - 1)''',
         '        setUsable(vb.llMoveTab, count > 1 && index in 0 until count)'),
        ('        vb.llMoveRight.nextFocusDownId = if (preview) R.id.llSaveGeneratedHome else R.id.llMoveRight',
         '        vb.llMoveTab.nextFocusDownId = if (preview) R.id.llSaveGeneratedHome else R.id.llMoveTab'),
    ])
    # Retain the existing adaptive keyed role tags and native geometry; remove
    # the second old row and its separator, change all focus links to one row.
    layout=root/'app/src/main/res/layout/view_tab_menu.xml'
    a='{http://schemas.android.com/apk/res/android}'
    ET.register_namespace('android','http://schemas.android.com/apk/res/android')
    ET.register_namespace('tools','http://schemas.android.com/tools')
    doc=ET.parse(layout)
    menu=next(v for v in doc.iter() if v.get(a+'id')=='@+id/llMenu')
    rows=list(menu)
    left=next(v for v in rows if v.get(a+'id')=='@+id/llMoveLeft')
    right=next(v for v in rows if v.get(a+'id')=='@+id/llMoveRight')
    separator=rows[rows.index(right)-1]
    assert separator.tag=='View' and separator.get('style')=='@style/Widget.TVBro.MenuSeparator'
    menu.remove(separator)
    menu.remove(right)
    for element in doc.iter():
        for key,value in list(element.attrib.items()):
            if 'llMoveLeft' in value or 'llMoveRight' in value:
                element.set(key,value.replace('llMoveLeft','llMoveTab').replace('llMoveRight','llMoveTab'))
    next(v for v in left.iter('ImageView')).set(a+'src','@drawable/ic_bridge_move_horizontal')
    next(v for v in left.iter('TextView')).set(a+'text','@string/bridge_move_tab')
    doc.write(layout,encoding='utf-8',xml_declaration=True)

    edit(pkg/'view/tabs/TabsAdapter.kt', [
        ('''    override fun getItemCount(): Int {
        return tabsCopy.size
    }''',
         '''    override fun getItemCount(): Int {
        return tabsCopy.size
    }

    internal fun displayedIndex(tab: BrowserTab): Int = tabsCopy.indexOfFirst { it === tab }

    /** Preview one move without changing BrowserTab.position or the controller. */
    internal fun moveDraft(tab: BrowserTab, from: Int, to: Int): Boolean {
        if (from !in tabsCopy.indices || to !in tabsCopy.indices || tabsCopy[from] !== tab) return false
        tabsCopy.add(to,tabsCopy.removeAt(from))
        notifyItemMoved(from,to)
        return true
    }'''),
        ('                if (hasFocus && previewed != tabState) {',
         '                if (hasFocus && !tabsView.isMovingTab && previewed != tabState) {'),
    ])

    edit(pkg/'view/tabs/TabsView.kt', [
        ('import com.phlox.tvwebbrowser.browser.BrowserController',
         'import com.phlox.tvwebbrowser.browser.BrowserController\nimport com.phlox.tvwebbrowser.browser.BridgeTabMove'),
        ('  private var activeTab: BrowserTab? = null',
         '''  private var activeTab: BrowserTab? = null
  private var moveDraft: BridgeTabMove<BrowserTab>? = null
  internal val movingTab: BrowserTab? get() = moveDraft?.tab
  internal val isMovingTab: Boolean get() = moveDraft != null
  internal var onMoveModeChanged: ((Boolean) -> Unit)? = null

  internal fun beginTabMove(tab: BrowserTab): Boolean {
    if (moveDraft != null || controller.tabsStates.size < 2 ||
        controller.tabsStates.none { it === tab }) return false
    moveDraft = BridgeTabMove(controller.tabsStates,tab)
    adapter.previewed = tab
    focusTab(tab)
    onMoveModeChanged?.invoke(true)
    return true
  }

  internal fun stepTabMove(offset: Int) {
    val draft=moveDraft ?: return
    if (!draft.isCurrent(controller.tabsStates)) { finishTabMove(false); return }
    val step=draft.step(offset) ?: return
    if (!adapter.moveDraft(draft.tab,step.from,step.to)) {
      finishTabMove(false)
      return
    }
    // Stable item identity retains focus; bring the moved card wholly on screen.
    focusTab(draft.tab)
    scrollToShow(step.to)
  }

  internal fun finishTabMove(commit: Boolean, refocus: Boolean = true) {
    val draft=moveDraft ?: return
    moveDraft=null
    val committed=commit && controller.commitTabMove(draft.original,draft.order())
    if (!committed) adapter.onTabListChanged()
    if (refocus && draft.tab in controller.tabsStates) focusTab(draft.tab)
    onMoveModeChanged?.invoke(false)
  }'''),
        ('''    if (isInEditMode) return
    controller.tabsStates.unsubscribe(listChangeObserver)''',
         '''    if (isInEditMode) return
    finishTabMove(false,refocus=false)
    controller.tabsStates.unsubscribe(listChangeObserver)'''),
        ('''  fun onTabUpdated(tab: BrowserTab) {
    //the update is delivered asynchronously, the tab may be already closed
    val tabIndex = controller.tabsStates.indexOf(tab)''',
         '''  fun onTabUpdated(tab: BrowserTab) {
    // An async metadata update follows the visual draft's identity, not its old controller position.
    val tabIndex = adapter.displayedIndex(tab)'''),
        ('''  fun focusTab(tab: BrowserTab) {
    val index = controller.tabsStates.indexOf(tab)''',
         '''  fun focusTab(tab: BrowserTab) {
    val index = adapter.displayedIndex(tab)'''),
        ('''  private fun scrollToSeeCurrentTab() {
    val lm = (vb.rvTabs.layoutManager as LinearLayoutManager)''',
         '''  private fun scrollToSeeCurrentTab() {
    if (current < 0) return
    val lm = (vb.rvTabs.layoutManager as LinearLayoutManager)'''),
        ('''  private val listChangeObserver: (ObservableList<BrowserTab>) -> Unit = {
    adapter.onTabListChanged()

    scrollToSeeCurrentTab()
  }''',
         '''  private val listChangeObserver: (ObservableList<BrowserTab>) -> Unit = {
    // A remote close/open/reorder owns the real list. Abort the visual draft
    // instead of merging it or restoring any removed tabs.
    val draft=moveDraft
    if (draft != null) {
      finishTabMove(false,refocus=false)
      if (draft.tab !in controller.tabsStates) adapter.previewed = controller.currentTab.value
    } else adapter.onTabListChanged()
    scrollToSeeCurrentTab()
    if (draft != null && draft.tab in controller.tabsStates) focusTab(draft.tab)
  }'''),
        ('''  private val currentTabObserver: (value: BrowserTab?) -> Unit =  {
    //the previous and the new current tab change their look''',
         '''  private val currentTabObserver: (value: BrowserTab?) -> Unit =  {
    if (moveDraft != null && it !== activeTab) finishTabMove(false,refocus=false)
    //the previous and the new current tab change their look'''),
    ])

    edit(pkg/'TvShell.kt', [
        ('''        override fun moveTab(tab: BrowserTab, offset: Int) {
            if (!controller.moveTab(tab, offset)) return
            //the tab keeps its view (and the focus) when it moves; the tab it traded places with stays in view
            vb.vTabs.post {
                vb.vTabs.focusTab(tab)
                vb.vTabs.scrollToShow(controller.tabsStates.indexOf(tab) - offset)
            }
        }''',
         '''        override fun beginMoveTab(tab: BrowserTab) {
            vb.vTabs.beginTabMove(tab)
        }'''),
        ('''        override fun onTitleSelected(index: Int) {
            syncTabWithTitles()''',
         '''        override fun onTitleSelected(index: Int) {
            if (vb.vTabs.isMovingTab) { vb.vTabs.finishTabMove(true); return }
            syncTabWithTitles()'''),
        ('''        override fun showTabMenu(tab: BrowserTab, view: View) {
            tabOptionsHintAnchor = null''',
         '''        override fun showTabMenu(tab: BrowserTab, view: View) {
            if (vb.vTabs.isMovingTab) return
            tabOptionsHintAnchor = null'''),
        ('''    private var tabOptionsHintAnchor: View? = null''',
         '''    private var tabOptionsHintAnchor: View? = null
    private val bridgeTabMoveBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = vb.vTabs.finishTabMove(false)
    }

    private fun updateBridgeTabMoveHint(moving: Boolean) {
        bridgeTabMoveBack.isEnabled = moving
        vb.tvBridgeTabHint.setText(if (moving) R.string.bridge_move_tab_hint else R.string.tab_options)
        vb.ivBridgeTabHint.setImageResource(if (moving) R.drawable.ic_bridge_move_horizontal else R.drawable.ic_chevron_down)
        val target=vb.vTabs.movingTab
        tabOptionsHintAnchor=activity.currentFocus?.takeIf { it.tag is BrowserTab &&
            (!moving || it.tag === target) && vb.rlActionBar.isVisible && !vb.vTabMenu.isOpen }
        placeTabOptionsHint()
    }

    private fun dispatchBridgeTabMove(event: KeyEvent): Boolean {
        if (!vb.vTabs.isMovingTab) return false
        val rtl=vb.vTabs.layoutDirection == View.LAYOUT_DIRECTION_RTL
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    val offset=if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                    vb.vTabs.stepTabMove(if (rtl) -offset else offset)
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (event.action == KeyEvent.ACTION_UP) vb.vTabs.finishTabMove(true)
                true
            }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                if (event.action == KeyEvent.ACTION_UP) vb.vTabs.finishTabMove(false)
                true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> true
            else -> false
        }
    }'''),
        ('''        val showHint = newFocus != null && newFocus.tag is BrowserTab && !vb.vTabMenu.isOpen && vb.rlActionBar.isVisible''',
         '''        val moving=vb.vTabs.movingTab
        val showHint = newFocus != null && newFocus.tag is BrowserTab &&
            (moving == null || newFocus.tag === moving) && !vb.vTabMenu.isOpen && vb.rlActionBar.isVisible'''),
        ('''        tabOptionsHintAnchor = if (showHint) newFocus else null''',
         '''        tabOptionsHintAnchor = if (showHint) newFocus else
            tabOptionsHintAnchor?.takeIf { moving != null && it.tag === moving && it.isAttachedToWindow }'''),
        ('''        if (anchor == null || !anchor.isAttachedToWindow || !anchor.hasFocus()) {''',
         '''        if (anchor == null || !anchor.isAttachedToWindow ||
            (!anchor.hasFocus() && vb.vTabs.movingTab !== anchor.tag)) {'''),
        ('''        val x = (tabPosition[0] - rootPosition[0] + activity.resources.getDimensionPixelSize(R.dimen.ds_tab_hint_offset_x)).toFloat()''',
         '''        val rawX = (tabPosition[0] - rootPosition[0] + activity.resources.getDimensionPixelSize(R.dimen.ds_tab_hint_offset_x)).toFloat()
        val x = if (vb.vTabs.isMovingTab)
            rawX.coerceIn(0f,(vb.rlRoot.width-hint.width).coerceAtLeast(0).toFloat()) else rawX'''),
        ('''    override fun dispatchKeyEvent(event: KeyEvent): Boolean {''',
         '''    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (dispatchBridgeTabMove(event)) return true'''),
        ('        vb.vTabs.listener = tabsListener',
         '        vb.vTabs.listener = tabsListener\n        vb.vTabs.onMoveModeChanged = ::updateBridgeTabMoveHint'),
        ('''            override fun onPause(owner: LifecycleOwner) {
                vb.vPlayerScreen.onPause()''',
         '''            override fun onPause(owner: LifecycleOwner) {
                vb.vTabs.finishTabMove(false,refocus=false)
                vb.vPlayerScreen.onPause()'''),
        ('        add(vb.vTabMenu.backCallback)',
         '        add(vb.vTabMenu.backCallback)\n        add(bridgeTabMoveBack)'),
        ('''    private fun hideMenuOverlay() {''',
         '''    private fun hideMenuOverlay() {
        vb.vTabs.finishTabMove(false,refocus=false)'''),
    ])

    tests=root/'app/src/test/java/com/phlox/tvwebbrowser/browser'
    (main/'browser/BridgeTabMove.kt').write_bytes((here/'BridgeTabMove.kt').read_bytes())
    (tests/'BridgeTabMoveTest.kt').write_bytes((here/'BridgeTabMoveTest.kt').read_bytes())
    res=root/'app/src/main/res'
    (res/'drawable/ic_bridge_move_horizontal.xml').write_bytes((here/'ic_bridge_move_horizontal.xml').read_bytes())
    for locale,name in [('values','bridge_tab_move.xml'),('values-pl','bridge_tab_move_pl.xml')]:
        target=res/locale/'bridge_tab_move.xml'
        target.parent.mkdir(parents=True,exist_ok=True)
        target.write_bytes((here/name).read_bytes())
