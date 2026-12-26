"""Owned generated document operations: allow harmless browser chrome, not protected UI."""
from pathlib import Path

def once(s,a,b):
    assert s.count(a)==1,(a[:90],s.count(a))
    return s.replace(a,b,1)

def main(s):
    s=once(s,'''    private fun executeGeneratedBridge(step: org.json.JSONObject, standalone: Boolean): org.json.JSONObject {
        bridgeAfterAck = null
        val tab = controller.currentTab.value
        val denial = bridgeProtocol15ReaderDenial(tab)
        return BridgeGeneratedCommands.execute(this@MainActivity, step.optString("action"),''','''    private suspend fun executeGeneratedBridge(step: org.json.JSONObject, standalone: Boolean): org.json.JSONObject {
        bridgeAfterAck = null
        val tab = controller.currentTab.value
        val action = step.optString("action")
        val originalUrl = tab?.url
        // Metadata and exact user-owned authored HTML are native store reads, not DOM input.
        // The existing capture gate recognizes harmless toolbar without exposing protected UI.
        var denial = bridgeProtocol15ReaderDenial(tab, harmlessChrome = true)
        if (denial == null && action == "generated.replace" && standalone) {
            val ready = kotlinx.coroutines.withTimeoutOrNull(1200L) {
                var state = shell.bridgePreparePageInput()
                while (state == "closing") {
                    kotlinx.coroutines.delay(25)
                    if (controller.currentTab.value !== tab || tab?.url != originalUrl ||
                        !BridgeRuntime.readerAllowed(this@MainActivity)) return@withTimeoutOrNull false
                    state = shell.bridgePreparePageInput()
                }
                state == "ready"
            } == true
            denial = if (controller.currentTab.value !== tab || tab?.url != originalUrl) "page_changed"
                else if (!ready) "browser_overlay_blocks_input"
                else bridgeProtocol15ReaderDenial(tab)
        }
        return BridgeGeneratedCommands.execute(this@MainActivity, action,''')
    s=once(s,'    private fun bridgeProtocol15ReaderDenial(tab: com.phlox.tvwebbrowser.model.BrowserTab?): String? = when {',
        '''    private fun bridgeProtocol15ReaderDenial(tab: com.phlox.tvwebbrowser.model.BrowserTab?,
        harmlessChrome: Boolean = false): String? = when {''')
    s=once(s,'        shell.takesDpad() || !shell.bridgeReaderReady() -> "browser_overlay_blocks_input"',
        '''        shell.takesDpad() || !(if (harmlessChrome) shell.bridgeCaptureReady() else shell.bridgeReaderReady()) ->
            "browser_overlay_blocks_input"''')
    return s

def apply(root,here=None):
    p=Path(root)/'app/src/main/java/com/phlox/tvwebbrowser/activity/main/MainActivity.kt'
    p.write_text(main(p.read_text()))
