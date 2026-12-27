import pathlib,unittest,ast
ROOT=pathlib.Path(__file__).resolve().parents[1]/'android'
class VaultFormSourceTests(unittest.TestCase):
    def test_local_only_permission_and_exact_revision(self):
        vault=(ROOT/'BridgeVault.kt').read_text()
        activity=(ROOT/'BridgeVaultActivity.kt').read_text()
        actions=(ROOT/'BridgeActions.inc.kt').read_text()
        self.assertIn('allowAiFill:Boolean=false',vault)
        self.assertIn('require(!requireAuto||row.optBoolean("allow_ai_fill",false))',vault)
        self.assertIn('allowAiFill=autoFill.isChecked',activity)
        self.assertIn('entries.all{it.optBoolean("allow_ai_fill",false)}',actions)
        self.assertIn('vault.localApiKey(item.entryId,item.revision,plan.origin,plan.autoApproved)',actions)
        self.assertIn('val filled=applyLogin(true)',actions)
        self.assertIn('row.remove("username")',actions)
    def test_private_transport_uses_ordinary_existing_adapter_and_never_general_private_dom(self):
        web=(ROOT/'BridgeWebViewDocument.kt').read_text()
        gecko=(ROOT/'BridgeGecko.inc.kt').read_text()
        overlay=(ROOT/'browser_ai_control_overlay.py').read_text()
        patch=(ROOT/'apply_patch.py').read_text()
        self.assertIn('if(privateDocument!=privateKeyAction)return error("document_unavailable")',web)
        self.assertIn('tab.incognito != privateKeyAction',gecko)
        self.assertIn('JS_INJECTION_IN_FRAME_AND_WORLD',web)
        self.assertIn('BridgeWebViewDocument(webView,tab.incognito)',overlay)
        # Exact source-generation anchor exists before this overlay.
        self.assertIn('(!isolatedGenerated || com.phlox.tvwebbrowser.activity.main.BridgeConfig.read(activityContext)?.browserAiControl == true)',patch)
        self.assertIn('tab.incognito != privateKeyAction',overlay)
if __name__=='__main__':unittest.main()
