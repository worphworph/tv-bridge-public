import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]/"android"

class DownloadsRootTests(unittest.TestCase):
    def test_receive_recovery_import_exact_paths(self):
        source=(ROOT/"BridgeFiles.kt").read_text()
        self.assertIn("put(MediaStore.MediaColumns.RELATIVE_PATH, BridgeDownloadLocation.rootRelative)",source)
        self.assertIn('put("folder", "Downloads")',source)
        self.assertIn("!BridgeDownloadLocation.permittedRelative(cursor.getString(1))",source)
        self.assertIn("arrayOf(BridgeDownloadLocation.rootRelative,BridgeDownloadLocation.legacyRelative,context.packageName)",source)
        self.assertIn('val row = requireNotNull(TVBro.container.mainData.downloads.get(id))',source)
        self.assertIn("MediaStore.MediaColumns.IS_PENDING+\" = 0 AND \"+MediaStore.MediaColumns.OWNER_PACKAGE_NAME",source.replace("\n                ",""))
    def test_progress_targets_luncher_without_poll_or_remote_data(self):
        source=(ROOT/"BridgeFiles.kt").read_text()
        progress=source.split("fun launcherProgress",1)[1].split("launcherProgress(\"progress\")",1)[0]
        self.assertIn('.setPackage("com.luncher.launcher.shield")',progress)
        self.assertIn('putExtra("written", launcherWritten)',progress)
        self.assertIn('putExtra("total", size)',progress)
        self.assertIn('if (now - launcherLast >= 1000L)',source)
        self.assertIn('launcherProgress("finished"',source)
        self.assertIn('if (!launcherFinished) launcherProgress("failed")',source)
        self.assertNotIn('putExtra("token"',progress)

if __name__=="__main__": unittest.main()
