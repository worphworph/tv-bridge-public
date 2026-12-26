import unittest, pathlib
class BrowserProgressSourceTest(unittest.TestCase):
    def test_privacy_and_reuse(self):
        s=(pathlib.Path(__file__).parent/'browser_download_progress.py').read_text()
        self.assertIn('notify && !AppContext.provideConfig().incognitoMode && !AppContext.kidsProfile',s)
        self.assertIn('!it.kids && (it.id in known || it.referer != null)',s)
        self.assertIn('Download.Status.IN_PROGRESS',s)
        self.assertIn('downloadsModel.downloads',s)
        self.assertIn('BridgeTransferUi.progress.state',s)
        self.assertIn('bar.isIndeterminate = value.indeterminate',s)
        self.assertNotIn('postDelayed',s)
        self.assertNotIn('while (',s)
if __name__=='__main__':unittest.main()
