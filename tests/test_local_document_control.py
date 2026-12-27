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
    def test_generated_adaptive_color_is_local_and_ephemeral(self):
        patch=(ROOT/'apply_patch.py').read_text()
        control=(ROOT/'browser_ai_control_overlay.py').read_text()
        chrome=(ROOT/'BridgeAdaptiveChrome.kt').read_text()
        core=(ROOT/'thumbnail_core_overlay.py').read_text()
        self.assertIn('val themeSample = request.optString("action") == "theme_color"',patch)
        self.assertIn('(!themeSample && com.phlox.tvwebbrowser.activity.main.BridgeConfig.read(view.context)?.browserAiControl != true)',patch)
        self.assertIn('!view.isCurrentGeneratedDocument(logical)',patch)
        self.assertIn('(!tab.incognito || com.phlox.tvwebbrowser.activity.main.BridgeConfig.read(activityContext)?.browserAiControl == true)',control)
        self.assertIn('var document = readDocument(tab,url)',chrome)
        self.assertNotIn('var document = if (generated)',chrome)
        sample=core.split('fun bridgeRecordAdaptiveSample',1)[1].split('fun saveThumbnail',1)[0]
        self.assertLess(sample.index('tab.recordAdaptiveSample(epoch, rgb)'),sample.index('if (generated && key == null) return'))
        self.assertLess(sample.index('if (generated && key == null) return'),sample.index('tabFiles.writeThumbnailRgb'))
if __name__=='__main__': unittest.main()
