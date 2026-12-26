"""Minimal deterministic synthetic overlay fixture for the menu role generator."""
from pathlib import Path
import xml.etree.ElementTree as ET
import adaptive_menu_overlay as menus

def augment(root: Path):
    res=root/'app/src/main/res';src=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    def put(path,text):
        if not path.exists():
            path.parent.mkdir(parents=True,exist_ok=True);path.write_text(text)
    xml='''<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android" android:layout_width="match_parent" android:layout_height="wrap_content" android:background="@drawable/ds_menu_bg" android:tag="fixture-app-tag"><TextView android:layout_width="wrap_content" android:layout_height="wrap_content" android:textColor="?attr/tbColorDsInk"/></LinearLayout>'''
    for name in menus.STATIC+menus.DYNAMIC:put(res/'layout'/f'{name}.xml',xml)
    put(res/'values/styles.xml','<resources/>')
    for name in ('ds_dialog_bg','ds_settings_key_bg','ds_menu_row_bg','ds_icon_button_bg','ds_menu_bg'):
        put(res/'drawable'/f'{name}.xml','<shape xmlns:android="http://schemas.android.com/apk/res/android"><solid android:color="?attr/tbColorDsSurface"/></shape>')
    names=('AnchoredOverlayView','SettingsRowsView','SettingsScreenView','PopupMenuView','BookmarksPanelView','DownloadsPanelView','DownloadsScreenView','HistoryScreenView','SiteSettingsView','SitePanelView','TabMenuView','CursorMenuView','TvSendScreenView','BarLayoutEditorView','BookmarkRows','HistoryRows','ClearBrowsingDataDialog','ClearDownloadsDialog','DownloadConfirmDialog','VideosPanelView','TvFindBarView','AddressSuggestionsView')
    for name in names:put(src/'view'/f'{name}.kt','import com.phlox.tvwebbrowser.R\n')
    (src/'view/AnchoredOverlayView.kt').write_text('import com.phlox.tvwebbrowser.R\n    visibility = VISIBLE\n    visibility = GONE\n')
    put(src/'AppSettings.kt','')
    put(src/'MainActivity.kt','')
    bridge=src/'BridgeFileService.kt';put(bridge,'')
    if 'try { dialog.show(); reconcile(owner) }' not in bridge.read_text():
        bridge.write_text(bridge.read_text()+'\ntry { dialog.show(); reconcile(owner) }\n')
    shell=src/'TvShell.kt';put(shell,'')
    text=shell.read_text()
    for anchor in ('    override fun render(state: CurrentTabState) {','            override fun onDestroy(owner: LifecycleOwner) {'):
        if anchor not in text:text+='\n'+anchor+'\n}\n'
    shell.write_text(text)

def verify(root: Path):
    res=root/'app/src/main/res';src=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    assert 'bridge-menu:bg=#ds_menu_bg' in (res/'layout/view_popup_menu.xml').read_text()
    assert 'bridge-menu:text=text' in (res/'layout/view_popup_menu.xml').read_text()
    assert 'setColor(p.panel)' in (src/'BridgeAdaptiveMenuDrawables.kt').read_text()
    assert 'applyBridgeMenusPalette' in (src/'TvShell.kt').read_text()
    assert 'BridgeAdaptiveMenus.bindDialog(dialog)' in (src/'BridgeFileService.kt').read_text()

    # Keyed semantics must not consume ordinary Android view tags (for example
    # a holder can write view.tag while adaptive is OFF and later re-enable).
    a=menus.A
    popup=ET.parse(res/'layout/view_popup_menu.xml').getroot()
    assert [t.attrib[a+'value'] for t in popup.iter('tag') if t.attrib.get(a+'id')=='@id/bridge_adaptive_menu_roles']
    assert popup.attrib.get(a+'tag')=='fixture-app-tag'
    ids=(res/'values/bridge_adaptive_menu_ids.xml').read_text()
    assert all(n in ids for n in ('bridge_adaptive_menu_roles','bridge_adaptive_menu_dynamic','bridge_adaptive_menu_busy'))
    binder=(src/'BridgeAdaptiveMenus.kt').read_text()
    apply=binder.split('    fun apply(activity:',1)[1].split('    fun detach',1)[0]
    assert apply.index('if (palette == null)')<apply.index('roots.forEach')
    assert 'if (current != null) stopAdaptive()' in apply
    stop=binder.split('    private fun stopAdaptive()',1)[1].split('    fun bind(root:',1)[0]
    for cleanup in ('removeOnAttachStateChangeListener','setOnHierarchyChangeListener(null)',
                    'removeOnChildAttachStateChangeListener','entries.clear()','inspectedViews.clear()',
                    'boundRoots.clear()'):
        assert cleanup in stop,cleanup
    bind=binder.split('    fun bind(root:',1)[1].split('    fun reveal(',1)[0]
    assert 'if (current == null' in bind
    assert 'root.tag = null' not in binder

    assert 'ViewTreeObserver' not in binder and 'drainPending' not in binder
    assert 'entries.toList()' not in apply
    assert 'if (visible(it)) reveal(it)' in apply
    assert 'if (visible(child)) revealVisible(child)' in binder
    assert 'if (view.visibility == visibility) return' in binder
    assert 'BridgeAdaptiveMenus.setVisibility(this, VISIBLE)' in (src/'view/AnchoredOverlayView.kt').read_text()
