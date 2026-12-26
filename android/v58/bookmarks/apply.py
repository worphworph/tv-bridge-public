from pathlib import Path
import sys, shutil
root=Path(sys.argv[1])
here=Path(__file__).parent
base="app/src/main/java/com/phlox/tvwebbrowser/"
common="app/common/src/main/java/com/phlox/tvwebbrowser/"
def change(path, pairs):
    p=root/path; s=p.read_text()
    for a,b in pairs:
        assert s.count(a)==1,(path,a,s.count(a))
        s=s.replace(a,b)
    p.write_text(s)
def inject(path, pairs):
    change(path, pairs)
shutil.copyfile(here/'BridgeLocalBookmarks.kt',root/(common+'BridgeLocalBookmarks.kt'))
change(common+'BridgeGeneratedPreview.kt',[('    fun mainFrameDocument(url: String): MainFrameDocument? {','    fun isStoredDocumentValid(url: String): Boolean = decodeAuthored(url) != null\n\n    fun mainFrameDocument(url: String): MainFrameDocument? {')])
change(base+'activity/main/BridgeDisplayText.kt',[('value.startsWith("data:", ignoreCase = true)','com.phlox.tvwebbrowser.BridgeLocalBookmarks.reserved(value) || value.startsWith("data:", ignoreCase = true)'),('if (isRawPayload(value)) "" else prefix(value, ADDRESS_EDITOR_LIMIT)','if (com.phlox.tvwebbrowser.BridgeLocalBookmarks.reserved(value)) PRIVATE_PAGE\n        else if (isRawPayload(value)) "" else prefix(value, ADDRESS_EDITOR_LIMIT)')])
change(base+'activity/main/BookmarksNavigator.kt',[
('import com.phlox.tvwebbrowser.Config','import com.phlox.tvwebbrowser.Config\nimport com.phlox.tvwebbrowser.AppContext\nimport com.phlox.tvwebbrowser.BridgeLocalBookmarks\nimport com.phlox.tvwebbrowser.BridgeGeneratedPreview'),
('class PageInfo(val title: String, val url: String) {','class PageInfo(val title: String, val url: String, internal val generatedTransport: String? = null) {'),
('                if (url.isBlank()','''                if (BridgeGeneratedPreview.isUrl(url)) {
                    if (tab.incognito || AppContext.kidsProfile) return null
                    val alias = runCatching { BridgeLocalBookmarks.aliasFor(AppContext.get(), url) }.getOrNull() ?: return null
                    return PageInfo(BridgeDisplayText.title(tab.title, url), alias, url)
                }
                if (url.isBlank()'''),
('takeUnless { BridgeDisplayText.isPrivateAddress(it.url) }','takeUnless { BridgeDisplayText.isPrivateAddress(it.url) && it.generatedTransport == null }'),
('val item = addPage(info, page.id)\n            render(page, keyOf(item), 0)','val item = addPage(info, page.id) ?: return@launch\n            render(page, keyOf(item), 0)'),
('suspend fun addPage(info: PageInfo, folder: Long = ROOT): FavoriteItem {','''suspend fun addPage(info: PageInfo, folder: Long = ROOT): FavoriteItem? {
        if (BridgeLocalBookmarks.reserved(info.url)) {
            val transport = info.generatedTransport
            if (transport == null || AppContext.kidsProfile ||
                !BridgeLocalBookmarks.save(context, info.url, transport,
                    favorites.all().mapNotNull { it.url }.toSet())) {
                host.showMessage(R.drawable.ic_favorites, "Local page unavailable")
                return null
            }
            favorites.findByUrl(info.url)?.let { return it }
        } else if (BridgeLocalBookmarks.privateBookmark(info.url)) return null'''),
('if (trimmedUrl.isEmpty()) return Field.URL','''if (trimmedUrl.isEmpty()) return Field.URL
            if (BridgeLocalBookmarks.reserved(originalUrl) && trimmedUrl != originalUrl) return Field.URL
            if (BridgeLocalBookmarks.privateBookmark(trimmedUrl) && trimmedUrl != originalUrl) return Field.URL''')
])
# Shared native resolver; no normal navigation call resolves aliases.
p=root/(base+'activity/main/NativeLocalBookmark.kt')
p.write_text('''package com.phlox.tvwebbrowser.activity.main
import android.content.Context
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.BridgeLocalBookmarks
import com.phlox.tvwebbrowser.model.BrowserTab
internal fun resolveNativeBookmark(context: Context, tab: BrowserTab?, url: String): String? {
    if (!BridgeLocalBookmarks.reserved(url)) return url.takeUnless { BridgeLocalBookmarks.privateBookmark(it) }
    if (tab == null || tab.incognito || AppContext.kidsProfile ||
        BridgeEngineSelection.active != BridgeEngineSelection.CHROMIUM) return null
    return BridgeLocalBookmarks.read(context, url)
}
''')
for shell in ('TvShell','PhoneShell'):
    p=base+'activity/main/'+shell+'.kt'
    old='''        override fun openBookmark(url: String) {
            hideMenuOverlay()
            host.navigateUser(url)
        }''' if shell=='TvShell' else '        override fun openBookmark(url: String) = host.navigateUser(url)'
    hide='            hideMenuOverlay()\n' if shell=='TvShell' else ''
    change(p,[(old,'''        override fun openBookmark(url: String) {
            val resolved = resolveNativeBookmark(activity, controller.currentTab.value, url)
                ?: return showMessage(R.drawable.ic_favorites, "Local page unavailable")
'''+hide+'''            host.navigateUser(resolved)
        }'''),('            host.openInNewTab(url, controller.tabsStates.size)\n        }\n\n        //the home page','''            val resolved = resolveNativeBookmark(activity, controller.currentTab.value, url)
                ?: return showMessage(R.drawable.ic_favorites, "Local page unavailable")
            host.openInNewTab(resolved, controller.tabsStates.size)
        }

        //the home page''')])
change(base+'data/FavoritesRepository.kt',[
('return items.filter { !it.url.isNullOrBlank() }','return items.filter { !it.url.isNullOrBlank() && !com.phlox.tvwebbrowser.BridgeLocalBookmarks.privateBookmark(it.url) }'),
('children(folder).map { item ->','children(folder).filterNot { com.phlox.tvwebbrowser.BridgeLocalBookmarks.privateBookmark(it.url) }.map { item ->'),
('        val importer = Importer(saved)','''        fun portable(items: List<BookmarksHtml.Node>): List<BookmarksHtml.Node> = items.mapNotNull { node ->
            when (node) {
                is BookmarksHtml.Link -> node.takeUnless { com.phlox.tvwebbrowser.BridgeLocalBookmarks.privateBookmark(it.url) }
                is BookmarksHtml.Folder -> node.copy(children = portable(node.children))
            }
        }
        val safeNodes = portable(nodes)
        val importer = Importer(saved)'''),
('importer.importIntoNewFolder(nodes, folderName)','importer.importIntoNewFolder(safeNodes, folderName)'),
('importer.merge(nodes, ROOT)','importer.merge(safeNodes, ROOT)')
])
change(base+'activity/main/dialogs/favorites/FavoriteEditorDialog.kt',[
('etUrl.setText(item.url)','''val local = com.phlox.tvwebbrowser.BridgeLocalBookmarks.reserved(item.url)
        etUrl.setText(if (local) "Local page" else item.url)
        if (local) etUrl.isEnabled = false'''),
('                //add https:// if url not starts with any schema','''                if (local) {
                    callback.onDone(item)
                    return@setPositiveButton
                }
                if (com.phlox.tvwebbrowser.BridgeLocalBookmarks.privateBookmark(urlStr)) return@setPositiveButton
                //add https:// if url not starts with any schema''')
])
change(common+'model/HomePageLink.kt',[
('            put("url", url)','''            val local = com.phlox.tvwebbrowser.BridgeLocalBookmarks.privateBookmark(url)
            put("url", if (local) "" else url)
            put("local_bookmark", local)'''),
('put("favicon", favicon)','put("favicon", if (local) null else favicon)'),
('put("dest_url", dest_url)','put("dest_url", if (local) null else dest_url)'),
('put("description", description)','put("description", if (local) "Local page" else description)')
])
change(common+'webengine/WebEngineCallbacks.kt', [('    fun onEditHomePageBookmarkSelected(index: Int)','    fun onOpenLocalHomeBookmark(index: Int, favoriteId: String) {}\n    fun onEditHomePageBookmarkSelected(index: Int)')])
change(base+'webengine/webview/AndroidJSInterface.kt', [('    @JavascriptInterface\n    fun onEditBookmark(index: Int)', '''    @JavascriptInterface
    fun onOpenLocalBookmark(index: Int, favoriteId: String) {
        onHomePage { callback -> callback.onOpenLocalHomeBookmark(index, favoriteId) }
    }

    @JavascriptInterface
    fun onEditBookmark(index: Int)''')])
change(base+'activity/main/TabUiHost.kt', [('    override fun onEditHomePageBookmarkSelected(index: Int) {','''    override fun onOpenLocalHomeBookmark(index: Int, favoriteId: String) {
        if (controller.currentTab.value !== tab || tab.incognito || AppContext.kidsProfile) return
        val link = controller.homePageLinks.links.value.firstOrNull {
            it.order == index && it.favoriteId?.toString() == favoriteId
        } ?: return
        if (!com.phlox.tvwebbrowser.BridgeLocalBookmarks.reserved(link.url)) return
        val resolved = resolveNativeBookmark(activity, tab, link.url)
        if (resolved == null) {
            Toast.makeText(activity, "Local page unavailable", Toast.LENGTH_SHORT).show()
            return
        }
        (activity as? MainActivity)?.navigateUser(resolved)
    }

    override fun onEditHomePageBookmarkSelected(index: Int) {''')])
change('app/src/main/assets/pages/home/index.js', [
('function onSuggestionClicked(index) {','function onSuggestionClicked(index, event) {'),
('    var url = bookmark.dest_url ? bookmark.dest_url : bookmark.url;','''    if (bookmark.local_bookmark) {
        if (event && event.isTrusted && window.TVBro && typeof TVBro.onOpenLocalBookmark === "function")
            TVBro.onOpenLocalBookmark(index, String(bookmark.favoriteId));
        return;
    }
    var url = bookmark.dest_url ? bookmark.dest_url : bookmark.url;'''),
('function () { onSuggestionClicked(index); }','function (event) { onSuggestionClicked(index, event); }')
])
change(base+'activity/main/MainActivity.kt',[
('standalone, denial == null, tab?.url,','standalone, denial == null, tab?.url?.takeUnless { com.phlox.tvwebbrowser.BridgeLocalBookmarks.isStored(this@MainActivity, it) },'),
('val items = if (query.isNotEmpty()) favorites.search(query)','val items = (if (query.isNotEmpty()) favorites.search(query)'),
('else favorites.all()\n                        val offset','else favorites.all()).filterNot { com.phlox.tvwebbrowser.BridgeLocalBookmarks.privateBookmark(it.url) }\n                        val offset')
])
p=root/(base+'activity/main/MainActivity.kt'); s=p.read_text()
a='val item = favorites.get(a.getString("id").toLong()) ?: error("bookmark_not_found")'
assert s.count(a)==3
s=s.replace(a,a+'\n                        require(!com.phlox.tvwebbrowser.BridgeLocalBookmarks.privateBookmark(item.url)) { "bookmark_not_found" }')
p.write_text(s)
