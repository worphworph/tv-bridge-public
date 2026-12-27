import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]/'android'
class BrowserAiControlTests(unittest.TestCase):
    def test_default_disabled_and_local_gate(self):
        setup=(ROOT/'BridgeSetupActivity.kt').read_text()
        poll=(ROOT/'BridgeSession.kt').read_text()
        actions=(ROOT/'BridgeActions.inc.kt').read_text()
        self.assertIn('val browserAiControl: Boolean = false',setup)
        self.assertIn('j.optBoolean("browser_ai_control", false)',setup)
        self.assertIn('old?.browserAiControl ?: false',setup)
        self.assertIn('panel.addView(enabled); panel.addView(aiControl); panel.addView(background)',setup)
        self.assertIn('.put("native_filters", cfg.browserAiControl)',poll)
        self.assertIn('BridgeConfig.read(this@MainActivity)?.browserAiControl != true',actions)
        self.assertLess(actions.index('browser_ai_control_disabled'),actions.index('val service = TVBro.container.adBlock',actions.index('private fun executeNativeFilterBridge')))
if __name__=='__main__': unittest.main()
