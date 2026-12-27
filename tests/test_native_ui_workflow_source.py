import pathlib,sys,unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]/'android'
sys.path.insert(0,str(ROOT))
import native_ui_workflow_overlay as overlay

class NativeUiWorkflowSourceTests(unittest.TestCase):
    def test_native_only_exact_guard_and_observed_commit(self):
        source=(ROOT/'native_ui_workflow_overlay.py').read_text()
        self.assertIn('BridgeNativeAddressPolicy.draft(before,expected,op',source)
        self.assertIn('UrlInputResolver.resolve(draft,AppContext.provideConfig().searchEngineURL.value)',source)
        self.assertIn('host.navigateUser(target)',source)
        self.assertIn('host.bridgeNavigateCurrent(target)',source)
        self.assertIn('BridgeNativeAddressPolicy.currentGuard',source)
        self.assertIn('urlGuard&&(vb.vActionBar.isEditingAddress()||homeImeVisible())',source)
        self.assertIn('put("navigation_requested",false)',source)
        self.assertIn('bridgeAiCommitAddress(commitExpected,draft,forceEdit=',source)
        self.assertIn('destination.bridgeAdaptiveCommittedEpoch==destination.bridgeAdaptiveDocumentEpoch',source)
        self.assertIn('BridgeNativeAddressPolicy.sameUrl(target,destination.pageUrl)',source)
        self.assertIn('if(matched&&preserved)return receipt(true,"navigation_committed",true,true)',source)
        self.assertIn('if(visible&&!now.optBoolean("chrome_visible"))showMenuOverlay()',source)
        self.assertIn('else if(!visible&&now.optBoolean("chrome_visible"))hideMenuOverlay()',source)
        self.assertNotIn('dispatchKeyEvent(',source)
        self.assertNotIn('evaluateJavascript(',source)
    def test_context_and_protocol_gate(self):
        source=(ROOT/'native_ui_workflow_overlay.py').read_text()
        self.assertIn('setOf("mode","open_main")',source)
        self.assertIn('bridgeScenarioAwaitInterface(owner,true,deadline)',source)
        self.assertIn('put("state","context_requested")',source)
        self.assertIn('put("kind","settled_context")',source)
        self.assertIn('put("native_ui_workflow", cfg.browserAiControl)',(ROOT/'BridgeSession.kt').read_text())
        self.assertIn('shell.bridgeAiNativeScenario(args,deadline)',(ROOT/'BridgeActions.inc.kt').read_text())
    def test_smart_zoom_selection_returns_json_after_optional_fields(self):
        source=(ROOT/'BridgeActions.inc.kt').read_text()
        self.assertIn('result.put("snapshot_id",args.optString("snapshot_id")).put(field,rawId)\n            }\n            result\n        }else{',source)
    def test_policy_has_exact_draft_and_no_hidden_substitution(self):
        source=(ROOT/'BridgeNativeAddressPolicy.kt').read_text()
        self.assertIn('before!=expected',source)
        self.assertIn('before.replaceRange(start,end,text)',source)
        self.assertIn('!boundary(before,start)||!boundary(before,end)',source)
        self.assertIn('u.userInfo!=null',source)
        self.assertIn('u.rawQuery,u.rawFragment',source)
if __name__=='__main__':unittest.main()
