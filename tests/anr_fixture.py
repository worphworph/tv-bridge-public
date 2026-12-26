"""Test-only anchors for the bounded display/ANR source overlay.

Append only missing upstream anchors after the other fixture builders. The exact
upstream overlay test remains the independent check for real source compatibility.
"""
from pathlib import Path

ANCHORS = {'BookmarksNavigator.kt': ['if (url.isBlank() || url == Config.HOME_PAGE_URL || url == Config.HOME_URL_ALIAS) return '
                           'null',
                           'val info = host.currentPage() ?: return null\n'
                           '        val bookmark = favorites.findByUrl(info.url)',
                           'info.title.ifEmpty { info.url }, hostOf(info.url)',
                           'fun hostOf(url: String): String = android.net.Uri.parse(url).host?.ifEmpty { null } ?: url',
                           'context.getString(R.string.move_item_to, page.item.title ?: page.item.url ?: "")',
                           'context.getString(R.string.delete_folder_with_bookmarks, item.title ?: "")',
                           'val trimmedName = name.trim()',
                           'val trimmedUrl = url.trim()'],
 'view/PhoneBookmarksView.kt': ['vb.rvItems.layoutManager = LinearLayoutManager(context)',
                                'vb.tvTitle.text = screen.title',
                                'vb.etName.setText(screen.name)',
                                'vb.etUrl.setText(screen.url)',
                                'vb.tvFolder.text = screen.folderTitle',
                                'vb.tvStatus.text = status',
                                'vb.tvThisPageTitle.text = thisPage.title',
                                'vb.tvThisPageCaption.text = thisPage.caption',
                                'if (items.isNotEmpty()) sheet.show(title, caption, items)'],
 'view/BookmarksPanelView.kt': ['vb.rvItems.layoutManager = LinearLayoutManager(context)',
                                'vb.tvTitle.text = screen.title',
                                'vb.etName.setText(screen.name)',
                                'vb.etUrl.setText(screen.url)',
                                'vb.tvFolder.text = screen.folderTitle',
                                'vb.tvStatus.text = status',
                                'vb.tvThisPageTitle.text = it.title',
                                'vb.tvThisPageCaption.text = it.caption'],
 'view/BookmarkRows.kt': ['views.title.text = title',
                          'views.caption.text = caption',
                          'context.getString(R.string.options_of, title)',
                          'val title = row.item.title?.ifEmpty { null } ?: url',
                          'context.getString(R.string.folder_and_host, it, host)'],
 'view/ActionBar.kt': ['fun isEditingAddress(): Boolean = editing', 'incognitoMode = AppContext.provideConfig().incognitoMode',
                       'private var textBeforeEditing = ""',
                       'val url = inlineCompletion?.urlFor(text)\n'
                       '        stopEditing(submitted = true)\n'
                       '        if (url != null) callback?.openUrl(url) else callback?.search(text)',
                       'val newText = if (text == Config.HOME_PAGE_URL || text == HomePageUrl.BLANK_PAGE_URL) "" else '
                       'text',
                       'textBeforeEditing = vb.etUrl.text.toString()',
                       'vb.etUrl.setText(textBeforeEditing)\n        }\n        vb.llAddress'],
 'view/PhoneBar.kt': ['if (!isInEditMode) {',
                      'private var url = ""',
                      'val url = inlineCompletion?.urlFor(text)\n'
                      '                    stopEditing()\n'
                      '                    if (url != null) callback?.openUrl(url) else if (text.isNotBlank()) '
                      'callback?.search(text)',
                      'vb.tvHost.text = state.host.removePrefix("www.").ifEmpty { state.url }',
                      'val text = if (empty || homePage) "" else url\n        vb.etUrl.setText(text)'],
 'view/tabs/TabsAdapter.kt': ['vb.tvTitle.text = tabState.title'],
 'view/PhoneTabSwitcher.kt': ['vb.tvTitle.text = tab.title.ifEmpty { tab.url }'],
 'view/HistoryRows.kt': ['val address = HistoryNavigator.addressOf(item, screen.words)',
                         'fun titleOf(item: HistoryItem): String = item.title.ifBlank { '
                         'HistoryNavigator.withoutScheme(item.url) }'],
 'view/PhoneHistoryView.kt': ['sheet.show(HistoryRowBinder.titleOf(item), HistoryNavigator.withoutScheme(item.url), '
                              'items)'],
 'view/AddressSuggestionsView.kt': ['markWords(row.text, row.words, markColor)',
                                    'markWords(row.title, row.words, markColor)',
                                    'markWords(row.address, row.words, markColor)'],
 'AddressSuggestions.kt': ['if (typed == initialText) null else inlineCandidate(entries, typed)'],
 'TvShell.kt': ['val name = tab.title.ifEmpty { tab.url }'],
 'view/VideoOsdView.kt': ['vb.tvTitle.text = title', 'vb.tvCaption.text = caption'],
 'view/VideosPanelView.kt': ['val title = ExternalVideoPlayer.title(video)',
                             'vb.tvCaption.text = PageVideoRowText.caption(video)']}

def augment(root):
    root=Path(root)
    main=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    for name,anchors in ANCHORS.items():
        file=main/name
        file.parent.mkdir(parents=True,exist_ok=True)
        text=file.read_text() if file.exists() else 'package fixture'
        if name.startswith('view/') and '\nimport ' not in text:
            text+='\nimport com.phlox.tvwebbrowser.R\n'
        for anchor in anchors:
            if anchor not in text:
                text+='\n'+anchor+'\n'
        file.write_text(text)
    test=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BookmarksNavigatorTest.kt'
    test.parent.mkdir(parents=True,exist_ok=True)
    text=test.read_text() if test.exists() else 'class BookmarksNavigatorTest {\n}'
    if '    private val context' not in text:
        text+='\n    private val context = null\n'
    test.write_text(text)

def verify(root):
    main=Path(root)/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    assert 'BridgeDisplayText.isPrivateAddress(url)' in (main/'BookmarksNavigator.kt').read_text()
    assert 'BridgeDisplayText.address(it.caption)' in (main/'view/BookmarksPanelView.kt').read_text()
    assert 'BridgeDisplayText.editableAddress(rawAddressBeforeEditing)' in (main/'view/ActionBar.kt').read_text()
    assert 'callback?.openUrl(original)' in (main/'view/ActionBar.kt').read_text()
    assert 'BridgeDisplayText.title(tabState.title, tabState.url)' in (main/'view/tabs/TabsAdapter.kt').read_text()
    assert 'BridgeDisplayText.kt' in '\n'.join(str(p) for p in main.glob('BridgeDisplayText.kt'))

def stock_expected(rel, original):
    """Keep the strict stock-player byte check, except two exact text bounds."""
    if rel != 'view/VideoOsdView.kt':
        return original
    text=original
    if '\nimport ' not in text:
        text+='\nimport com.phlox.tvwebbrowser.R\n'
    for anchor in ANCHORS[rel]:
        if anchor not in text:
            text+='\n'+anchor+'\n'
    a=text.index('\nimport ')
    text=text[:a]+'\nimport com.phlox.tvwebbrowser.activity.main.BridgeDisplayText'+text[a:]
    return text.replace('vb.tvTitle.text = title', 'vb.tvTitle.text = title?.let(BridgeDisplayText::label)', 1).replace(
        'vb.tvCaption.text = caption', 'vb.tvCaption.text = caption?.let(BridgeDisplayText::address)', 1)
