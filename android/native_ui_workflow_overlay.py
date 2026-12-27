"""One bounded native context or address commit; no remote UI script or synthetic keys."""
from pathlib import Path
def once(s,a,b):
    assert s.count(a)==1,(a[:100],s.count(a))
    return s.replace(a,b,1)
def apply(root,here):
    base=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    (base/'BridgeNativeAddressPolicy.kt').write_bytes((here/'BridgeNativeAddressPolicy.kt').read_bytes())
    test=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeNativeAddressPolicyTest.kt'
    test.write_bytes((here/'BridgeNativeAddressPolicyTest.kt').read_bytes())
    bar=base/'view/ActionBar.kt'
    bar.write_text(once(bar.read_text(),'    fun isEditingAddress(): Boolean = editing','''    /** Commit only the exact displayed draft. A hidden bar does not need to
     * be opened just to perform an atomic address edit+Go. Manual submit unchanged. */
    internal fun bridgeAiCommitAddress(expected:String,committed:String):Boolean {
        if(bridgeAiAddressDraft()!=expected||committed.isBlank()||
            committed.length>BridgeDisplayText.ADDRESS_EDITOR_LIMIT||committed.any{it.isISOControl()})return false
        val original=if(editing)rawAddressBeforeEditing else rawAddress
        val unchanged=!editing||expected==textBeforeEditing
        if(unchanged&&committed==expected&&(BridgeDisplayText.isPrivateAddress(original)||
            original.length>BridgeDisplayText.ADDRESS_EDITOR_LIMIT))return false
        if(editing){
            if(committed!=expected&&bridgeAiEditAddress(expected,0,expected.length,committed)==null)return false
            if(vb.etUrl.text.toString()!=committed)return false
            // Do not call onUrlInputDone: it always hides the bar. The grouped
            // operation preserves the mode that was actually present on entry.
            stopEditing(submitted=true)
        }
        return true
    }

    fun isEditingAddress(): Boolean = editing'''))
    shell=base/'BrowserShell.kt'
    shell.write_text(once(shell.read_text(),'''    suspend fun bridgeAiAddress(args: org.json.JSONObject): org.json.JSONObject =
        BrowserAiControl.rejection("interface_unavailable")''','''    suspend fun bridgeAiAddress(args: org.json.JSONObject): org.json.JSONObject =
        BrowserAiControl.rejection("interface_unavailable")
    suspend fun bridgeAiNativeScenario(args: org.json.JSONObject,deadline:Long):org.json.JSONObject =
        BrowserAiControl.rejection("interface_unavailable")'''))
    tv=base/'TvShell.kt'
    s=tv.read_text()
    s=once(s,'''            val uri=android.net.Uri.parse(value)
            val redacted=uri.userInfo!=null||uri.host=="accounts.google.com"||
                Regex("(?i)([?&#])(?:code|token|api[_-]?key|access_token|id_token|password|secret|session_state|oauth_token)=").containsMatchIn(value)
            val state=org.json.JSONObject().put("editing",vb.vActionBar.isEditingAddress()).put("redacted",redacted)
            if(!redacted)state.put("text",value)
            return org.json.JSONObject().put("state","completed").put("address",state)''','''            return org.json.JSONObject().put("state","completed").put("address",bridgeAiReadAddress(value))''')
    s=once(s,'''    override suspend fun bridgeAiAddress(args: org.json.JSONObject): org.json.JSONObject {''','''    private fun bridgeAiReadAddress(value:String = vb.vActionBar.bridgeAiAddressDraft()):org.json.JSONObject {
        val uri=android.net.Uri.parse(value)
        val redacted=uri.userInfo!=null||uri.host=="accounts.google.com"||
            BridgeDisplayText.isPrivateAddress(value)||
            Regex("(?i)([?&#])(?:code|token|api[_-]?key|access_token|id_token|password|secret|session_state|oauth_token)=").containsMatchIn(value)
        val state=org.json.JSONObject().put("editing",vb.vActionBar.isEditingAddress()).put("redacted",redacted)
        if(!redacted)state.put("text",value)
        return state
    }

    private fun bridgeScenarioAllowed(owner:BrowserTab,deadline:Long):Boolean =
        controller.currentTab.value===owner && owner.selected && !owner.incognito && !policy.kids &&
            policy.settings && activity.hasWindowFocus() && !activity.isFinishing && !activity.isDestroyed &&
            !fullscreen && !takesDpad() && !vb.vPlayerScreen.isOpen && !vb.vVideoChoice.isOpen &&
            !videoMode.isActive && BridgeRuntime.readerAllowed(activity) &&
            android.os.SystemClock.elapsedRealtime()<deadline

    private fun bridgeScenarioInterface():org.json.JSONObject? {
        val state=bridgeAiControl(org.json.JSONObject().put("mode","state")).optJSONObject("interface") ?: return null
        // Existing state includes capture/close; the actual reveal animation must
        // also settle before this grouped operation reports an observed mode.
        val revealing=state.optBoolean("chrome_visible")&&
            (vb.rlActionBar.alpha<0.99f||kotlin.math.abs(vb.rlActionBar.translationY)>1f)
        if(revealing)state.put("transitioning",true)
        return state
    }

    private suspend fun bridgeScenarioAwaitInterface(owner:BrowserTab,desired:Boolean?,deadline:Long):org.json.JSONObject? {
        val until=minOf(deadline,android.os.SystemClock.elapsedRealtime()+1800L)
        while(bridgeScenarioAllowed(owner,until)){
            val state=bridgeScenarioInterface()?:return null
            if(!state.optBoolean("transitioning")&&(desired==null||state.optBoolean("chrome_visible")==desired))return state
            kotlinx.coroutines.delay(40)
        }
        return null
    }

    override suspend fun bridgeAiNativeScenario(args:org.json.JSONObject,deadline:Long):org.json.JSONObject {
        val owner=controller.currentTab.value?:return BrowserAiControl.rejection("no_active_tab")
        if(!bridgeScenarioAllowed(owner,deadline))return BrowserAiControl.rejection("local_blocked")
        return if(args.optString("mode")=="context")bridgeAiContext(args,owner,deadline)
        else bridgeAiAddressCommit(args,owner,deadline)
    }

    private suspend fun bridgeAiContext(args:org.json.JSONObject,owner:BrowserTab,deadline:Long):org.json.JSONObject {
        if(args.keys().asSequence().toSet()!=setOf("mode","open_main")||args.opt("open_main") !is Boolean)
            return BrowserAiControl.rejection("invalid_args")
        val initial=bridgeScenarioAwaitInterface(owner,null,deadline)?:return BrowserAiControl.rejection("interface_unavailable")
        val open=args.getBoolean("open_main")&&!initial.optBoolean("chrome_visible")
        var observed=initial
        if(open){
            // Do not dismiss unrelated native screens, dialogs, page IME or media.
            if(initial.optJSONArray("panels")?.length()!=0||homeImeVisible())
                return BrowserAiControl.rejection("close_menu_first")
            showMenuOverlay()
            val settled=bridgeScenarioAwaitInterface(owner,true,deadline)
            if(settled==null)return org.json.JSONObject().put("state","context_requested")
                .put("interface",bridgeScenarioInterface()?:observed)
                .put("observation",org.json.JSONObject().put("verified",false).put("kind","context_pending"))
            observed=settled
        }
        if(!bridgeScenarioAllowed(owner,deadline))return if(open)
            org.json.JSONObject().put("state","context_requested").put("interface",observed)
                .put("observation",org.json.JSONObject().put("verified",false).put("kind","context_pending"))
            else BrowserAiControl.rejection("interface_unavailable")
        return org.json.JSONObject().put("state","completed").put("interface",observed)
            .put("address",bridgeAiReadAddress())
            .put("observation",org.json.JSONObject().put("verified",true).put("kind","settled_context"))
    }

    private suspend fun bridgeAiAddressCommit(args:org.json.JSONObject,owner:BrowserTab,deadline:Long):org.json.JSONObject {
        val mode=args.optString("mode")
        val op=args.optString("operation")
        val keys=args.keys().asSequence().toSet()
        val wanted=when{
            mode=="address"&&op=="go" -> setOf("mode","operation","expected_address")
            mode=="address_workflow"&&op=="set" -> setOf("mode","operation","expected_address","text")
            mode=="address_workflow"&&op=="replace" -> setOf("mode","operation","expected_address","text","start","end")
            else -> return BrowserAiControl.rejection("invalid_operation")
        }
        if(keys!=wanted||args.opt("expected_address") !is String||
            op!="go"&&args.opt("text") !is String)return BrowserAiControl.rejection("invalid_args")
        val initial=bridgeScenarioAwaitInterface(owner,null,deadline)?:return BrowserAiControl.rejection("interface_unavailable")
        if(owner.loading||initial.optJSONArray("panels")?.length()!=0||
            homeImeVisible()&&!vb.vActionBar.isEditingAddress())
            return BrowserAiControl.rejection("close_menu_first")
        val expected=args.getString("expected_address")
        val before=vb.vActionBar.bridgeAiAddressDraft()
        if(before!=expected)return BrowserAiControl.rejection("address_changed")
        val start=if(op=="replace")(args.opt("start") as? Number)?.let{n->n.toInt().takeIf{it.toDouble()==n.toDouble()}} else null
        val end=if(op=="replace")(args.opt("end") as? Number)?.let{n->n.toInt().takeIf{it.toDouble()==n.toDouble()}} else null
        val draft=BridgeNativeAddressPolicy.draft(before,expected,op,
            if(op=="go")null else args.getString("text"),start,end)?:return BrowserAiControl.rejection("invalid_args")
        // Same resolver/configuration as the real address Go, but no invisible
        // inline suggestion or arbitrary external Android intent may substitute.
        val target=com.phlox.tvwebbrowser.browser.UrlInputResolver.resolve(draft,AppContext.provideConfig().searchEngineURL.value)
            ?.takeIf{it.length<=BridgeNativeAddressPolicy.LIMIT&&com.phlox.tvwebbrowser.BridgeGeneratedPreview.isWebUrl(it)}
            ?:return BrowserAiControl.rejection("invalid_navigation_target")
        val originalUrl=owner.url
        val originalEpoch=owner.bridgeAdaptiveDocumentEpoch
        val originalEngine=owner.bridgeEngineRevision
        val visible=initial.optBoolean("chrome_visible")
        if(!bridgeScenarioAllowed(owner,deadline)||owner.loading||owner.url!=originalUrl||
            !vb.vActionBar.bridgeAiCommitAddress(expected,draft))return BrowserAiControl.rejection("address_changed")
        var observed=initial
        fun receipt(verified:Boolean,kind:String,matches:Boolean,preserved:Boolean)=org.json.JSONObject()
            .put("state",if(verified)"completed" else "navigation_requested").put("navigation_requested",true)
            .put("committed_chars",draft.length).put("interface",observed)
            .put("observation",org.json.JSONObject().put("verified",verified).put("kind",kind)
                .put("target_matches",matches).put("interface_preserved",preserved))
        try {
            host.navigateUser(target)
            // Respect the user's existing current/new-tab policy. A native
            // generated/ordinary boundary may legitimately select a new tab.
            val destination=controller.currentTab.value?:return receipt(false,"navigation_unconfirmed",false,false)
            if(!bridgeScenarioAllowed(destination,deadline))return receipt(false,"tab_or_browser_changed",false,false)
            if(destination!==owner&&!BridgeNativeAddressPolicy.sameUrl(target,destination.url))
                return receipt(false,"tab_or_browser_changed",false,false)
            // Restore only the entry mode, once; never repeatedly reopen after a
            // user has independently moved focus during observation.
            val now=bridgeScenarioInterface()?:return receipt(false,"interface_unconfirmed",false,false)
            observed=now
            if(visible&&!now.optBoolean("chrome_visible"))showMenuOverlay()
            else if(!visible&&now.optBoolean("chrome_visible"))hideMenuOverlay()
            val until=minOf(deadline,android.os.SystemClock.elapsedRealtime()+5200L)
            var matched=false
            var preserved=false
            while(bridgeScenarioAllowed(destination,until)){
                observed=bridgeScenarioInterface()?:return receipt(false,"interface_unconfirmed",matched,false)
                preserved=!observed.optBoolean("transitioning")&&observed.optBoolean("chrome_visible")==visible&&!homeImeVisible()
                val changed=destination!==owner||destination.bridgeAdaptiveDocumentEpoch!=originalEpoch||
                    destination.bridgeEngineRevision!=originalEngine||
                    destination.url!=originalUrl
                val committed=changed&&!destination.loading&&destination.bridgeAdaptiveCommittedEpoch>=0&&
                    destination.bridgeAdaptiveCommittedEpoch==destination.bridgeAdaptiveDocumentEpoch
                matched=committed&&BridgeNativeAddressPolicy.sameUrl(target,destination.url)&&
                    BridgeNativeAddressPolicy.sameUrl(target,destination.pageUrl)
                if(matched&&preserved)return receipt(true,"navigation_committed",true,true)
                if(committed&&!matched)return receipt(false,"unexpected_redirect",false,preserved)
                kotlinx.coroutines.delay(50)
            }
            val changedOwner=controller.currentTab.value!==destination||!activity.hasWindowFocus()
            return receipt(false,if(changedOwner)"tab_or_browser_changed" else if(matched)"interface_unconfirmed" else "navigation_pending",
                if(changedOwner)false else matched,if(changedOwner)false else preserved)
        }catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
        catch(_:Exception){return receipt(false,"navigation_unconfirmed",false,false)}
    }

    override suspend fun bridgeAiAddress(args: org.json.JSONObject): org.json.JSONObject {''')
    tv.write_text(s)
