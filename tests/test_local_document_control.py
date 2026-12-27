import pathlib,unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]/'android'
class LocalDocumentControlTests(unittest.TestCase):
    def test_shared_local_document_transport(self):
        patch=(ROOT/'apply_patch.py').read_text()
        actions=(ROOT/'BridgeActions.inc.kt').read_text()
        self.assertIn('!view.isCurrentGeneratedDocument(logical)',patch)
        self.assertIn('BridgeConfig.read(view.context)?.browserAiControl != true',patch)
        self.assertIn('BridgeGeneratedPage.publicUrl(logical)',patch)
        self.assertIn('put("expected_url", physical)',patch)
        self.assertIn('bridgeDocumentPort?.request(translated)',patch)
        self.assertIn('localDocument && documentAction && !snippetForm',actions)
        self.assertIn('BridgeConfig.read(this@MainActivity)?.browserAiControl == true',actions)
        self.assertIn('com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl',actions)
if __name__=='__main__': unittest.main()
