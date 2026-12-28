import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
class MetadataOverlayTest(unittest.TestCase):
    def test_metadata_probe_is_separate_and_bounded(self):
        js=(ROOT/'android/BridgeVideoMetadata.js').read_text()
        self.assertIn("redirect:'error'",js)
        self.assertIn("mode:'cors'",js)
        self.assertIn("res.status!==206",js)
        self.assertIn("task.requests >= 2",js)
        self.assertIn("content.fetch",js)
        self.assertNotIn(".play(",js)
        self.assertNotIn("currentTime =",js)
    def test_diagnostics_never_contains_guard_or_retry(self):
        s=(ROOT/'android/v79_diagnostics_overlay.py').read_text()
        self.assertNotIn("VideoHandoffGuard",s)
        self.assertNotIn("VideoPresentationWatch",s)
        self.assertNotIn("retryRelatedMaster",s)
        self.assertNotIn("relatedVideoMaster",s)
        self.assertIn("PlaybackTrace",s)
