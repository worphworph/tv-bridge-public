"""Apply after all upstream/TV Bridge overlays; exact anchors guard against drift."""
from pathlib import Path
import sys
from shutil import copyfile
root=Path(sys.argv[1])
base=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
tests=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main'
here=Path(__file__).parent

def update(name, edits, imp=False):
    p=base/name
    s=p.read_text()
    if imp:
        a=s.index('\nimport ')
        s=s[:a]+'\nimport com.phlox.tvwebbrowser.activity.main.BridgeDisplayText'+s[a:]
    for old,new in edits:
        if s.count(old)!=1:
            raise RuntimeError(f'{name}: anchor count {s.count(old)} for {old[:100]!r}')
        s=s.replace(old,new,1)
    p.write_text(s)

copyfile(here/'BridgeDisplayText.kt',base/'BridgeDisplayText.kt')
copyfile(here/'BridgeDisplayTextTest.kt',tests/'BridgeDisplayTextTest.kt')
update('BookmarksNavigator.kt',[
    ('if (url.isBlank() || url == Config.HOME_PAGE_URL || url == Config.HOME_URL_ALIAS) return null',
     'if (url.isBlank() || BridgeDisplayText.isPrivateAddress(url) || url == Config.HOME_PAGE_URL || url == Config.HOME_URL_ALIAS) return null'),
    ('val info = host.currentPage() ?: return null\n        val bookmark = favorites.findByUrl(info.url)',
     'val info = host.currentPage()?.takeUnless { BridgeDisplayText.isPrivateAddress(it.url) } ?: return null\n        val bookmark = favorites.findByUrl(info.url)'),
    ('info.title.ifEmpty { info.url }, hostOf(info.url)', 'BridgeDisplayText.title(info.title, info.url), hostOf(info.url)'),
    ('fun hostOf(url: String): String = android.net.Uri.parse(url).host?.ifEmpty { null } ?: url',
     'fun hostOf(url: String): String {\n            if (BridgeDisplayText.isPrivateAddress(url)) return BridgeDisplayText.PRIVATE_PAGE\n            val prefix = BridgeDisplayText.editableAddress(url)\n            return BridgeDisplayText.address(android.net.Uri.parse(prefix).host?.ifEmpty { null } ?: url)\n        }'),
    ('context.getString(R.string.move_item_to, page.item.title ?: page.item.url ?: "")',
     'context.getString(R.string.move_item_to, BridgeDisplayText.title(page.item.title.orEmpty(), page.item.url.orEmpty()))'),
    ('context.getString(R.string.delete_folder_with_bookmarks, item.title ?: "")',
     'context.getString(R.string.delete_folder_with_bookmarks, BridgeDisplayText.label(item.title.orEmpty()))'),
    ('val trimmedName = name.trim()', 'val originalName = item.title.orEmpty()\n        val trimmedName = if (name == BridgeDisplayText.label(originalName)) originalName else name.trim()'),
    ('val trimmedUrl = url.trim()', 'val originalUrl = item.url.orEmpty()\n            val trimmedUrl = if (url == BridgeDisplayText.editableAddress(originalUrl)) originalUrl else url.trim()'),
])
for file in ('view/BookmarksPanelView.kt','view/PhoneBookmarksView.kt'):
    edits=[
        ('vb.rvItems.layoutManager = LinearLayoutManager(context)', 'vb.etUrl.filters = vb.etUrl.filters + android.text.InputFilter.LengthFilter(BridgeDisplayText.ADDRESS_EDITOR_LIMIT)\n        vb.etName.filters = vb.etName.filters + android.text.InputFilter.LengthFilter(BridgeDisplayText.LABEL_LIMIT)\n        vb.rvItems.layoutManager = LinearLayoutManager(context)'),
        ('vb.tvTitle.text = screen.title','vb.tvTitle.text = BridgeDisplayText.label(screen.title)'),
        ('vb.etName.setText(screen.name)','vb.etName.setText(BridgeDisplayText.label(screen.name))'),
        ('vb.etUrl.setText(screen.url)','vb.etUrl.setText(BridgeDisplayText.editableAddress(screen.url))'),
        ('vb.tvFolder.text = screen.folderTitle','vb.tvFolder.text = BridgeDisplayText.label(screen.folderTitle)'),
        ('vb.tvStatus.text = status','vb.tvStatus.text = status?.let(BridgeDisplayText::label)'),
    ]
    if 'Phone' in file:
        edits.extend([
            ('vb.tvThisPageTitle.text = thisPage.title','vb.tvThisPageTitle.text = BridgeDisplayText.label(thisPage.title)'),
            ('vb.tvThisPageCaption.text = thisPage.caption','vb.tvThisPageCaption.text = BridgeDisplayText.address(thisPage.caption)'),
            ('if (items.isNotEmpty()) sheet.show(title, caption, items)','if (items.isNotEmpty()) sheet.show(BridgeDisplayText.label(title), BridgeDisplayText.address(caption), items)'),
        ])
    else:
        edits.extend([
            ('vb.tvThisPageTitle.text = it.title','vb.tvThisPageTitle.text = BridgeDisplayText.label(it.title)'),
            ('vb.tvThisPageCaption.text = it.caption','vb.tvThisPageCaption.text = BridgeDisplayText.address(it.caption)'),
        ])
    update(file,edits,True)
update('view/BookmarkRows.kt',[
    ('views.title.text = title','views.title.text = BridgeDisplayText.label(title)'),
    ('views.caption.text = caption','views.caption.text = caption?.let(BridgeDisplayText::address)'),
    ('context.getString(R.string.options_of, title)','context.getString(R.string.options_of, BridgeDisplayText.label(title))'),
    ('val title = row.item.title?.ifEmpty { null } ?: url','val title = BridgeDisplayText.title(row.item.title.orEmpty(), url)'),
    ('context.getString(R.string.folder_and_host, it, host)','context.getString(R.string.folder_and_host, BridgeDisplayText.label(it), host)'),
],True)
update('view/ActionBar.kt',[
    ('incognitoMode = AppContext.provideConfig().incognitoMode', 'vb.etUrl.filters = vb.etUrl.filters + android.text.InputFilter.LengthFilter(BridgeDisplayText.ADDRESS_EDITOR_LIMIT)\n        incognitoMode = AppContext.provideConfig().incognitoMode'),
    ('private var textBeforeEditing = ""','private var textBeforeEditing = ""\n    private var rawAddress = ""\n    private var rawAddressBeforeEditing = ""'),
    ('val url = inlineCompletion?.urlFor(text)\n        stopEditing(submitted = true)\n        if (url != null) callback?.openUrl(url) else callback?.search(text)',
     'val url = inlineCompletion?.urlFor(text)\n        val original = rawAddressBeforeEditing\n        val unchanged = text == textBeforeEditing\n        stopEditing(submitted = true)\n        if (url != null) callback?.openUrl(url)\n        else if (unchanged && BridgeDisplayText.isPrivateAddress(original)) Unit\n        else if (unchanged && original.length > BridgeDisplayText.ADDRESS_EDITOR_LIMIT) callback?.openUrl(original)\n        else callback?.search(text)'),
    ('val newText = if (text == Config.HOME_PAGE_URL || text == HomePageUrl.BLANK_PAGE_URL) "" else text',
     'rawAddress = if (text == Config.HOME_PAGE_URL || text == HomePageUrl.BLANK_PAGE_URL) "" else text\n        if (editing) return\n        val newText = bridgeAddressLabel(rawAddress)'),
    ('fun isEditingAddress(): Boolean = editing',
     'private fun bridgeAddressLabel(value: String): String {\n        val saved = if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(value)) com.phlox.tvwebbrowser.BridgeGeneratedPreview.homeUrl(context) else null\n        return BridgeDisplayText.addressBar(value, saved, context.getString(R.string.bridge_preview_starting_page))\n    }\n\n    fun isEditingAddress(): Boolean = editing'),
    ('textBeforeEditing = vb.etUrl.text.toString()', 'rawAddressBeforeEditing = rawAddress\n        textBeforeEditing = BridgeDisplayText.editableAddress(rawAddressBeforeEditing)\n        vb.etUrl.setText(textBeforeEditing)'),
    ('vb.etUrl.setText(textBeforeEditing)\n        }\n        vb.llAddress', 'vb.etUrl.setText(bridgeAddressLabel(rawAddressBeforeEditing))\n        }\n        vb.llAddress'),
],True)
update('view/PhoneBar.kt',[
    ('if (!isInEditMode) {', 'if (!isInEditMode) {\n            vb.etUrl.filters = vb.etUrl.filters + android.text.InputFilter.LengthFilter(BridgeDisplayText.ADDRESS_EDITOR_LIMIT)'),
    ('private var url = ""','private var url = ""\n    private var editingOriginal = ""\n    private var editingText = ""'),
    ('val url = inlineCompletion?.urlFor(text)\n                    stopEditing()\n                    if (url != null) callback?.openUrl(url) else if (text.isNotBlank()) callback?.search(text)',
     'val url = inlineCompletion?.urlFor(text)\n                    val original = editingOriginal\n                    val unchanged = text == editingText\n                    stopEditing()\n                    if (url != null) callback?.openUrl(url)\n                    else if (unchanged && BridgeDisplayText.isPrivateAddress(original)) Unit\n                    else if (unchanged && original.length > BridgeDisplayText.ADDRESS_EDITOR_LIMIT) callback?.openUrl(original)\n                    else if (text.isNotBlank()) callback?.search(text)'),
    ('vb.tvHost.text = state.host.removePrefix("www.").ifEmpty { state.url }','val generatedHome = if (com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(state.url)) com.phlox.tvwebbrowser.BridgeGeneratedPreview.homeUrl(context) else null\n        vb.tvHost.text = BridgeDisplayText.addressBar(state.host.removePrefix("www.").ifEmpty { state.url }, generatedHome, context.getString(R.string.bridge_preview_starting_page))'),
    ('val text = if (empty || homePage) "" else url\n        vb.etUrl.setText(text)','editingOriginal = if (empty || homePage) "" else url\n        val text = BridgeDisplayText.editableAddress(editingOriginal)\n        editingText = text\n        vb.etUrl.setText(text)'),
],True)
update('view/tabs/TabsAdapter.kt', [('vb.tvTitle.text = tabState.title','vb.tvTitle.text = BridgeDisplayText.title(tabState.title, tabState.url)')],True)
update('view/PhoneTabSwitcher.kt',[('vb.tvTitle.text = tab.title.ifEmpty { tab.url }','vb.tvTitle.text = BridgeDisplayText.title(tab.title, tab.url)')],True)
update('view/HistoryRows.kt',[
    ('val address = HistoryNavigator.addressOf(item, screen.words)','val address = if (BridgeDisplayText.isPrivateAddress(item.url)) BridgeDisplayText.PRIVATE_PAGE else\n            BridgeDisplayText.address(HistoryNavigator.addressOf(item, screen.words))'),
    ('fun titleOf(item: HistoryItem): String = item.title.ifBlank { HistoryNavigator.withoutScheme(item.url) }',
     'fun titleOf(item: HistoryItem): String = if (item.title.isBlank()) {\n            if (BridgeDisplayText.isPrivateAddress(item.url)) BridgeDisplayText.PRIVATE_PAGE else\n                BridgeDisplayText.address(HistoryNavigator.withoutScheme(item.url))\n        } else BridgeDisplayText.label(item.title)'),
],True)
update('view/PhoneHistoryView.kt',[
    ('sheet.show(HistoryRowBinder.titleOf(item), HistoryNavigator.withoutScheme(item.url), items)',
     'sheet.show(HistoryRowBinder.titleOf(item), if (BridgeDisplayText.isPrivateAddress(item.url)) BridgeDisplayText.PRIVATE_PAGE else BridgeDisplayText.address(HistoryNavigator.withoutScheme(item.url)), items)')
],True)
update('view/AddressSuggestionsView.kt',[
    ('markWords(row.text, row.words, markColor)','markWords(BridgeDisplayText.label(row.text), row.words, markColor)'),
    ('markWords(row.title, row.words, markColor)','markWords(BridgeDisplayText.label(row.title), row.words, markColor)'),
    ('markWords(row.address, row.words, markColor)','markWords(BridgeDisplayText.address(row.address), row.words, markColor)'),
],True)
update('AddressSuggestions.kt',[
    ('if (typed == initialText) null else inlineCandidate(entries, typed)',
     'if (typed == initialText) null else inlineCandidate(entries, typed)?.takeIf { it.text.length <= BridgeDisplayText.ADDRESS_EDITOR_LIMIT }'),
])
update('TvShell.kt',[
    ('val name = tab.title.ifEmpty { tab.url }','val name = BridgeDisplayText.title(tab.title, tab.url)'),
])
update('view/VideoOsdView.kt',[
    ('vb.tvTitle.text = title','vb.tvTitle.text = title?.let(BridgeDisplayText::label)'),
    ('vb.tvCaption.text = caption','vb.tvCaption.text = caption?.let(BridgeDisplayText::address)'),
],True)
update('view/VideosPanelView.kt',[
    ('val title = ExternalVideoPlayer.title(video)','val title = BridgeDisplayText.label(ExternalVideoPlayer.title(video))'),
    ('vb.tvCaption.text = PageVideoRowText.caption(video)','vb.tvCaption.text = BridgeDisplayText.address(PageVideoRowText.caption(video))'),
],True)
p=tests/'BookmarksNavigatorTest.kt'
s=p.read_text()
pos=s.index('    private val context')
s=s[:pos]+'''    @Test fun generatedDataPageNeverBecomesBookmarkOrCaption() {
        val data = com.phlox.tvwebbrowser.BridgeGeneratedPreview.PREFIX +
            java.util.Base64.getEncoder().encodeToString((com.phlox.tvwebbrowser.BridgeGeneratedPreview.MARKER +
                "x".repeat(740_000)).toByteArray())
        val tab = com.phlox.tvwebbrowser.model.BrowserTab(url = data, title = "")
        assertNull(BookmarksNavigator.PageInfo.of(tab))
        assertEquals("Local page", BookmarksNavigator.hostOf(data))
        page = BookmarksNavigator.PageInfo("", data)
        navigator.start()
        assertNull((screen as Screen.Folder).thisPage)
        val ordinary = "https://example.com/" + "x".repeat(10_000)
        val page = BookmarksNavigator.PageInfo.of(com.phlox.tvwebbrowser.model.BrowserTab(url = ordinary, title = "Name"))
        assertEquals(ordinary, page?.url)
        assertEquals("example.com", BookmarksNavigator.hostOf(ordinary))
    }

'''+s[pos:]
p.write_text(s)
