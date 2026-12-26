import pathlib,unittest
class GeneratedChromeTests(unittest.TestCase):
    def test_narrow_gates(self):
        s=(pathlib.Path(__file__).parent/'generated_chrome.py').read_text()
        self.assertIn('harmlessChrome: Boolean = false',s)
        self.assertIn('if (harmlessChrome) shell.bridgeCaptureReady() else shell.bridgeReaderReady()',s)
        self.assertIn('action == "generated.replace" && standalone',s)
        self.assertIn('shell.bridgePreparePageInput()',s)
        self.assertIn('controller.currentTab.value !== tab || tab?.url != originalUrl',s)
        self.assertIn('!BridgeRuntime.readerAllowed(this@MainActivity)',s)
        self.assertIn('else bridgeProtocol15ReaderDenial(tab)',s)
if __name__=='__main__':unittest.main()
