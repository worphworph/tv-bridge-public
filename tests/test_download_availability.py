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
    def test_atomic_event_cache_keeps_history_internal(self):
        source=(ROOT/'BridgeExternalDownloads.kt').read_text()
        self.assertIn('DownloadFiles.exists(activity,item.filepath)',source)
        self.assertIn('DownloadFolderPresentation(result.rows,result.availableHistory)',source)
        self.assertIn('(it.id to it.filepath) in snapshot.availableHistory',source)
        self.assertIn('it.isActive ||',source)
        self.assertIn('to (it.status == Download.Status.DONE)',source)
        self.assertIn('if (!pickerPending) snapshot.invalidate()',source)
        section=source.split('fun shown(value: Boolean)',1)[1].split('fun rendered',1)[0]
        self.assertNotIn('snapshot.invalidate()',section)
        self.assertNotIn('downloads.delete',source)
        tv=overlay.shell('        override val downloads get() = BridgeExternalDownloads.mergedRows(downloadsModel.downloads, bridgeExternal.rows)')
        self.assertIn('BridgeExternalDownloads.mergedVerifiedRows',tv)
        self.assertIn('bridgeExternal.presentation',tv)
if __name__=='__main__':unittest.main()
