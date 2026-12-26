"""Test-only source anchors for thumbnail core. Real pinned upstream is checked separately."""
from pathlib import Path

ANCHORS={'tab': ['    /** [thumbnail] was updated and is not saved yet */\n    private var thumbnailChanged = false',
         '    fun updateThumbnail(thumbnail: Bitmap) {\n'
         '        this.thumbnail = thumbnail\n'
         '        thumbnailChanged = true\n'
         '    }\n'
         '\n'
         '    /**\n'
         '     * @return the thumbnail to save if it was updated since the last call\n'
         '     */\n'
         '    fun takeChangedThumbnail(): Bitmap? {\n'
         '        if (!thumbnailChanged) return null\n'
         '        thumbnailChanged = false\n'
         '        return thumbnail\n'
         '    }'],
 'store': ['        private const val THUMBNAIL_QUALITY = 80',
           '    private val thumbnailsDir = File(cacheDir, THUMBNAILS_DIR)',
           "    private fun thumbnailFile(name: String) = File(thumbnailsDir, if (name.contains('.')) name "
           'else "$name.png")',
           '    fun existingThumbnailFile(name: String): File? = thumbnailFile(name).takeIf { it.isFile }',
           '    fun writeThumbnail(thumbnail: Bitmap, oldName: String?): String? {\n'
           '        if (!thumbnailsDir.exists() && !thumbnailsDir.mkdirs()) return oldName\n'
           '        val name = UUID.randomUUID().toString() + ".webp"\n'
           '        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {\n'
           '            Bitmap.CompressFormat.WEBP_LOSSY\n'
           '        } else {\n'
           '            @Suppress("DEPRECATION")\n'
           '            Bitmap.CompressFormat.WEBP\n'
           '        }\n'
           '        try {\n'
           '            thumbnailFile(name).outputStream().use { thumbnail.compress(format, '
           'THUMBNAIL_QUALITY, it) }\n'
           '        } catch (e: Exception) {\n'
           '            Log.e(TAG, "writeThumbnail", e)\n'
           '            thumbnailFile(name).delete()\n'
           '            return oldName\n'
           '        }\n'
           '        oldName?.let { thumbnailFile(it).delete() }\n'
           '        return name\n'
           '    }',
           '    fun loadThumbnail(name: String): Bitmap? {\n'
           '        val file = thumbnailFile(name)\n'
           '        if (!file.exists()) return null\n'
           '        return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { '
           'inMutable = true })\n'
           '    }'],
 'ctrl': ['    private val tabFiles = TVBro.container.tabFiles',
          '                    thumbnailHash = null\n                    wvStateFileName = null',
          '    fun saveTab(tab: BrowserTab, withFiles: Boolean = true): Job {',
          '        val snapshot = if (generated) tab.toEntity().copy(\n'
          '            url = com.phlox.tvwebbrowser.BridgeGeneratedPreview.sessionUrl(tab.url, '
          'HomePageUrl.resolve(Config.HOME_URL_ALIAS, config), Config.HOME_URL_ALIAS),\n'
          '            title = if (tab.url == HomePageUrl.resolve(Config.HOME_URL_ALIAS, config))\n'
          '                com.phlox.tvwebbrowser.BridgeGeneratedPreview.title(tab.url) ?: "" else "",\n'
          '            thumbnailHash = null, wvStateFileName = null) else tab.toEntity()\n'
          '        val files = if (withFiles && !generated) {\n'
          '            TabFilesSnapshot(\n'
          '                state = tab.savedState,\n'
          '                //an engine that was never created has no new state\n'
          '                enginePrefix = if (tab.isWebEngineCreated) tab.webEngine.stateFilePrefix else '
          'null,\n'
          '                thumbnail = tab.takeChangedThumbnail()\n'
          '            )\n'
          '        } else {\n'
          '            null\n'
          '        }\n'
          '        return writes.enqueue { writeTab(tab, snapshot, files, generated) }\n'
          '    }\n'
          '\n'
          '    private class TabFilesSnapshot(val state: Any?, val enginePrefix: String?, val thumbnail: '
          'Bitmap?)',
          '    private suspend fun writeTab(tab: BrowserTab, snapshot: TabEntity, files: TabFilesSnapshot?, '
          'generatedSnapshot: Boolean) {\n'
          '        if (files != null) {\n'
          '            val oldStateFile = tab.wvStateFileName\n'
          '            val oldThumbnail = tab.thumbnailHash\n'
          '            val (stateFile, thumbnailName) = withContext(Dispatchers.IO) {\n'
          '                val stateFile = files.enginePrefix?.let { tabFiles.writeEngineState(files.state, '
          'it, oldStateFile) }\n'
          '                    ?: oldStateFile\n'
          '                val thumbnailName = files.thumbnail?.let { tabFiles.writeThumbnail(it, '
          'oldThumbnail) } ?: oldThumbnail\n'
          '                stateFile to thumbnailName\n'
          '            }\n'
          '            tab.wvStateFileName = stateFile\n'
          '            tab.thumbnailHash = thumbnailName\n'
          '        }\n'
          '\n'
          '        val entity = if (generatedSnapshot) snapshot.copy(id = tab.id)\n'
          '            else snapshot.copy(id = tab.id, wvStateFileName = tab.wvStateFileName, thumbnailHash '
          '= tab.thumbnailHash)\n'
          '        tab.id = data.tabs.save(entity)\n'
          '    }',
          '        tab.thumbnail?.let { return it }\n'
          '        val name = tab.thumbnailHash ?: return null\n'
          '        val thumbnail = withContext(Dispatchers.IO) { tabFiles.loadThumbnail(name) }\n'
          '        if (tab.thumbnail == null) {\n'
          '            tab.thumbnail = thumbnail\n'
          '        }\n'
          '        return tab.thumbnail',
          'WebEngineCallbacks(TabEvents(tab, policies), policies, tabUiHost)',
          'private inner class TabEvents(val tab: BrowserTab, val policies: TabPolicies) : TabEngineEvents',
          '            //keep only the thumbnail of this tab in memory\n'
          '            tabsStates.onEach { if (it != tab) it.thumbnail = null }\n'
          '            modelScope.launch {\n'
          '                val newThumbnail = tab.webEngine.renderThumbnail(tab.thumbnail)\n'
          '                if (newThumbnail != null) {\n'
          '                    tab.updateThumbnail(newThumbnail)\n'
          '                    sendUiEvent(BrowserUiEvent.ThumbnailUpdated(tab))\n'
          '                }\n'
          '            }'],
 'test': ['    private fun thumbnail() = Bitmap.createBitmap(32, 18, Bitmap.Config.RGB_565)']}
UPSTREAM_SAVE='    fun saveTab(tab: BrowserTab, withFiles: Boolean = true): Job {\n        //the tab as it is now: it may change (or drop its state and thumbnail) before the write runs\n        val snapshot = tab.toEntity()\n        val files = if (withFiles) {\n            TabFilesSnapshot(\n                state = tab.savedState,\n                //an engine that was never created has no new state\n                enginePrefix = if (tab.isWebEngineCreated) tab.webEngine.stateFilePrefix else null,\n                thumbnail = tab.takeChangedThumbnail()\n            )\n        } else {\n            null\n        }\n        return writes.enqueue { writeTab(tab, snapshot, files) }\n    }\n\n    private class TabFilesSnapshot(val state: Any?, val enginePrefix: String?, val thumbnail: Bitmap?)\n\n    /**\n     * Writes the [snapshot] of the tab with its id and file names, which are known only here:\n     * the earlier writes of the tab give them. The write queue runs on the main thread, so the tab\n     * is read and changed here, between the background writes of the files and of the database.\n     */\n    private suspend fun writeTab(tab: BrowserTab, snapshot: TabEntity, files: TabFilesSnapshot?) {\n        if (files != null) {\n            val oldStateFile = tab.wvStateFileName\n            val oldThumbnail = tab.thumbnailHash\n            val (stateFile, thumbnailName) = withContext(Dispatchers.IO) {\n                val stateFile = files.enginePrefix?.let { tabFiles.writeEngineState(files.state, it, oldStateFile) }\n                    ?: oldStateFile\n                val thumbnailName = files.thumbnail?.let { tabFiles.writeThumbnail(it, oldThumbnail) } ?: oldThumbnail\n                stateFile to thumbnailName\n            }\n            tab.wvStateFileName = stateFile\n            tab.thumbnailHash = thumbnailName\n        }\n\n        val entity = snapshot.copy(id = tab.id, wvStateFileName = tab.wvStateFileName, thumbnailHash = tab.thumbnailHash)\n        tab.id = data.tabs.save(entity)\n    }\n\n'

# Additional exact upstream anchors for durable storage and memory pressure.
ANCHORS['store'].append('        thumbnailName?.let { thumbnailFile(it).delete() }')
ANCHORS['ctrl'].append('    fun trimMemory() {\n        val openers = openerTabs()')
ANCHORS['test'].append('    private fun thumbnailFiles() = thumbnailsDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()')

def augment(root):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    tests=root/'app/src/test/java/com/phlox/tvwebbrowser'
    files={'tab':common/'model/BrowserTab.kt','store':app/'browser/TabFilesStore.kt',
           'test':tests/'browser/TabStateFilesTest.kt','ctrl':app/'browser/BrowserController.kt'}
    for role,path in files.items():
        text=path.read_text()
        if role=='ctrl':
            # The preceding fixtures contain separate token anchors for the save cycle.
            # Recreate its contiguous original body once, so earlier overlays still
            # transform those tokens and this final overlay sees the real old block.
            for fragment in [
                '    fun saveTab(tab: BrowserTab, withFiles: Boolean = true): Job {',
                '        val snapshot = tab.toEntity()\n        val files = if (withFiles) {',
                'return writes.enqueue { writeTab(tab, snapshot, files) }',
                'private suspend fun writeTab(tab: BrowserTab, snapshot: TabEntity, files: TabFilesSnapshot?)',
                '        val entity = snapshot.copy(id = tab.id, wvStateFileName = tab.wvStateFileName, thumbnailHash = tab.thumbnailHash)'
            ]: text=text.replace(fragment,'',1) if fragment in text else text
            text+='\n'+UPSTREAM_SAVE
        for anchor in ANCHORS[role]:
            if role=='ctrl':
                if anchor.startswith('                    thumbnailHash = null') or anchor.startswith('    fun saveTab(') or anchor.startswith('        val snapshot = if (generated)') or anchor.startswith('    private suspend fun writeTab('):
                    continue
                if anchor.startswith('            //keep only the thumbnail'):
                    head='            //keep only the thumbnail of this tab in memory'
                    if head not in text: raise RuntimeError('missing lifecycle fixture anchor')
                    text=text.replace(head,anchor,1)
                    continue
            if anchor not in text:text+='\n'+anchor+'\n'
        path.write_text(text)

def verify(root):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    ctrl=(app/'browser/BrowserController.kt').read_text()
    store=(app/'browser/TabFilesStore.kt').read_text()
    tab=(common/'model/BrowserTab.kt').read_text()
    assert 'fun saveThumbnail(tab: BrowserTab): Job' in ctrl
    assert 'host.thumbnailCaptureOnScreen() ?: return@launch' in ctrl
    assert 'keepOld = true' in ctrl
    assert 'thumbnailWriteInFlightRevision == null' in tab
    assert 'matchesCurrentDocumentThumbnail(bitmap: Bitmap)' in tab
    assert 'repeat(2)' in ctrl and 'tab.thumbnailHash != name' in ctrl
    assert 'limit: Int = thumbnailProfile().cacheCount' in ctrl
    assert 'profile.pendingCount' in ctrl and 'fun canCaptureThumbnail(tab: BrowserTab,' in ctrl
    assert 'Bitmap.CompressFormat.WEBP_LOSSLESS' in store
    assert 'Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888' in store
    assert 'input.copyTo(it)' in store
    assert 'trimThumbnailCache(keep = tab)' in ctrl
    assert 'legacyThumbnailsDir = File(cacheDir, THUMBNAILS_DIR)' in store
    assert 'bridge-private-tabthumbs' in store
    assert 'if (isPrivateThumbnail(name) || !validThumbnailName(name)) null' in store
