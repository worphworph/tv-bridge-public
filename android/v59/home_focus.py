"""Owned generated Home only: non-editing logical focus and explicit native click."""
from pathlib import Path
def once(s,a,b):
    assert s.count(a)==1,(a[:90],s.count(a))
    return s.replace(a,b,1)

def cursor(s):
    s=once(s,'    private var hoveredChild: View? = null','''    private var hoveredChild: View? = null

    /** Home-only hover lifecycle reset. Discard a stale child routing identity
     * even if the renderer already discarded the previous hover. Next move
     * enters the current child afresh, without changing ordinary cursor modes. */
    fun resetHomeLogicalHoverStream() {
        if (homeLogicalHover) homeLogicalHover = false
        else if (::cursorDrawerDelegate.isInitialized) cursorDrawerDelegate.clearHomeLogicalHover()
        hoveredChild = null
    }''')
    s=once(s,'    /** The cursor is on the screen now */','''    /** An owned saved Home never draws or operates the simulated pilot pointer. */
    var homeLogicalOwnerActive = false
        set(value) {
            if (field == value) return
            field = value
            if (value && ::cursorDrawerDelegate.isInitialized) cursorDrawerDelegate.resetInputOnLifecycle()
            if (!value) homeLogicalHover = false
            invalidate()
        }

    /** Native hover is for the actual authored styling, not for a synthetic drawn cursor. */
    var homeLogicalHover = false
        set(value) {
            if (field == value) return
            field = value
            if (!value && ::cursorDrawerDelegate.isInitialized) cursorDrawerDelegate.clearHomeLogicalHover()
            invalidate()
        }

    /** The cursor is on the screen now */''')
    s=once(s,'!cursorHidden && cursorDrawerDelegate.drawsCursor','!cursorHidden && !homeLogicalOwnerActive && !homeLogicalHover && cursorDrawerDelegate.drawsCursor')
    s=once(s,'        super.onSizeChanged(w, h, ow, oh)','''        super.onSizeChanged(w, h, ow, oh)
        if (w != ow || h != oh) homeLogicalHover = false''')
    s=once(s,'        Log.d("CursorLayout", "dispatchKeyEvent: $event")','''        Log.d("CursorLayout", "dispatchKeyEvent: $event")
        if (homeLogicalOwnerActive && !willNotDraw() && event.keyCode in setOf(KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)) {
            // The IME owns its navigation; no fallback pixel cursor if Shell hasn't bound yet.
            if (ViewCompat.getRootWindowInsets(rootView)?.isVisible(WindowInsetsCompat.Type.ime()) == true)
                return super.dispatchKeyEvent(event)
            return true
        }''')
    s=once(s,'        Log.d("CursorLayout", "dispatchGenericMotionEvent: $event")','''        Log.d("CursorLayout", "dispatchGenericMotionEvent: $event")
        homeLogicalHover = false
        if (homeLogicalOwnerActive) return super.dispatchGenericMotionEvent(event)''')
    s=once(s,'        if (!hasWindowFocus && ::cursorDrawerDelegate.isInitialized)','''        if (!hasWindowFocus && homeLogicalOwnerActive) resetHomeLogicalHoverStream()
        else if (!hasWindowFocus) homeLogicalHover = false
        if (!hasWindowFocus && ::cursorDrawerDelegate.isInitialized)''')
    s=once(s,'    override fun onDetachedFromWindow() {','''    override fun onDetachedFromWindow() {
        homeLogicalHover = false''')
    return once(s,'        cursorDrawerDelegate.dispatchDraw(canvas)','        if (!homeLogicalOwnerActive && !homeLogicalHover) cursorDrawerDelegate.dispatchDraw(canvas)')

def delegate(s):
    s=once(s,'    /** Shows the cursor at the point of the surface (kept inside it) */','''    /** Native mouse hover only, without click, DOM focus or the cursor's appearing animation. */
    fun moveHomeLogicalHover(x: Float, y: Float) {
        if (dpadCenterPressed || grabMode || !surface.isAttachedToWindow) return
        cursorPosition.set(bound(x, 0f, (surface.width - 1).toFloat()), bound(y, 0f, (surface.height - 1).toFloat()))
        mouseEmulator.move(cursorPosition.x, cursorPosition.y, false)
    }

    fun clearHomeLogicalHover() {
        mouseEmulator.detach()
    }

    /** Shows the cursor at the point of the surface (kept inside it) */''')
    s=once(s,'fun click(showCursor: Boolean): Boolean','fun click(showCursor: Boolean, keepHover: Boolean = false): Boolean')
    return once(s,'if (showCursor) animateAppearing() else pointer.detach()','if (showCursor) animateAppearing() else if (!keepHover) pointer.detach()')

def engine(s):
    s=once(s,'            cursorLayout = CursorLayout(activityContext).apply {\n                addView(webView)', '''            cursorLayout = CursorLayout(activityContext).apply {
                addView(webView)
                homeLogicalOwnerActive = isolatedGenerated && !tab.incognito && !AppContext.kidsProfile &&
                    AppContext.provideConfig().homePageMode == Config.HomePageMode.HOME_PAGE &&
                    com.phlox.tvwebbrowser.BridgeGeneratedPreview.homeUrl(activityContext) == tab.url''')
    s=once(s,'    override fun onDetachFromWindow(completely: Boolean, destroyTab: Boolean) {','''    override fun onDetachFromWindow(completely: Boolean, destroyTab: Boolean) {
        // One private fixed cleanup on actual detach, not on every key or frame.
        if (isolatedGenerated) webView?.let { view ->
            if (view.isCurrentGeneratedDocument(tab.url))
                view.evaluateJavascript("(function(){var k=Symbol.for('tvbridge.local.home.geometry.v62'),s=window[k];if(s&&s.paint)s.paint(0);if(s&&s.paintStyle)s.paintStyle.remove();delete window[k]})()",null)
        }
        homeGeometryScript = null''')
    s=once(s,'    private fun dropView(rendererGone: Boolean = false) {','''    private fun dropView(rendererGone: Boolean = false) {
        homeGeometryScript = null''')
    return once(s,'    override fun evaluateJavascript(script: String) {','''    internal fun setHomeLogicalOwnerActive(active: Boolean) {
        cursorLayout?.homeLogicalOwnerActive = active
    }

    internal fun hasHomeLogicalFocus(): Boolean = cursorLayout?.homeLogicalHover == true

    internal fun clearHomeLogicalFocus() {
        cursorLayout?.resetHomeLogicalHoverStream()
        paintHomeLogicalFocus(0)
    }

    private fun paintHomeLogicalFocus(targetId: Int) {
        val view = webView ?: return
        if (!isolatedGenerated || !view.isCurrentGeneratedDocument(tab.url)) return
        view.evaluateJavascript("(function(){var s=window[Symbol.for('tvbridge.local.home.geometry.v62')];if(s&&s.paint)s.paint(" + targetId + ");})()", null)
    }

    private var homeGeometryScript: String? = null

    private fun homeScript(view: WebViewEx, expected: String, action: Int, target: Int): String? {
        val asset = homeGeometryScript ?: runCatching {
            view.context.assets.open("tvbridge/home_focus.js").bufferedReader().use { it.readText() }
        }.getOrNull()?.also { homeGeometryScript = it } ?: return null
        val preference = if (action == 0)
            com.phlox.tvwebbrowser.activity.main.BridgeOwnedHomePreference.read(view.context,expected)
                ?.let { org.json.JSONObject.quote(it) } ?: "null" else "null"
        return asset.replace("__ACTION__", action.toString()).replace("__TARGET__",target.toString())
            .replace("__HOME_PREF__",preference)
    }

    private fun homeGeometryEligible(view: WebViewEx, expected: String): Boolean =
        webView === view && cursorLayout != null && tab.selected && !tab.loading && !tab.incognito &&
            !AppContext.kidsProfile && tab.url == expected && tab.pageUrl == expected &&
            isolatedGenerated && view.isCurrentGeneratedDocument(expected) && view.isShown &&
            view.isAttachedToWindow && view.width > 0 && view.height > 0

    internal fun homeLogicalFocus(expected: String, action: Int, targetId: Int,
        callback: (com.phlox.tvwebbrowser.activity.main.BridgeHomeGeometry.Probe?) -> Unit) {
        val view = webView ?: run { callback(null); return }
        val layout = cursorLayout
        if (!homeGeometryEligible(view,expected)) { callback(null); return }
        val w = view.width
        val h = view.height
        val scrollX = view.scrollX
        val scrollY = view.scrollY
        val script = homeScript(view,expected,action,targetId) ?: run { callback(null); return }
        view.evaluateJavascript(script) { raw ->
            if (!homeGeometryEligible(view,expected) || cursorLayout !== layout || view.width != w ||
                view.height != h || view.scrollX != scrollX || view.scrollY != scrollY || raw == null || raw.length > 49152) {
                callback(null); return@evaluateJavascript
            }
            val obj = runCatching { org.json.JSONObject(raw) }.getOrNull()
            if (obj == null) { callback(null); return@evaluateJavascript }
            val vw=obj.optDouble("w"); val vh=obj.optDouble("h")
            if (!vw.isFinite() || !vh.isFinite() || vw<=0 || vh<=0 || kotlin.math.abs((w/vw)/(h/vh)-1.0)>0.12) {
                callback(null); return@evaluateJavascript
            }
            fun parse(item: org.json.JSONObject?): com.phlox.tvwebbrowser.activity.main.BridgeHomeGeometry.Target? {
                val it=item ?: return null
                val id=it.optInt("id",-1);val group=it.optInt("details",-1)
                val l=it.optDouble("l");val t=it.optDouble("t");val r=it.optDouble("r");val b=it.optDouble("b")
                if (id !in 1..1000000000 || group !in 0..1000000000 ||
                    !listOf(l,t,r,b).all { n->n.isFinite() } || l<0 || t<0 || r>vw || b>vh || r<=l || b<=t) return null
                return com.phlox.tvwebbrowser.activity.main.BridgeHomeGeometry.Target(id,
                    (l*w/vw).toFloat(),(t*h/vh).toFloat(),(r*w/vw).toFloat(),(b*h/vh).toFloat(),
                    it.optBoolean("search"),it.optBoolean("edit"),it.optBoolean("link"),group,
                    it.optBoolean("detailsOpen"),it.optBoolean("summary"),it.optInt("part",0).takeIf { n -> n in 0..2 } ?: return null)
            }
            val target=parse(obj.optJSONObject("target")) ?: run {callback(null);return@evaluateJavascript}
            val items=obj.optJSONArray("items")
            val snapshot=if(items!=null && items.length() in 1..128) {
                val targets=(0 until items.length()).mapNotNull { parse(items.optJSONObject(it)) }
                if(targets.size!=items.length() || targets.map{it.id}.distinct().size!=targets.size ||
                    targets.none{it.id==target.id}) null else
                    com.phlox.tvwebbrowser.activity.main.BridgeHomeGeometry.Snapshot(targets,target.id,
                        obj.optInt("focused",0).takeIf { n->targets.any{it.id==n} })
            } else null
            if (action!=5 && snapshot==null) {callback(null);return@evaluateJavascript}
            callback(com.phlox.tvwebbrowser.activity.main.BridgeHomeGeometry.Probe(target,snapshot,
                obj.optBoolean("prefMarked"),com.phlox.tvwebbrowser.activity.main.BridgeOwnedHomePreferencePolicy.value(obj.opt("prefToken") as? String),
                obj.optBoolean("restoreFound"),obj.optBoolean("restoreAck")))
        }
    }

    internal fun blurHomeLogicalTarget(expected: String, targetId: Int) {
        val view=webView ?: return
        if (!homeGeometryEligible(view,expected)) return
        homeScript(view,expected,9,targetId)?.let { view.evaluateJavascript(it,null) }
    }

    internal fun confirmHomePreference(expected: String, callback:(String?)->Unit) {
        val view=webView ?: run {callback(null);return}
        if (!homeGeometryEligible(view,expected)) {callback(null);return}
        val script=homeScript(view,expected,10,0) ?: run {callback(null);return}
        view.evaluateJavascript(script) { raw->
            if (!homeGeometryEligible(view,expected) || raw==null || raw.length>256) callback(null)
            else callback(com.phlox.tvwebbrowser.activity.main.BridgeOwnedHomePreferencePolicy.value(
                runCatching { org.json.JSONObject(raw).opt("prefToken") as? String }.getOrNull()))
        }
    }

    internal fun showHomeLogicalFocus(targetId: Int) {
        val layout = cursorLayout ?: return
        layout.resetHomeLogicalHoverStream()
        layout.homeLogicalHover = true
        paintHomeLogicalFocus(targetId)
    }

    /** Only called after explicit OK, with current revalidated geometry. Existing native click path. */
    internal fun clickHomeLogicalFocus(rect: android.graphics.RectF, keepHover: Boolean): Boolean {
        val cursor = getCursorDrawerDelegate() ?: return false
        if (keepHover) cursor.moveHomeLogicalHover(rect.centerX(), rect.centerY())
        else cursor.moveTo(rect.centerX(), rect.centerY())
        return cursor.click(showCursor = false, keepHover = keepHover)
    }

    override fun evaluateJavascript(script: String) {''')

def gate(s):
    s=once(s,'/** One attempt for each genuine Home activation, never on a same-page reload or scroll. */',
        '/** One attempt per Home activation; owned saved Home also re-arms on a new document epoch. */')
    s=once(s,'    private var home = false','    private var documentEpoch: Long? = null\n    private var home = false')
    s=once(s,'    fun observe(newOwner: T?, newUrl: String?, isHome: () -> Boolean) {',
        '    fun observe(newOwner: T?, newUrl: String?, newDocumentEpoch: Long? = null, isHome: () -> Boolean) {')
    s=once(s,'        if (owner === newOwner && url == newUrl) return',
        '        if (owner === newOwner && url == newUrl && documentEpoch == newDocumentEpoch) return')
    s=once(s,'        url = newUrl\n        home =', '        url = newUrl\n        documentEpoch = newDocumentEpoch\n        home =')
    return s + '''
/** One explicit editable OK may return to logical navigation only after real IME show/hide. */
internal class BridgeHomeImeReturnGate<T : Any> {
    private var owner: T? = null
    private var shown = false
    fun arm(owner: T) { this.owner = owner; shown = false }
    fun clear() { owner = null; shown = false }
    fun discardUnless(valid: (T) -> Boolean) { owner?.let { if (!valid(it)) clear() } }
    fun hasPending() = owner != null
    fun dismissRequested(): Boolean {
        if (owner == null) return false
        // MainActivity verified a visible IME before requesting hide.
        shown = true
        return true
    }
    fun visibility(visible: Boolean, userDirection: Boolean = false): T? {
        val pending = owner ?: return null
        if (visible) { shown = true; return null }
        // TV overlays may never dispatch the show event to the activity root.
        // An explicit direction after IME is absent may leave the known edited Home.
        if (!shown && !userDirection) return null
        clear()
        return pending
    }
}
'''

def gate_test(s):
    return once(s,'    @Test fun userInputAndNavigationInvalidateDelayedResult() {','''    @Test fun ownedHomeRearmsExactlyOnceForNewDocument() {
        val gate=BridgeHomeCursorGate<Any>(); val tab=Any()
        gate.observe(tab,"owned",1L){true}
        val initial=gate.take(tab,"owned")!!
        gate.observe(tab,"owned",1L){true}
        assertNull(gate.take(tab,"owned"))
        gate.observe(tab,"owned",2L){true}
        assertFalse(gate.current(tab,"owned",initial))
        val refreshed=gate.take(tab,"owned")!!
        gate.observe(tab,"owned",2L){true}
        assertNull(gate.take(tab,"owned"))
        assertTrue(gate.current(tab,"owned",refreshed))
        gate.cancel()
        gate.observe(tab,"owned",2L){true}
        assertNull(gate.take(tab,"owned"))
        gate.observe(tab,"owned",3L){true}
        assertNotNull(gate.take(tab,"owned"))
    }
    @Test fun imeReturnOnlyAfterActualShowHideAndValidOwner() {
        val gate=BridgeHomeImeReturnGate<Any>(); val owner=Any()
        gate.arm(owner)
        assertNull(gate.visibility(false))
        assertNull(gate.visibility(true))
        assertNull(gate.visibility(true))
        assertSame(owner,gate.visibility(false))
        assertNull(gate.visibility(false))
        gate.arm(owner)
        gate.visibility(true)
        gate.discardUnless { false }
        assertNull(gate.visibility(false))
        gate.arm(owner)
        gate.visibility(true)
        gate.clear()
        assertNull(gate.visibility(false))
    }
    @Test fun imeReturnSurvivesMissingRootShowAndBackOrFirstDirection() {
        val gate=BridgeHomeImeReturnGate<Any>(); val owner=Any()
        gate.arm(owner)
        assertNull(gate.visibility(false))
        assertTrue(gate.dismissRequested())
        assertNull(gate.visibility(true))
        assertSame(owner,gate.visibility(false))
        assertNull(gate.visibility(false))
        gate.arm(owner)
        assertNull(gate.visibility(true,userDirection=true))
        assertSame(owner,gate.visibility(false,userDirection=true))
        gate.arm(owner)
        assertSame(owner,gate.visibility(false,userDirection=true))
        gate.arm(owner)
        gate.discardUnless { false }
        assertFalse(gate.dismissRequested())
        assertNull(gate.visibility(false,userDirection=true))
    }
    @Test fun userInputAndNavigationInvalidateDelayedResult() {''')

def shell(s):
    s=once(s,'        bridgeHomeCursorGate.observe(tab,url) {','''        updateOwnedHomePointerPolicy()
        homeImeReturn.discardUnless(::homeLogicalOwner)
        homeImeRestoreOwner?.let { if (!homeLogicalOwner(it)) resetHomeImeRestore() }
        val owned = tab != null && url != null &&
            com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url) &&
            settingsModel.homePageMode == Config.HomePageMode.HOME_PAGE &&
            com.phlox.tvwebbrowser.BridgeGeneratedPreview.homeUrl(activity) == url
        bridgeHomeCursorGate.observe(tab,url, if (owned) tab?.bridgeAdaptiveDocumentEpoch else null) {''')
    s=once(s,'    private val bridgeHomeCursorGate = BridgeHomeCursorGate<BrowserTab>()','''    private val bridgeHomeCursorGate = BridgeHomeCursorGate<BrowserTab>()
    private data class HomeLogicalSession(val tab: BrowserTab, val url: String, val epoch: Long,
        val engine: com.phlox.tvwebbrowser.webengine.webview.WebViewWebEngine)
    private var homeLogicalSession: HomeLogicalSession? = null
    private var homeLogicalPending = false
    private var homeLogicalRequestGeneration = 0L
    private var homeLogicalVisible = false
    private data class HomeOk(val owner:HomeLogicalSession,val intent:BridgeHomeGeometry.PendingOk)
    private var homeOkDown: HomeOk? = null
    private var homeOkPending: HomeOk? = null
    private var homeOkInFlight: HomeOk? = null
    private var homeReadyRetryOwner: HomeLogicalSession? = null
    private var homeReadyRetryPosted = false

    private fun discardHomeOk() {homeOkDown=null;homeOkPending=null;homeOkInFlight=null}

    private fun drainHomeOk(session:HomeLogicalSession) {
        val pending=homeOkPending ?: return
        homeOkPending=null
        if(pending.owner!=session||homeGeometry?.let(pending.intent::target)==null||!homeLogicalEligible(session))return
        homeOkInFlight=pending
        requestHomeLogicalFocus(session,5)
    }

    private fun scheduleHomeReadyRetry(session:HomeLogicalSession) {
        if(homeReadyRetryOwner==session||homeReadyRetryPosted||!homeLogicalOwner(session))return
        homeReadyRetryOwner=session;homeReadyRetryPosted=true
        bridgeHomeCursorGate.rearmActiveHome()
        val posted=session.engine.getView()?.postDelayed({
            homeReadyRetryPosted=false
            if(homeReadyRetryOwner==session&&homeLogicalOwner(session)&&!isPageCovered())bridgePlaceHomeCursor()
        },100L)==true
        if(!posted)homeReadyRetryPosted=false
    }
    private var homeLogicalDetailsOpen = false
    private var homeLogicalDetailsPending = false
    private var homeLogicalDetailsBackPending = false
    private var homePreferenceGeneration = 0L
    private var homePreferenceExpected: String? = null
    private var homePreferenceOwner: HomeLogicalSession? = null
    private var homeGeometry: BridgeHomeGeometry.Snapshot? = null
    private data class HomeViewport(val width:Int,val height:Int,val x:Int,val y:Int)
    private var homeGeometryViewport: HomeViewport? = null
    private fun homeViewport(session:HomeLogicalSession):HomeViewport? = session.engine.getView()?.let{
        HomeViewport(it.width,it.height,it.scrollX,it.scrollY)
    }
    private var homeChromeReturnOwner: HomeLogicalSession? = null
    private var homeChromeReturnTarget = 0
    private var homeGeometryTargetId = 0
    private var homeGeometryQueued: Int? = null
    private var homeGeometryProbeAction = -1
    private var homeGeometryDirections = 0
    private var homeGeometryProbes = 0
    private var homeGeometryFullScans = 0
    private var homeGeometryBoundaries = 0
    private var homeGeometryCoalesced = 0
    private var homeGeometryMaxMs = 0L

    private fun homeGeometryLog() {
        android.util.Log.d("TVBridgeHomeFocus","geometry directions=$homeGeometryDirections probes=$homeGeometryProbes full_scans=$homeGeometryFullScans boundary=$homeGeometryBoundaries coalesced=$homeGeometryCoalesced max_probe_ms=$homeGeometryMaxMs")
    }

    private fun homeTargetRect(target:BridgeHomeGeometry.Target) =
        android.graphics.RectF(target.left,target.top,target.right,target.bottom)

    private fun moveHomeGeometry(session:HomeLogicalSession, action:Int) {
        if (!homeLogicalEligible(session)) return
        if (homeLogicalPending) {
            if (homeGeometryProbeAction != 5 && !homeLogicalDetailsBackPending) {homeGeometryQueued=action;homeGeometryCoalesced++}
            return
        }
        val snapshot=homeGeometry?.takeIf { homeGeometryViewport==homeViewport(session) }
        val decision=snapshot?.direction(action)
        if (snapshot==null || decision==null) {
            homeGeometryQueued=action
            requestHomeLogicalFocus(session,8)
            return
        }
        homeGeometryDirections++
        if (homeGeometryDirections%20==0) homeGeometryLog()
        if (decision.closeDetails) { homeGeometryQueued=null;requestHomeLogicalFocus(session,7);return }
        val target=decision.target
        if (target.id==snapshot.selectedId) {homeGeometryBoundaries++;return}
        // A search field can retain native DOM focus after its provider menu closes.
        snapshot.focusedId?.takeIf { it != target.id }?.let { focused ->
            session.engine.blurHomeLogicalTarget(session.url,focused)
        }
        homeGeometry=snapshot.choose(target.id)
        homeGeometryTargetId=target.id
        homeLogicalDetailsOpen=target.detailsOpen
        session.engine.showHomeLogicalFocus(target.id)
    }

    private fun storeHomePreference(session:HomeLogicalSession, expected:String) {
        val generation=++homePreferenceGeneration
        homePreferenceExpected=expected
        homePreferenceOwner=session
        android.util.Log.d("TVBridgeHomeFocus","home_preference_candidate")
        // One asynchronous confirmation after actual WebView click delivery; independent of geometry.
        val view=session.engine.getView() ?: return
        view.postDelayed({
            if (homePreferenceGeneration!=generation || !homeLogicalOwner(session) || !BridgeRuntime.readerAllowed(activity)) return@postDelayed
            session.engine.confirmHomePreference(session.url) { actual->
                if (homePreferenceGeneration!=generation || !homeLogicalOwner(session) || !BridgeRuntime.readerAllowed(activity)) return@confirmHomePreference
                val stored=actual==expected && runCatching { BridgeOwnedHomePreference.save(activity,session.url,actual) }.getOrDefault(false)
                homePreferenceExpected=null;homePreferenceOwner=null
                android.util.Log.d("TVBridgeHomeFocus",if(stored) "home_preference_saved" else "home_preference_unconfirmed")
            }
        },120L)
    }
    private val homeImeReturn = BridgeHomeImeReturnGate<HomeLogicalSession>()
    private var homeImeRestoreOwner: HomeLogicalSession? = null
    private var homeImeRestoreAttempt = 0
    private var homeImeQueuedDirection: Int? = null
    private var homeInitialQueuedDirection: Int? = null
    private var homePolicyEngine: com.phlox.tvwebbrowser.webengine.webview.WebViewWebEngine? = null
    private var homePolicyTab: BrowserTab? = null
    private var homePolicyEpoch: Long? = null

    private fun ownedSavedHome(tab: BrowserTab?): Boolean {
        val owner = tab ?: return false
        val url = owner.url
        return !owner.incognito && !policy.kids && BridgeEngineSelection.active == BridgeEngineSelection.CHROMIUM &&
            com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url) &&
            settingsModel.homePageMode == Config.HomePageMode.HOME_PAGE &&
            com.phlox.tvwebbrowser.BridgeGeneratedPreview.homeUrl(activity) == url
    }

    private fun updateOwnedHomePointerPolicy(): Boolean {
        val tab = controller.currentTab.value
        val owned = ownedSavedHome(tab)
        val epoch = if (owned) tab?.bridgeAdaptiveDocumentEpoch else null
        val owner = if (owned) tab else null
        if (homePolicyTab !== owner || homePolicyEpoch != epoch) {
            homeInitialQueuedDirection = null
            discardHomeOk();homeReadyRetryOwner=null;homeReadyRetryPosted=false
            homeChromeReturnOwner=null;homeChromeReturnTarget=0
            homePreferenceGeneration++
            homePreferenceExpected=null;homePreferenceOwner=null
            homeGeometryDirections=0;homeGeometryProbes=0;homeGeometryFullScans=0;homeGeometryBoundaries=0;homeGeometryCoalesced=0;homeGeometryMaxMs=0
            homePolicyTab = owner
            homePolicyEpoch = epoch
        }
        val engine = tab?.takeIf { owned && it.isWebEngineCreated }?.webEngine as?
            com.phlox.tvwebbrowser.webengine.webview.WebViewWebEngine
        if (homePolicyEngine !== engine) {
            homePolicyEngine?.setHomeLogicalOwnerActive(false)
            homePolicyEngine = engine
        }
        engine?.setHomeLogicalOwnerActive(true)
        return owned
    }

    private fun homeImeVisible(): Boolean = androidx.core.view.ViewCompat.getRootWindowInsets(
        activity.window.decorView.rootView)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true

    private fun resetHomeImeRestore() {
        homeImeRestoreOwner = null
        homeImeRestoreAttempt = 0
        homeImeQueuedDirection = null
    }

    private fun maybeRestoreHomeIme(reason: String, explicitDirection: Boolean = false, visible: Boolean = homeImeVisible()) {
        homeImeReturn.discardUnless(::homeLogicalOwner)
        val owner = homeImeReturn.visibility(visible, explicitDirection) ?: return
        if (!homeLogicalOwner(owner)) return
        homeImeRestoreOwner = owner
        homeImeRestoreAttempt = 0
        homeImeQueuedDirection = null
        android.util.Log.d("TVBridgeHomeFocus", "ime_return reason=" + reason)
        bridgeHomeCursorGate.rearmActiveHome()
        // The next layout/focus or user direction also attempts this; no timer/poll.
        vb.root.post { bridgePlaceHomeCursor() }
    }

    override fun bridgeHomeImeDismissRequested() {
        if (homeImeReturn.dismissRequested()) {
            android.util.Log.d("TVBridgeHomeFocus", "ime_dismiss_requested")
            vb.root.post { maybeRestoreHomeIme("back") }
        }
    }

    private fun clearHomeLogicalFocus(preserveForChrome:Boolean=false,preserveOk:Boolean=false) {
        if(!preserveOk)discardHomeOk()
        if(preserveForChrome){
            val old=homeLogicalSession
            if(old!=null&&homeLogicalOwner(old)&&homeGeometryTargetId>0){
                homeChromeReturnOwner=old;homeChromeReturnTarget=homeGeometryTargetId
            }
        }
        homeLogicalSession?.engine?.clearHomeLogicalFocus()
        homeLogicalSession = null
        homeLogicalPending = false
        homeLogicalRequestGeneration++
        homeLogicalVisible = false
        homeLogicalDetailsOpen = false
        homeLogicalDetailsPending = false
        homeLogicalDetailsBackPending = false
        homeGeometry = null
        homeGeometryViewport = null
        homeGeometryTargetId = 0
        homeGeometryQueued = null
        homeGeometryProbeAction = -1
    }

    override fun bridgeHomeHandleBack(): Boolean {
        val session = homeLogicalSession ?: return false
        if (!homeLogicalEligible(session,true) || (!homeLogicalDetailsOpen && !homeLogicalDetailsPending)) return false
        android.util.Log.d("TVBridgeHomeFocus", "details_back")
        discardHomeOk()
        homeGeometryQueued=null;homeInitialQueuedDirection=null
        if (homeLogicalPending) homeLogicalDetailsBackPending = true
        else requestHomeLogicalFocus(session,7)
        return true
    }

    private fun homeLogicalOwner(session: HomeLogicalSession): Boolean {
        val tab = session.tab
        return controller.currentTab.value === tab && tab.isWebEngineCreated && tab.webEngine === session.engine &&
            !tab.incognito && !policy.kids && !tab.loading && tab.url == session.url && tab.pageUrl == session.url &&
            tab.bridgeAdaptiveCommittedEpoch == session.epoch && tab.bridgeAdaptiveDocumentEpoch == session.epoch &&
            com.phlox.tvwebbrowser.BridgeGeneratedPreview.homeUrl(activity) == session.url &&
            settingsModel.homePageMode == Config.HomePageMode.HOME_PAGE
    }

    private fun homeLogicalEligible(session: HomeLogicalSession, allowPageFocusLoss:Boolean=false): Boolean {
        val view = session.engine.getView() ?: return false
        return homeLogicalOwner(session) && BridgeRuntime.readerAllowed(activity) &&
            activity.hasWindowFocus() && !isPageCovered() && bridgeDrawer?.opened != true && view.isShown && (allowPageFocusLoss||view.hasFocus()) &&
            session.engine.isVirtualCursorMode() && !cursorModes.directNavigation && !cursorModes.grab &&
            androidx.core.view.ViewCompat.getRootWindowInsets(view)?.isVisible(
                androidx.core.view.WindowInsetsCompat.Type.ime()) != true
    }

    private fun requestHomeLogicalFocus(session: HomeLogicalSession, action: Int) {
        if(action in 1..4){moveHomeGeometry(session,action);return}
        if (homeLogicalPending || !homeLogicalEligible(session,action==7)) return
        homeLogicalPending = true
        homeGeometryProbeAction = action
        homeGeometryProbes++
        if(action!=5)homeGeometryFullScans++
        val started=android.os.SystemClock.elapsedRealtime()
        val requestGeneration = ++homeLogicalRequestGeneration
        val selectedId=homeGeometryTargetId
        session.engine.homeLogicalFocus(session.url,action,selectedId) { probe ->
            if (homeLogicalSession !== session || homeLogicalRequestGeneration != requestGeneration) return@homeLogicalFocus
            homeLogicalPending = false
            homeGeometryProbeAction = -1
            homeGeometryMaxMs=maxOf(homeGeometryMaxMs,android.os.SystemClock.elapsedRealtime()-started)
            if (!homeLogicalEligible(session,action==7) || probe == null) {
                if ((action==7 || action==5) && homeLogicalEligible(session,action==7)) {
                    homeOkInFlight=null;homeOkPending=null
                    // Never click a missing target; refresh visually without replay.
                    requestHomeLogicalFocus(session,8)
                    return@homeLogicalFocus
                }
                val restoreProbe = action == 0 || action == 11
                val retry = restoreProbe && homeImeRestoreOwner === session && homeLogicalOwner(session) && homeImeRestoreAttempt < 2
                val retryReady=restoreProbe&&homeLogicalOwner(session)&&homeReadyRetryOwner!=session
                clearHomeLogicalFocus(preserveOk=retryReady)
                if(retryReady)scheduleHomeReadyRetry(session)
                if (retry) {
                    android.util.Log.d("TVBridgeHomeFocus","ime_geometry_deferred")
                    bridgeHomeCursorGate.rearmActiveHome()
                } else if (homeImeRestoreOwner === session) {
                    android.util.Log.d("TVBridgeHomeFocus","ime_geometry_unavailable")
                    resetHomeImeRestore()
                }
                return@homeLogicalFocus
            }
            val target=probe.target
            if(action==5){
                val click=homeOkInFlight
                homeOkInFlight=null
                if(click==null||click.owner!=session||click.intent.targetId>0&&click.intent.targetId!=target.id)return@homeLogicalFocus
                if(homeLogicalDetailsBackPending){
                    homeLogicalDetailsBackPending=false
                    requestHomeLogicalFocus(session,7)
                    return@homeLogicalFocus
                }
                val old=homeGeometry?.selected
                // A CSS hover can move a few pixels. Larger movement needs fresh visual selection, not a stale click.
                val tolerance=4f*activity.resources.displayMetrics.density
                if(old==null || !old.nearby(target,tolerance)){
                    // Refresh once, then revalidate the SAME explicit node, never a substitute.
                    if(old?.id==target.id)click.intent.refresh()?.let{homeOkPending=HomeOk(session,it)}
                    requestHomeLogicalFocus(session,8)
                    return@homeLogicalFocus
                }
                if(target.editable){
                    resetHomeImeRestore()
                    homeImeReturn.arm(session)
                    android.util.Log.d("TVBridgeHomeFocus","ime_armed")
                    clearHomeLogicalFocus()
                }
                val clicked=session.engine.clickHomeLogicalFocus(homeTargetRect(target),keepHover=!target.editable)
                if(!clicked&&target.editable)homeImeReturn.clear()
                if(clicked&&!target.editable){
                    if(probe.prefMarked&&probe.prefToken!=null)storeHomePreference(session,probe.prefToken)
                    if(target.details!=0||probe.prefMarked){
                        homeLogicalDetailsPending=target.details!=0
                        // Native mouse delivery is asynchronous. Keep Back confined while
                        // waiting for the menu's real open/checked state, then snapshot once.
                        homeLogicalPending=true
                        val clickGeneration=homeLogicalRequestGeneration
                        session.engine.getView()?.postDelayed({
                            if(homeLogicalSession!==session||homeLogicalRequestGeneration!=clickGeneration)return@postDelayed
                            homeLogicalPending=false
                            if(homeLogicalDetailsBackPending){
                                homeLogicalDetailsBackPending=false
                                requestHomeLogicalFocus(session,7)
                            }else requestHomeLogicalFocus(session,6)
                        },100L)
                    }
                }
                return@homeLogicalFocus
            }
            // If post-click snapshot already proves checked, persist immediately; otherwise the
            // independent single delayed confirmation still handles asynchronous WebView click delivery.
            if(action==6 && homePreferenceOwner===session && homePreferenceExpected!=null &&
                probe.prefToken==homePreferenceExpected &&
                runCatching { BridgeOwnedHomePreference.save(activity,session.url,probe.prefToken) }.getOrDefault(false)){
                homePreferenceGeneration++
                homePreferenceExpected=null;homePreferenceOwner=null
                android.util.Log.d("TVBridgeHomeFocus","home_preference_saved")
            }
            val snapshot=probe.snapshot ?: run {clearHomeLogicalFocus();return@homeLogicalFocus}
            homeGeometry=snapshot
            homeGeometryViewport=homeViewport(session)
            homeGeometryTargetId=target.id
            homeLogicalDetailsOpen=target.detailsOpen
            homeLogicalDetailsPending=false
            // Highlight the selected element independently of the mouse hover stream.
            session.engine.showHomeLogicalFocus(target.id)
            homeLogicalVisible=true
            homeReadyRetryOwner=null
            if(action==0)android.util.Log.d("TVBridgeHomeFocus",
                if(!probe.restoreFound)"home_preference_restore_empty" else if(probe.restoreAck)"home_preference_restore_ack" else "home_preference_restore_unconfirmed")
            if(homeLogicalDetailsBackPending){
                homeLogicalDetailsBackPending=false
                if(target.detailsOpen){requestHomeLogicalFocus(session,7);return@homeLogicalFocus}
            }
            // A keyboard resize can replace the initial restore probe. The exact
            // owner, not its request number, decides who consumes the queued arrow.
            val recovered=homeImeRestoreOwner===session
            val queued=if(recovered)homeImeQueuedDirection else homeGeometryQueued?:homeInitialQueuedDirection
            homeGeometryQueued=null
            homeInitialQueuedDirection=null
            if(recovered){resetHomeImeRestore();android.util.Log.d("TVBridgeHomeFocus","ime_navigation_restored")}
            if(queued!=null){
                // A direction changes the intent; do not enact a stale queued OK.
                homeOkPending=null
                moveHomeGeometry(session,queued)
            }else drainHomeOk(session)
        }
    }

    private fun dispatchHomeLogicalKey(event: KeyEvent): Boolean {
        val action = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> 1
            KeyEvent.KEYCODE_DPAD_RIGHT -> 2
            KeyEvent.KEYCODE_DPAD_UP -> 3
            KeyEvent.KEYCODE_DPAD_DOWN -> 4
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> 5
            else -> { clearHomeLogicalFocus(preserveForChrome=true); return false }
        }
        val owned = updateOwnedHomePointerPolicy()
        // Chrome and IME keep their own input. Real mouse and touch are not intercepted.
        if (owned && (isPageCovered() || homeImeVisible() || !activity.hasWindowFocus() ||
            bridgeDrawer?.opened == true || takesDpad() || !BridgeRuntime.readerAllowed(activity) ||
            cursorModes.directNavigation)) return false
        // On TV the IME can consume Back itself and omit root inset events. The
        // next actual D-pad arrow after the IME is gone still restores this exact Home.
        if (event.action == KeyEvent.ACTION_DOWN && action < 5 && !homeImeVisible() && !isPageCovered())
            maybeRestoreHomeIme("dpad", explicitDirection = true, visible = false)
        val restoring = homeImeRestoreOwner
        if (restoring != null && homeLogicalOwner(restoring) && !homeImeVisible() && !isPageCovered() &&
            activity.hasWindowFocus() && BridgeRuntime.readerAllowed(activity) && bridgeDrawer?.opened != true &&
            !takesDpad() && restoring.engine.isVirtualCursorMode() && !cursorModes.directNavigation && !cursorModes.grab) {
            if (event.action == KeyEvent.ACTION_DOWN && action < 5) homeImeQueuedDirection = action
            if(action==5&&homeImeQueuedDirection==null){
                if(event.action==KeyEvent.ACTION_DOWN&&event.repeatCount==0)homeOkDown=HomeOk(restoring,BridgeHomeGeometry.PendingOk(0))
                if(event.action==KeyEvent.ACTION_UP){homeOkPending=homeOkDown;homeOkDown=null}
            }
            if (!homeLogicalPending && !bridgeHomeCursorGate.waiting() && homeImeRestoreAttempt < 2)
                bridgeHomeCursorGate.rearmActiveHome()
            bridgePlaceHomeCursor()
            return true
        }
        val session = homeLogicalSession
        val ready=session?.takeIf(::homeLogicalOwner) ?: controller.currentTab.value?.let { tab ->
            val engine=tab.takeIf{owned&&it.isWebEngineCreated}?.webEngine as? com.phlox.tvwebbrowser.webengine.webview.WebViewWebEngine
            engine?.let { HomeLogicalSession(tab,tab.url,tab.bridgeAdaptiveCommittedEpoch,it) }?.takeIf(::homeLogicalOwner)
        }
        if(action==5&&owned){
            if(event.action==KeyEvent.ACTION_DOWN&&event.repeatCount==0){
                if(ready!=null&&homeOkInFlight==null&&homeGeometryProbeAction!=5){
                    // Capture the currently displayed logical target, or only the initial
                    // unique search when no direction is queued. No action replay on repeats.
                    val target=if(session==ready)homeGeometryTargetId else 0
                    if(target>0||homeGeometryQueued==null&&homeInitialQueuedDirection==null)
                        homeOkDown=HomeOk(ready,BridgeHomeGeometry.PendingOk(target))
                }
            }else if(event.action==KeyEvent.ACTION_UP){
                val pressed=homeOkDown;homeOkDown=null
                if(pressed!=null&&pressed.owner==ready&&homeOkPending==null&&homeOkInFlight==null){
                    homeOkPending=pressed
                    if(session!=null&&homeLogicalVisible&&!homeLogicalPending&&homeLogicalEligible(session))drainHomeOk(session)
                    else if(!homeLogicalPending){
                        bridgeHomeCursorGate.rearmActiveHome()
                        bridgePlaceHomeCursor()
                    }
                }
            }
            return true
        }
        if (session == null || !homeLogicalEligible(session) || !homeLogicalVisible || !session.engine.hasHomeLogicalFocus()) {
            if (!owned) { clearHomeLogicalFocus(); return false }
            // Never activate the pixel cursor on owned Home.
            if (event.action == KeyEvent.ACTION_DOWN && action < 5 && event.repeatCount == 0) {
                discardHomeOk()
                homeInitialQueuedDirection = action
                if (!homeLogicalPending) {
                    clearHomeLogicalFocus()
                    if (!bridgeHomeCursorGate.waiting()) bridgeHomeCursorGate.rearmActiveHome()
                    bridgePlaceHomeCursor()
                }
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            if(homeOkInFlight==null)homeOkPending=null
            moveHomeGeometry(session, action)
        }
        return true
    }''')
    # The retained global-focus registration needs a matching native listener.
    # Only retry the existing gate when the current resident engine gains focus.
    s=once(s,'    private val bridgeHomeWindowFocus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->',
        '''    private val bridgeHomePageFocus = ViewTreeObserver.OnGlobalFocusChangeListener { _, next ->
        if (next != null && bridgeHomeCursorGate.waiting()) {
            val tab = controller.currentTab.value
            val view = tab?.takeIf { it.isWebEngineCreated }?.webEngine?.getView()
            if (view?.hasFocus() == true) {
                vb.root.post {
                    if (controller.currentTab.value === tab && view.hasFocus() && bridgeHomeCursorGate.waiting())
                        bridgePlaceHomeCursor()
                }
            }
        }
    }
    private val bridgeHomeWindowFocus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->''')
    s=once(s,'        if (focused && bridgeHomeCursorGate.waiting()) bridgePlaceHomeCursor()','''        if (!focused) {
            clearHomeLogicalFocus(preserveForChrome=true)
            bridgeHomeCursorGate.rearmActiveHome()
        } else {
            maybeRestoreHomeIme("window_focus")
            if (bridgeHomeCursorGate.waiting()) bridgePlaceHomeCursor()
        }''')
    s=once(s,'        if (!bridgeHomeCursorGate.waiting()) return\n        val tab = controller.currentTab.value ?: return','''        updateOwnedHomePointerPolicy()
        homeLogicalSession?.let {
            if (!homeLogicalEligible(it)) {
                val retry = homeImeRestoreOwner === it && homeLogicalOwner(it) && homeImeRestoreAttempt < 2
                clearHomeLogicalFocus(preserveForChrome=isPageCovered())
                if (retry) bridgeHomeCursorGate.rearmActiveHome()
                else if (homeImeRestoreOwner === it) resetHomeImeRestore()
            }
        }
        if (!bridgeHomeCursorGate.waiting()) return
        val tab = controller.currentTab.value ?: return''')
    s=once(s,'''        val session = HomeLogicalSession(tab,url,epoch,engine)
        if (!homeLogicalEligible(session)) {
            bridgeHomeCursorGate.rearmActiveHome()
            return
        }
        clearHomeLogicalFocus()
        homeLogicalSession = session
        requestHomeLogicalFocus(session,0)
''','''        val restoring = homeImeRestoreOwner?.takeIf { homeLogicalOwner(it) }
        val session = restoring ?: HomeLogicalSession(tab,url,epoch,engine)
        if (!view.hasFocus()&&!homeImeVisible()&&BridgeRuntime.readerAllowed(activity))view.requestFocus()
        if (!homeLogicalEligible(session)) {
            bridgeHomeCursorGate.rearmActiveHome()
            scheduleHomeReadyRetry(session)
            return
        }
        clearHomeLogicalFocus(preserveOk=homeOkPending?.owner==session||homeOkDown?.owner==session)
        homeLogicalSession = session
        val resume=homeChromeReturnOwner
        if(restoring==null && resume!=null&&homeLogicalOwner(resume))
            homeGeometryTargetId=homeChromeReturnTarget
        homeChromeReturnOwner=null;homeChromeReturnTarget=0
        if (restoring != null) homeImeRestoreAttempt++
        requestHomeLogicalFocus(session,if(restoring!=null)11 else 0)
''')
    s=once(s,'        bridgeHomeCursorGate.rearmActiveHome()\n        hideMenuOverlay()','''        clearHomeLogicalFocus()
        bridgeHomeCursorGate.rearmActiveHome()
        hideMenuOverlay()''')
    s=once(s,'                bridgeHomeCursorGate.cancel()\n                if (vb.rlRoot.viewTreeObserver.isAlive)','''                clearHomeLogicalFocus()
                homeImeReturn.clear()
                resetHomeImeRestore()
                homePolicyEngine?.setHomeLogicalOwnerActive(false)
                homePolicyEngine = null
                homePolicyTab = null
                homePolicyEpoch = null
                homeInitialQueuedDirection = null
                androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(vb.root, null)
                bridgeHomeCursorGate.cancel()
                if (vb.rlRoot.viewTreeObserver.isAlive)''')
    s=once(s,'                    vb.rlRoot.viewTreeObserver.removeOnWindowFocusChangeListener(bridgeHomeWindowFocus)','''                    vb.rlRoot.viewTreeObserver.removeOnWindowFocusChangeListener(bridgeHomeWindowFocus)
                if(vb.rlRoot.viewTreeObserver.isAlive)vb.rlRoot.viewTreeObserver.removeOnGlobalFocusChangeListener(bridgeHomePageFocus)''')
    # One standard IME visibility event, no drawing polling or keyboard focus changes.
    s=once(s,'        vb.rlRoot.viewTreeObserver.addOnWindowFocusChangeListener(bridgeHomeWindowFocus)', '''        vb.rlRoot.viewTreeObserver.addOnWindowFocusChangeListener(bridgeHomeWindowFocus)
        vb.rlRoot.viewTreeObserver.addOnGlobalFocusChangeListener(bridgeHomePageFocus)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(vb.root) { view, insets ->
            val visible = insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())
            maybeRestoreHomeIme("insets", visible = visible)
            androidx.core.view.ViewCompat.onApplyWindowInsets(view, insets)
        }
        androidx.core.view.ViewCompat.requestApplyInsets(vb.root)''')
    s=once(s,'vb.flWebViewContainer.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->',
        'vb.flWebViewContainer.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->')
    s=once(s,'            if (bridgeHomeCursorGate.waiting()) vb.root.post { bridgePlaceHomeCursor() }', '''            if (bottom-top != oldBottom-oldTop || right-left != oldRight-oldLeft) {
                val session=homeLogicalSession
                if(session!=null&&homeLogicalOwner(session)){
                    homeGeometry=null
                    homeGeometryViewport=null
                    homeLogicalVisible=false
                    homeLogicalPending=false
                    homeLogicalRequestGeneration++
                    // IME layout races must never turn the restoration into a
                    // generic refresh that loses the first queued D-pad arrow.
                    if(homeImeRestoreOwner===session){
                        homeGeometryTargetId=0
                        bridgeHomeCursorGate.rearmActiveHome()
                    }else if(homeLogicalEligible(session))requestHomeLogicalFocus(session,8)
                    else bridgeHomeCursorGate.rearmActiveHome()
                }
            }
            maybeRestoreHomeIme("layout")
            if (bridgeHomeCursorGate.waiting()) vb.root.post { bridgePlaceHomeCursor() }''')
    s=once(s,'    private fun focusPage() {\n        controller.currentTab.value?.webEngine?.getView()?.requestFocus()','''    private fun focusPage() {
        controller.currentTab.value?.webEngine?.getView()?.requestFocus()
        if(bridgeHomeCursorGate.waiting()&&!isPageCovered())bridgePlaceHomeCursor()''')
    # Transfer focus before thumbnail capture or menu animation.
    s=once(s,'    private fun showMenuOverlay(onShown: (() -> Unit)? = null) {','''    private fun showMenuOverlay(onShown: (() -> Unit)? = null) {
        if (homeLogicalSession != null) {
            clearHomeLogicalFocus(preserveForChrome = true)
            bridgeHomeCursorGate.rearmActiveHome()
        }''')
    # Existing overlay transitions synchronously remove the logical highlight.
    s=once(s,'    private fun updatePageCovered() = pageVideoHint.setBlocked(isPageCovered() || bridgeDrawer?.opened == true || bridgeDrawerOffered)','''    private fun updatePageCovered() {
        val covered = isPageCovered() || bridgeDrawer?.opened == true || bridgeDrawerOffered
        if (covered && homeLogicalSession != null) {
            clearHomeLogicalFocus(preserveForChrome=true)
            bridgeHomeCursorGate.rearmActiveHome()
        }
        pageVideoHint.setBlocked(covered)
    }''')
    return s

def shell_interface(s):
    return once(s,'    fun bridgeReaderReady(): Boolean = true','''    fun bridgeHomeImeDismissRequested() {}
    fun bridgeHomeHandleBack(): Boolean = false
    fun bridgeReaderReady(): Boolean = true''')

def activity(s):
    s=once(s,'            if (!hideSoftwareKeyboardIfVisible()) {\n                screenBackDispatcher.onBackPressed()',
        '            if (!hideSoftwareKeyboardIfVisible() && !shell.bridgeHomeHandleBack()) {\n                screenBackDispatcher.onBackPressed()')
    s=once(s,'        window.callback = object : Window.Callback by localCallback {','''        window.callback = object : Window.Callback by localCallback {
            private var homeBackHeld=false''')
    s=once(s,'                backNavigationEventsAdapter.dispatchKeyEvent(event)','''                if(event.keyCode==KeyEvent.KEYCODE_BACK||event.keyCode==KeyEvent.KEYCODE_ESCAPE||event.keyCode==KeyEvent.KEYCODE_BUTTON_B){
                    if(event.action==KeyEvent.ACTION_DOWN&&event.repeatCount==0&&!isSoftwareKeyboardVisible()&&shell.bridgeHomeHandleBack())homeBackHeld=true
                    if(homeBackHeld){
                        if(event.action==KeyEvent.ACTION_UP)homeBackHeld=false
                        return true
                    }
                }
                backNavigationEventsAdapter.dispatchKeyEvent(event)''')
    return once(s,'        imm.hideSoftInputFromWindow(view.windowToken, 0)\n        return true','''        imm.hideSoftInputFromWindow(view.windowToken, 0)
        shell.bridgeHomeImeDismissRequested()
        return true''')

def apply(root,here=None):
    root=Path(root)
    here=Path(here) if here else Path(__file__).parent
    base=root/'app/src/main/java/com/phlox/tvwebbrowser'
    paths=[(root/'app/common/src/main/java/com/phlox/tvwebbrowser/widgets/cursor/CursorLayout.kt',cursor),
        (root/'app/common/src/main/java/com/phlox/tvwebbrowser/widgets/cursor/CursorDrawerDelegate.kt',delegate),
        (base/'webengine/webview/WebViewWebEngine.kt',engine),(base/'activity/main/TvShell.kt',shell),
        (base/'activity/main/BridgeHomeCursorGate.kt',gate),
        (base/'activity/main/BrowserShell.kt',shell_interface),
        (base/'activity/main/MainActivity.kt',activity),
        (root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeHomeCursorGateTest.kt',gate_test)]
    for p,f in paths:
        p.write_text(f(p.read_text()))
    (root/'app/src/main/assets/tvbridge/home_focus.js').write_text((here/'home_focus.js').read_text())
    (base/'activity/main/BridgeHomeGeometry.kt').write_text((here/'BridgeHomeGeometry.kt').read_text())
    (root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeHomeGeometryTest.kt').write_text(
        (here/'BridgeHomeGeometryTest.kt').read_text())
    (base/'activity/main/BridgeOwnedHomePreference.kt').write_text((here/'BridgeOwnedHomePreference.kt').read_text())
    (root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeOwnedHomePreferenceTest.kt').write_text(
        (here/'BridgeOwnedHomePreferenceTest.kt').read_text())
