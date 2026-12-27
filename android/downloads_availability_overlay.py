"""Exact local download availability; preserve history records, hide missing files in quick Downloads."""
from pathlib import Path

def once(s,a,b):
    assert s.count(a)==1,(a[:120],s.count(a))
    return s.replace(a,b,1)

def model(s):
    return once(s,'''    val kids: Boolean = false,
) {''','''    val kids: Boolean = false,
    // UI-only observation of file availability, never persisted as a download status.
    val bridgeFileMissing: Boolean = false,
) {''')

def files(s):
    s=once(s,'            Kind.FILE -> return File(filepath).exists()',
        '            Kind.FILE -> return File(filepath).isFile && File(filepath).canRead()')
    return once(s,'            Kind.MEDIA_STORE -> MediaStore.Downloads._ID','''            Kind.MEDIA_STORE -> return try {
                // Raw deletion (e.g. Termux) can leave a stale MediaStore row.
                // Open only the exact known URI; no content bytes read.
                context.contentResolver.openFileDescriptor(Uri.parse(filepath), "r")?.use { true } ?: false
            } catch (_: Exception) { false }''')

def shell(s):
    return once(s,'''        override val downloads get() = BridgeExternalDownloads.mergedRows(downloadsModel.downloads, bridgeExternal.rows)''',
        '''        override val downloads get() = BridgeExternalDownloads.mergedRows(
            downloadsModel.downloads, bridgeExternal.rows, bridgeExternal.missingHistory)''')

def row_text(s):
    return once(s,'''                    else -> size(item.size)''','''                    else -> if (item.bridgeFileMissing) context.getString(R.string.file_not_found) else size(item.size)''')

def navigator(s):
    s=once(s,'            Look.PANEL -> ordered.take(PANEL_SIZE)',
        '            Look.PANEL -> ordered.filterNot { it.bridgeFileMissing }.take(PANEL_SIZE)')
    s=once(s,'    fun primaryAction(item: DownloadItem): Action? = when (item.status) {',
        '    fun primaryAction(item: DownloadItem): Action? = if (item.bridgeFileMissing) null else when (item.status) {')
    s=once(s,'''    fun actionsOf(item: DownloadItem): List<Action> {
        if (BridgeExternalDownloads.external(item))''','''    fun actionsOf(item: DownloadItem): List<Action> {
        if (item.bridgeFileMissing) return buildList {
            if (isRepeatable(item)) { add(Action.DOWNLOAD_AGAIN); add(Action.COPY_LINK) }
            add(Action.REMOVE_FROM_LIST)
        }
        if (BridgeExternalDownloads.external(item))''')
    s=once(s,'        if (BridgeExternalDownloads.external(item) && action !in actionsOf(item)) return',
        '        if ((item.bridgeFileMissing || BridgeExternalDownloads.external(item)) && action !in actionsOf(item)) return')
    s=once(s,'        val filesSize = finished.filter { it.status == Download.Status.DONE }.sumOf { it.size }',
        '        val filesSize = finished.filter { it.status == Download.Status.DONE && !it.bridgeFileMissing }.sumOf { it.size }')
    return once(s,'                    finished.filter { it.status == Download.Status.DONE }.forEach { device.deleteFile(it) }',
        '                    finished.filter { it.status == Download.Status.DONE && !it.bridgeFileMissing }.forEach { device.deleteFile(it) }')

def navigator_test(s):
    return once(s,'''    @Test
    fun externalFilesAreNeverDeletedByRowOrClearAll() {''','''    @Test
    fun missingCompletedRecordIsNotAFileButStaysInHistory() {
        val gone = item(2).copy(bridgeFileMissing=true)
        val present = item(1)
        downloads.value = listOf(gone,present)
        val panel = navigator(Look.PANEL)
        panel.start()
        assertEquals(listOf(1L),shownIds())
        panel.stop()
        val history = navigator(Look.SCREEN)
        history.start()
        assertEquals(listOf(2L,1L),shownIds())
        assertNull(history.primaryAction(gone))
        assertFalse(Action.OPEN in history.actionsOf(gone))
        assertFalse(Action.DELETE_FILE in history.actionsOf(gone))
        assertTrue(Action.REMOVE_FROM_LIST in history.actionsOf(gone))
        history.perform(gone,Action.DELETE_FILE)
        assertTrue(deletedFiles.isEmpty())
        assertEquals(listOf(2L,1L),shownIds())
        history.stop()
    }

    @Test
    fun externalFilesAreNeverDeletedByRowOrClearAll() {''')

def apply(root):
    root=Path(root)
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    for path,fn in ((app/'browser/DownloadsModel.kt',model),
                    (app/'utils/DownloadFiles.kt',files),
                    (app/'activity/main/TvShell.kt',shell),
                    (app/'activity/main/DownloadRowText.kt',row_text),
                    (app/'activity/main/DownloadsNavigator.kt',navigator)):
        path.write_text(fn(path.read_text()))
    test=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/DownloadsNavigatorTest.kt'
    test.write_text(navigator_test(test.read_text()))
