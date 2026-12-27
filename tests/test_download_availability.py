import pathlib,sys,unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]/'android'
sys.path.insert(0,str(ROOT))
import downloads_availability_overlay as overlay

class DownloadAvailabilityTests(unittest.TestCase):
    def test_exact_mediastore_descriptor_not_stale_row(self):
        src='            Kind.FILE -> return File(filepath).exists()\n            Kind.MEDIA_STORE -> MediaStore.Downloads._ID'
        out=overlay.files(src)
        self.assertIn('File(filepath).isFile && File(filepath).canRead()',out)
        self.assertIn('openFileDescriptor(Uri.parse(filepath), "r")?.use { true }',out)
        self.assertNotIn('MediaStore.Downloads._ID',out)
    def test_missing_is_ui_only_and_history_is_retained(self):
        src=(ROOT/'BridgeExternalDownloads.kt').read_text()
        self.assertIn('DownloadFiles.exists(activity,item.filepath)',src)
        self.assertIn('row.copy(bridgeFileMissing=true)',src)
        self.assertIn('(row.id to row.filepath) in missing',src)
        self.assertIn('if (!pickerPending) snapshot.invalidate()',src)
        self.assertIn('if (snapshot != null && absent != null)',src)
        self.assertIn('folder.close()',src)
        self.assertIn('records + external.filterNot',src)
        self.assertNotIn('downloads.delete',src)
        self.assertIn('bridgeFileMissing: Boolean = false',overlay.model('    val kids: Boolean = false,\n) {'))
    def test_panel_hides_missing_history_actions_are_safe(self):
        nav='\n'.join([
            '            Look.PANEL -> ordered.take(PANEL_SIZE)',
            '    fun primaryAction(item: DownloadItem): Action? = when (item.status) {',
            '    fun actionsOf(item: DownloadItem): List<Action> {\n        if (BridgeExternalDownloads.external(item))',
            '        if (BridgeExternalDownloads.external(item) && action !in actionsOf(item)) return',
            '        val filesSize = finished.filter { it.status == Download.Status.DONE }.sumOf { it.size }',
            '                    finished.filter { it.status == Download.Status.DONE }.forEach { device.deleteFile(it) }'])
        out=overlay.navigator(nav)
        self.assertIn('ordered.filterNot { it.bridgeFileMissing }.take(PANEL_SIZE)',out)
        self.assertIn('if (item.bridgeFileMissing) null else when',out)
        self.assertIn('add(Action.REMOVE_FROM_LIST)',out)
        self.assertIn('item.bridgeFileMissing || BridgeExternalDownloads.external(item)',out)
        self.assertIn('!it.bridgeFileMissing }.forEach',out)
        self.assertIn('R.string.file_not_found',overlay.row_text('                    else -> size(item.size)'))

if __name__=='__main__':unittest.main()
