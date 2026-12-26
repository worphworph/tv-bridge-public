"""Source-only overlay for read-only browser window and sanitized DOM observation.
Call these transforms where apply_patch.py consumes the corresponding strings.
"""
from pathlib import Path

def _once(s, old, new):
    if s.count(old) != 1:
        raise ValueError("safe observation anchor missing/ambiguous: " + old[:100])
    return s.replace(old, new)

def actions(s):
    # The standalone wrapper routes these actions before this method is entered.
    # Never inject them into the legacy coroutine; Android 11 ART has crashed there.
    method = (Path(__file__).parent / 'BridgeSafeObservationActions.inc.kt').read_text()
    return _once(s, '    private suspend fun executeBridgeLegacy(command: org.json.JSONObject): org.json.JSONObject {',
                 method + '\n    private suspend fun executeBridgeLegacy(command: org.json.JSONObject): org.json.JSONObject {')

def shell_interface(s):
    return _once(s, '    fun bridgeReaderReady(): Boolean = true', '    fun bridgeReaderReady(): Boolean = true\n    fun bridgeCaptureReady(): Boolean = false')

def page_tools(s):
    return _once(s, '    override fun bridgeReaderReady(): Boolean =', '''    /** Capture may include harmless native chrome, never protected menus, editors or playback. */
    override fun bridgeCaptureReady(): Boolean =
        activity.hasWindowFocus() && !policy.kids && !fullscreen && !takesDpad() &&
            !menuOverlayClosing && !vb.vActionBar.isEditingAddress() && bridgeDrawer?.opened != true &&
            listOf(vb.vFindBar, vb.vSitePanel, vb.vTabMenu, vb.vPopupMenu,
                vb.vBookmarksPanel, vb.vDownloadsPanel, vb.vVideosPanel, vb.vDownloadsScreen,
                vb.vHistoryScreen, vb.vSendScreen, vb.vSettingsScreen, vb.vPlayerScreen,
                vb.vVideoChoice, vb.vCursorMenu, vb.progressBarGeneric).none { it.isVisible }

    override fun bridgeReaderReady(): Boolean =''')

def document(s):
    helper = (Path(__file__).parent / 'BridgeSafeObservation.js').read_text()
    s = _once(s, '    function act(req){', helper + '\n    function act(req){')
    return _once(s, '        if(req.action==="theme_color")return themeColor();',
        '        if(req.action==="safe_capture")return safeCapture();\n        if(req.action==="safe_dom")return safeDom(req);\n        if(req.action==="theme_color")return themeColor();')
