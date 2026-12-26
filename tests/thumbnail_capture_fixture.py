"""Synthetic capture overlay anchors; exact real upstream independently checked."""
from pathlib import Path
ANCHORS = [('src', 'browser/BrowserController.kt', ['        val tabsContainer: ViewGroup']),
 ('src',
  'activity/main/MainActivity.kt',
  ['        override fun createTabView(tab: BrowserTab): View? = createWebView(tab)']),
 ('src',
  'activity/main/TvShell.kt',
  ['    private fun isPageCovered(): Boolean = fullscreen ||',
   '        val pageShown = vb.flWebViewContainer.isVisible\n'
   '        menuOverlayCapture = lifecycleScope.launch {',
   '            if (currentTab.isWebEngineCreated) {\n'
   '                currentTab.webEngine.renderThumbnail(currentTab.thumbnail, onScreen = pageShown)\n'
   '                    ?.let { currentTab.updateThumbnail(it) }\n'
   '            }',
   '            menuOverlayCapture = null\n'
   '            revealMenuOverlay(onShown)\n'
   '        }\n'
   '    }']),
 ('src',
  'webengine/webview/WebViewWebEngine.kt',
  ['        val view = webView ?: return null\n'
   '        //A software draw waits for the renderer of the page, blocking the main thread while its '
   'scripts run\n'
   '        //(ANRs): the thumbnail is taken only once the renderer has drawn the state of the page, '
   'else the old one stays\n'
   '        if (!view.isAttachedToWindow || !view.isShown) return null\n'
   '        withTimeoutOrNull(THUMBNAIL_RENDERER_TIMEOUT_MS) { '
   'WebViewScreenCapture.awaitVisualState(view) } ?: return null\n'
   '        if (webView !== view || !view.isAttachedToWindow) return null\n'
   '        //WebView draws a page it showed again at once (going back to it while another page loads) '
   'squashed in\n'
   '        //software until it loads again, while the screen shows it right\n'
   '        if (onScreen) {\n'
   '            val window = callback?.getActivity()?.window\n'
   '            if (window != null) {\n'
   '                WebViewScreenCapture.capture(view, cursorLayout, window, bitmap)?.let { return it '
   '}\n'
   '            }\n'
   '            if (webView !== view) return null\n'
   '        }\n'
   '        return view.renderThumbnail(bitmap)']),
 ('src',
  'webengine/webview/WebViewScreenCapture.kt',
  ['        val target = bitmap?.takeIf { it.isMutable && it.config != Bitmap.Config.HARDWARE }\n'
   '            ?: try {\n'
   '                createBitmap(view.width, view.height, Bitmap.Config.RGB_565)\n'
   '            } catch (e: Throwable) {\n'
   '                Log.e(TAG, "no bitmap for the thumbnail", e)\n'
   '                return null\n'
   '            }']),
 ('src',
  'webengine/webview/WebViewEx.kt',
  ['        var thumbnail = bitmap\n'
   '        if (thumbnail == null) {\n'
   '            try {\n'
   '                thumbnail = createBitmap(width, height, Bitmap.Config.RGB_565)\n'
   '            } catch (e: Throwable) {\n'
   '                e.printStackTrace()\n'
   '            }\n'
   '        }\n'
   '        if (thumbnail == null) {\n'
   '            return null\n'
   '        }']),
 ('gecko',
  'webengine/gecko/GeckoViewEx.kt',
  ['        var thumbnail = bitmap\n'
   '        if (thumbnail == null) {\n'
   '            try {\n'
   '                thumbnail = Bitmap.createBitmap(width / 2, height / 2, Bitmap.Config.ARGB_8888)\n'
   '            } catch (e: Throwable) {\n'
   '                e.printStackTrace()\n'
   '                try {\n'
   '                    thumbnail = Bitmap.createBitmap(width / 4, height / 4, '
   'Bitmap.Config.ARGB_8888)\n'
   '                } catch (e: OutOfMemoryError) {\n'
   '                    e.printStackTrace()\n'
   '                }\n'
   '            }\n'
   '        }\n'
   '        if (thumbnail == null) {\n'
   '            return null\n'
   '        }',
   '        return withTimeoutOrNull(SCREENSHOT_TIMEOUT_MS) { capture(screenshotBuilder, target) }'])]
def augment(root):
    bases={'src':root/'app/src/main/java/com/phlox/tvwebbrowser',
           'gecko':root/'app/gecko/src/main/java/com/phlox/tvwebbrowser'}
    for base, name, snippets in ANCHORS:
        p=bases[base]/name
        p.parent.mkdir(parents=True,exist_ok=True)
        text=p.read_text() if p.exists() else ''
        for snippet in snippets:
            if snippet not in text:text+='\n'+snippet+'\n'
        p.write_text(text)
def verify(root):
    p=root/'app/src/main/java/com/phlox/tvwebbrowser'
    ctrl=(p/'browser/BrowserController.kt').read_text()
    shell=(p/'activity/main/TvShell.kt').read_text()
    engine=(p/'webengine/webview/WebViewWebEngine.kt').read_text()
    cap=(p/'webengine/webview/WebViewScreenCapture.kt').read_text()
    assert 'thumbnailCaptureOnScreen()' in ctrl
    assert 'menuOverlayCapture = lifecycleScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY)' in shell
    assert 'revealMenuOverlay(onShown)\n        }\n        menuOverlayCapture?.start()' in shell
    assert 'hasCurrentProfileThumbnail(thumbnailProfile)' in shell and 'controller.saveThumbnail(currentTab)' in shell
    assert 'BridgeThumbnailBitmap.useful(image)' in engine
    assert '.create(view.width, view.height, profile)' in cap
