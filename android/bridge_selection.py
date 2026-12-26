"""Local precise selection cursor + explicit selection context. Apply after existing cursor/page tools."""
from pathlib import Path
HERE=Path(__file__).parent
def once(s,a,b):
    if s.count(a)!=1: raise ValueError("selection anchor missing/ambiguous: "+a[:100])
    return s.replace(a,b)

def renderer(s):
    return once(s,'    private companion object {','''    private val selectionPath = android.graphics.Path()
    /** Small non-animated arrow; tip is exactly the synthetic mouse point. */
    fun drawSelection(canvas: Canvas, position: PointF) {
        val x = position.x
        val y = position.y
        val d = density
        selectionPath.reset()
        selectionPath.moveTo(x, y)
        selectionPath.lineTo(x + 3f*d, y + 13f*d)
        selectionPath.lineTo(x + 6f*d, y + 9f*d)
        selectionPath.lineTo(x + 10f*d, y + 9f*d)
        selectionPath.close()
        paint.style = Paint.Style.FILL
        paint.color = 0xfff5f8ff.toInt()
        canvas.drawPath(selectionPath, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d
        paint.color = 0xff24364a.toInt()
        canvas.drawPath(selectionPath, paint)
    }

    private companion object {''')

def cursor(s):
    s=once(s,'    private var bridgeSelectionDrag = false','''    private var bridgeSelectionDrag = false
    private var bridgeSelectionCopyEnabled = false

    fun bridgeSelectionInProgress(): Boolean = bridgeSelectionArmed || bridgeSelectionDrag''')
    s=once(s,'    fun bridgeArmSelection(): Boolean {','    fun bridgeArmSelection(enableCopy: Boolean = false): Boolean {')
    s=once(s,'        bridgeSelectionArmed = true\n        animateAppearing()', '        bridgeSelectionArmed = true\n        bridgeSelectionCopyEnabled = enableCopy\n        callback?.onGrabModeChanged(true)\n        animateAppearing()')
    s=once(s,'        fun onLongPress(x: Int, y: Int)','''        fun onLongPress(x: Int, y: Int)
        fun onSelectionFinished(x: Int, y: Int) {}''')
    s=once(s,'        bridgeFinishSelection()\n        cursorDirection.set(0f, 0f)','''        val wasArmed = bridgeSelectionArmed
        bridgeFinishSelection()
        if (wasArmed) callback?.onGrabModeChanged(false)
        cursorDirection.set(0f, 0f)''')
    s=once(s,'        if (bridgeSelectionArmed) { bridgeSelectionArmed = false; return }','        if (bridgeSelectionArmed) { cancelActiveGestures(); return }')
    s=once(s,'    private fun bridgeFinishSelection() {\n        bridgeSelectionArmed = false','''    private fun bridgeFinishSelection() {
        bridgeSelectionArmed = false
        bridgeSelectionCopyEnabled = false''')
    s=once(s,'        get() = !hidden && (grabMode || !isCursorDisappear)','        get() = !hidden && (bridgeSelectionArmed || grabMode || !isCursorDisappear)')
    s=once(s,'        if (drawsCursor) {\n            val grab = when {','''        if (drawsCursor) {
            if (bridgeSelectionArmed || bridgeSelectionDrag) {
                renderer.drawSelection(canvas, cursorPosition)
                return
            }
            val grab = when {''')
    s=once(s,'                        // the key only leaves the grab mode, the page does not get it\n                        exitGrabMode()','''                        // Only this explicit final OK may copy a selection.
                        exitGrabMode(finalizeSelection = true)''')
    s=once(s,'    fun exitGrabMode() {','    fun exitGrabMode(finalizeSelection: Boolean = false) {')
    s=once(s,'        endPress(cancel = pressPending || moved < touchSlop)\n        grabMode = false\n        bridgeFinishSelection()','''        val shouldCopy = finalizeSelection && bridgeSelectionCopyEnabled &&
            bridgeSelectionDrag && !pressPending && moved >= touchSlop
        endPress(cancel = pressPending || moved < touchSlop)
        grabMode = false
        bridgeFinishSelection()
        if (shouldCopy) callback?.onSelectionFinished(cursorPosition.x.toInt(), cursorPosition.y.toInt())''')
    return s

def webview(s):
    return once(s,'    override fun onLongPress(x: Int, y: Int) {','''    override fun onSelectionFinished(x: Int, y: Int) {
        if (isolatedGenerated) return
        val view = webView ?: return
        val cursor = cursorLayout?.cursorDrawerDelegate ?: return
        if (!view.isAttachedToWindow || !tab.selected || tab.loading || !isVirtualCursorMode()) return
        callback?.onSelectionFinished(cursor, x, y)
    }

    override fun onLongPress(x: Int, y: Int) {''')

def gecko(s):
    return once(s,'    override fun onLongPress(x: Int, y: Int) {','''    override fun onSelectionFinished(x: Int, y: Int) {
        val view = webView ?: return
        if (!view.isAttachedToWindow || !tab.selected || tab.loading || !view.virtualCursorMode) return
        callback?.onSelectionFinished(view.cursorDrawerDelegate, x, y)
    }

    override fun onLongPress(x: Int, y: Int) {''')

def shell(s):
    s=once(s,'        val url = tab.url\n        val link = linkUri?.takeIf', '''        val url = tab.url
        if (cursorDrawer.bridgeSelectionInProgress()) return
        val link = linkUri?.takeIf''')
    s=once(s,'val armed = delegate?.bridgeArmSelection() == true','''val copyAllowed = !tab.incognito && !policy.kids && BridgeSafeObservation.publicUrl(url, false) && BridgeRuntime.readerAllowed(activity)
                        bridgeCopyGesture = null
                        val token=java.util.UUID.randomUUID().toString()
                        val epoch=tab.bridgeAdaptiveDocumentEpoch
                        val revision=tab.bridgeEngineRevision
                        val prepared=if(copyAllowed&&delegate!=null)tab.webEngine.bridgeDocument(org.json.JSONObject()
                            .put("action","selection_prepare_local").put("expected_url",url).put("copy_token",token)) else null
                        if(controller.currentTab.value!==tab||tab.url!=url||tab.bridgeAdaptiveDocumentEpoch!=epoch||tab.bridgeEngineRevision!=revision||
                            !activity.hasWindowFocus()||isPageUnderOverlay()||fullscreen||takesDpad())return@launch
                        val document=prepared?.optString("document_id").orEmpty()
                        val enableCopy=prepared?.optString("state")=="armed"&&document.matches(Regex("[a-f0-9]{32}"))
                        if(enableCopy)bridgeCopyGesture=BridgeCopyGesture(tab,url,epoch,revision,token,document)
                        val armed = delegate?.bridgeArmSelection(enableCopy = enableCopy) == true
                        if(!armed)bridgeCopyGesture=null''')
    s=once(s,'bridgePickerNotice(if (armed) "Wskaż początek tekstu i naciśnij OK. Przesuń kursor, OK zakończy."',
        'bridgePickerNotice(if (armed) (if (enableCopy) activity.getString(R.string.bridge_selection_copy_hint) else if(copyAllowed) "Zaznaczanie dostępne, kopiowanie chwilowo niedostępne." else "Wskaż początek tekstu i naciśnij OK. Przesuń kursor, OK zakończy.")')
    return once(s,'    private var bridgeContextTab: BrowserTab? = null','''    private data class BridgeCopyGesture(val tab: BrowserTab,val url:String,val epoch:Long,val revision:Long,val token:String,val document:String)
    private var bridgeCopyGesture:BridgeCopyGesture?=null
    /** Only the final OK of an explicitly armed native drag can invoke this local clipboard path. */
    override fun onSelectionFinished(tab: BrowserTab, cursor: CursorDrawerDelegate, x: Int, y: Int) {
        val gesture=bridgeCopyGesture?:return
        bridgeCopyGesture=null
        val url = tab.url
        if(gesture.tab!==tab||gesture.url!=url||gesture.epoch!=tab.bridgeAdaptiveDocumentEpoch||gesture.revision!=tab.bridgeEngineRevision)return
        if (controller.currentTab.value !== tab || !tab.isWebEngineCreated || tab.incognito || policy.kids || !BridgeSafeObservation.publicUrl(url, false) ||
            !BridgeRuntime.readerAllowed(activity)) return
        val view = tab.webEngine.getView() ?: return
        if (view.width <= 0 || view.height <= 0) return
        val origin=IntArray(2).also { cursor.surface.getLocationOnScreen(it) }
        val viewOrigin=IntArray(2).also { view.getLocationOnScreen(it) }
        val fx = (x + origin[0] - viewOrigin[0]).toDouble() / view.width
        val fy = (y + origin[1] - viewOrigin[1]).toDouble() / view.height
        if (fx < 0.0 || fx >= 1.0 || fy < 0.0 || fy >= 1.0) return
        val documentEpoch = tab.bridgeAdaptiveDocumentEpoch
        val engineRevision = tab.bridgeEngineRevision
        fun valid() = controller.currentTab.value === tab && tab.isWebEngineCreated &&
            tab.bridgeAdaptiveDocumentEpoch == documentEpoch && tab.bridgeEngineRevision == engineRevision &&
            tab.url == url && !tab.loading && !tab.incognito && !policy.kids &&
            !activity.isDestroyed && !activity.isFinishing && tab.webEngine.getView() === view
        fun atPoint() = valid() && activity.hasWindowFocus() && !isPageUnderOverlay() &&
            !fullscreen && !takesDpad() && BridgeRuntime.readerAllowed(activity) &&
            tab.webEngine.virtualCursor?.getCursorDrawerDelegate() === cursor &&
            cursor.cursorPosition.x.toInt() == x && cursor.cursorPosition.y.toInt() == y &&
            IntArray(2).also { cursor.surface.getLocationOnScreen(it) }.contentEquals(origin) &&
            IntArray(2).also { view.getLocationOnScreen(it) }.contentEquals(viewOrigin) &&
            !cursor.bridgeSelectionInProgress()
        bridgeContextJob?.cancel()
        bridgeContextJob = lifecycleScope.launch {
            // Native mouse release is asynchronous within WebView/Gecko.
            // One bounded settle, then one actual range read; never poll.
            kotlinx.coroutines.delay(150L)
            if (!atPoint()) return@launch
            val result = tab.webEngine.bridgeDocument(org.json.JSONObject().put("action", "selection_at_local")
                .put("expected_url", url).put("expected_document_id",gesture.document).put("copy_token",gesture.token).put("x", fx).put("y", fy))
            if (!atPoint()) return@launch
            val selected = result.opt("text") as? String
            if (result.optString("state") != "selected" || selected.isNullOrBlank() || selected.length > 16384) {
                val notice=when {
                    selected!=null&&selected.length>16384||result.optString("reason")=="too_long" -> R.string.bridge_selection_too_long
                    result.optString("reason")=="scan_limit" -> R.string.bridge_selection_scan_limit
                    result.optString("reason") in setOf("blocked_selection","blocked_hit") -> R.string.bridge_selection_blocked
                    result.optString("reason") in setOf("gesture_expired","range_changed")||result.optString("error")=="page_changed" -> R.string.bridge_selection_changed
                    result.optString("reason")=="drag_endpoint_outside" -> R.string.bridge_selection_endpoint
                    result.has("error") -> R.string.bridge_selection_unavailable
                    else -> R.string.bridge_selection_no_text
                }
                bridgeLocalToast(activity.getString(notice), long = false)
                return@launch
            }
            val copied = runCatching {
                val clipboard = activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val clip=android.content.ClipData.newPlainText("TV Bridge selection",selected)
                if(android.os.Build.VERSION.SDK_INT>=24)clip.description.extras=android.os.PersistableBundle().apply {
                    putBoolean("com.worphworph.tvbridge.USER_SELECTED_TEXT",true)
                    putString("com.worphworph.tvbridge.COPY_ID",java.util.UUID.randomUUID().toString())
                }
                clipboard.setPrimaryClip(clip)
            }.isSuccess
            bridgeLocalToast(activity.getString(if (copied) R.string.copied_to_clipboard else R.string.bridge_selection_unavailable), long = false)
        }
    }

    private var bridgeContextTab: BrowserTab? = null''')

def document(s):
    s=once(s,'    function act(req){',(HERE/'BridgeSelection.js').read_text()+'\n    function act(req){')
    return once(s,'        if(req.action==="safe_capture")return safeCapture();','        if(req.action==="selection_prepare_local")return selectionPrepareLocal(req);\n        if(req.action==="selection_at_local")return selectionAtLocal(req);\n        if(req.action==="safe_capture")return safeCapture();')

def callbacks(s):
    return once(s,'    fun onContextMenu(\n        cursorDrawer: CursorDrawerDelegate,','''    fun onSelectionFinished(cursorDrawer: CursorDrawerDelegate, x: Int, y: Int) {}

    fun onContextMenu(
        cursorDrawer: CursorDrawerDelegate,''')

def ui_host(s):
    s=once(s,'        fun showContextMenu(\n            tab: BrowserTab, uiHost: EngineUiHost, cursorDrawer: CursorDrawerDelegate,','''        fun onSelectionFinished(tab: BrowserTab, cursor: CursorDrawerDelegate, x: Int, y: Int) {}
        fun showContextMenu(
            tab: BrowserTab, uiHost: EngineUiHost, cursorDrawer: CursorDrawerDelegate,''')
    return once(s,'    override fun onContextMenu(\n        cursorDrawer: CursorDrawerDelegate,','''    override fun onSelectionFinished(cursorDrawer: CursorDrawerDelegate, x: Int, y: Int) {
        val epoch = tab.bridgeAdaptiveDocumentEpoch
        val revision = tab.bridgeEngineRevision
        screen.tabsContainer.post {
            if (tab.selected && tab.bridgeAdaptiveDocumentEpoch == epoch && tab.bridgeEngineRevision == revision)
                screen.onSelectionFinished(tab,cursorDrawer,x,y)
        }
    }

    override fun onContextMenu(
        cursorDrawer: CursorDrawerDelegate,''')

def activity(s):
    return once(s,'        override fun showContextMenu(\n            tab: BrowserTab, uiHost: EngineUiHost, cursorDrawer: CursorDrawerDelegate,','''        override fun onSelectionFinished(tab: BrowserTab, cursor: CursorDrawerDelegate, x: Int, y: Int) {
            shell.onSelectionFinished(tab,cursor,x,y)
        }

        override fun showContextMenu(
            tab: BrowserTab, uiHost: EngineUiHost, cursorDrawer: CursorDrawerDelegate,''')

def browser_shell(s):
    return once(s,'    fun showContextMenu(\n        tab: BrowserTab, uiHost: EngineUiHost, cursorDrawer: CursorDrawerDelegate,','''    fun onSelectionFinished(tab: BrowserTab, cursor: CursorDrawerDelegate, x: Int, y: Int) {}

    fun showContextMenu(
        tab: BrowserTab, uiHost: EngineUiHost, cursorDrawer: CursorDrawerDelegate,''')

def apply(root, here):
    app=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser/widgets/cursor'
    for path, transform in (
        (common/'CursorDrawerDelegate.kt',cursor),(common/'CursorRenderer.kt',renderer),
        (root/'app/common/src/main/java/com/phlox/tvwebbrowser/webengine/WebEngineCallbacks.kt',callbacks),
        (app/'webengine/webview/WebViewWebEngine.kt',webview),
        (root/'app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/GeckoWebEngine.kt',gecko),
        (app/'activity/main/TabUiHost.kt',ui_host),(app/'activity/main/MainActivity.kt',activity),
        (app/'activity/main/BrowserShell.kt',browser_shell),(app/'activity/main/TvShell.kt',shell),
        (root/'app/gecko/src/main/assets/extensions/generic/content.js',document),
        (root/'app/src/main/assets/tvbridge/document.js',document)):
        path.write_text(transform(path.read_text()))
    for locale, hint, failure in (
        ("values","Point at the start and press OK. Move the arrow, then press OK to copy.","No copyable text selected"),
        ("values-pl","Wskaż początek i naciśnij OK. Przesuń strzałkę, następnie OK kopiuje.","Brak tekstu do skopiowania")):
        path=root/'app/src/main/res'/locale/'strings.xml'
        s=path.read_text()
        reasons=(
            {"too_long":"Zaznaczenie przekracza limit 16 384 znaków lub 24 KB. Zaznacz krótszy fragment.",
             "scan_limit":"Zaznaczony obszar jest zbyt złożony. Zaznacz mniejszy fragment.",
             "blocked":"Zaznaczenie obejmuje niedostępny lub chroniony tekst.",
             "changed":"Zaznaczenie zmieniło się. Zaznacz ponownie.",
             "endpoint":"Kursor nie kończy zaznaczonego obszaru.","unavailable":"Kopiowanie chwilowo niedostępne."}
            if locale=="values-pl" else
            {"too_long":"Selection exceeds 16,384 characters or 24 KB. Select a shorter part.",
             "scan_limit":"Selection is too complex. Select a smaller part.","blocked":"Selection includes unavailable or protected text.",
             "changed":"Selection changed. Select again.","endpoint":"The pointer is outside the selected area.",
             "unavailable":"Copy is temporarily unavailable."})
        extra=''.join(f'    <string name="bridge_selection_{key}">{value}</string>\n' for key,value in reasons.items())
        path.write_text(once(s,'</resources>',f'    <string name="bridge_selection_copy_hint">{hint}</string>\n    <string name="bridge_selection_no_text">{failure}</string>\n'+extra+'</resources>'))
