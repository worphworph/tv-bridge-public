import pathlib,unittest
class GeneratedBackgroundSourceTest(unittest.TestCase):
    def test_exact_native_owner_and_no_hidden_execution(self):
        s=(pathlib.Path(__file__).parent/'generated_background.py').read_text()
        self.assertIn('isActivatedAnchor(vb.vActionBar.moreButton)',s)
        self.assertIn('(vb.vPopupMenu.isVisible && !ordinaryMoreMenu)',s)
        self.assertIn('vb.vTabs.isMovingTab',s)
        self.assertIn('BridgeRuntime.readerAllowed(activity)',s)
        self.assertIn('controller.currentTab.value !== tab || tab?.url != originalUrl',s)
        start=s.index('if (background) {')
        end=s.index('// Foreground only',start)
        bg=s[start:end]
        self.assertIn('controller.addBackgroundTab',bg)
        self.assertIn('!opened.isWebEngineCreated',bg)
        self.assertNotIn('openInNewTab',bg)
        self.assertNotIn('showPage()',bg)
        self.assertNotIn('bridgeTts.stop()',bg)
        self.assertNotIn('offerBridgeBackgroundPreview',bg)
        self.assertIn('controller.awaitBridgeTabPersistence()',s)
        self.assertIn('opened.id > 0L',s)
        self.assertIn('preview_id_pending',s)
        self.assertIn('put("delivery", "dispatched")',s)
        self.assertIn('generated.put("target","preview").put("state","preview_created")',s)
if __name__=='__main__':unittest.main()
