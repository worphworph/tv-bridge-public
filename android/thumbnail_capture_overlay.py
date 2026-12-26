"""Use actual small fresh native previews; do not overwrite last usable image on a failed capture."""
def apply(root,here):
    src=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    gecko=root/'app/gecko/src/main/java/com/phlox/tvwebbrowser'
    test=root/'app/src/test/java/com/phlox/tvwebbrowser'
    def edit(path,replacements):
        s=path.read_text()
        for old,new in replacements:
            if s.count(old)!=1:raise RuntimeError((str(path),old[:100],s.count(old)))
            s=s.replace(old,new,1)
        path.write_text(s)
    edit(src/'browser/BrowserController.kt',[
        ('        val tabsContainer: ViewGroup',
         '''        val tabsContainer: ViewGroup
        /** true = native screen capture, false = legacy phone path, null = screen covered. */
        fun thumbnailCaptureOnScreen(): Boolean? = false'''),
    ])
    edit(src/'activity/main/MainActivity.kt',[
        ('        override fun createTabView(tab: BrowserTab): View? = createWebView(tab)',
         '''        override fun createTabView(tab: BrowserTab): View? = createWebView(tab)

        override fun thumbnailCaptureOnScreen(): Boolean? {
            val tv = shell as? TvShell ?: return false
            return if (tv.canCaptureOnScreenThumbnail()) true else null
        }'''),
    ])
    edit(src/'activity/main/TvShell.kt',[
        ('    private fun isPageCovered(): Boolean = fullscreen ||',
         '''    internal fun canCaptureOnScreenThumbnail(): Boolean =
        vb.flWebViewContainer.isVisible && !isPageCovered() &&
            bridgeDrawer?.opened != true && !bridgeDrawerOffered && !menuOverlayClosing

    private fun isPageCovered(): Boolean = fullscreen ||'''),
        ('        val pageShown = vb.flWebViewContainer.isVisible\n        menuOverlayCapture = lifecycleScope.launch {',
         '''        val pageShown = vb.flWebViewContainer.isVisible
        // A valid same-document preview already exists. Do not hold the
        // remote-key response waiting on a second renderer screenshot.
        if (!controller.canCaptureThumbnail(currentTab) || currentTab.hasCurrentDocumentThumbnail() || currentTab.loading ||
            currentTab.bridgeAdaptiveCommittedEpoch != currentTab.bridgeAdaptiveDocumentEpoch ||
            currentTab.pageUrl != currentTab.url) {
            revealMenuOverlay(onShown)
            return
        }
        val captureUrl = currentTab.pageUrl ?: currentTab.url
        val captureEpoch = currentTab.bridgeAdaptiveDocumentEpoch
        // Store the job before it can complete inline on Main.immediate.
        menuOverlayCapture = lifecycleScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {'''),
        ('''            if (currentTab.isWebEngineCreated) {
                currentTab.webEngine.renderThumbnail(currentTab.thumbnail, onScreen = pageShown)
                    ?.let { currentTab.updateThumbnail(it) }
            }''',
         '''            if (currentTab.isWebEngineCreated && pageShown) {
                val image = currentTab.webEngine.renderThumbnail(null, onScreen = true)
                if (image != null && controller.currentTab.value === currentTab &&
                    (currentTab.pageUrl ?: currentTab.url) == captureUrl &&
                    currentTab.bridgeAdaptiveDocumentEpoch == captureEpoch &&
                    controller.canCaptureThumbnail(currentTab) &&
                    currentTab.canReplaceThumbnail(image, captureUrl, captureEpoch)) {
                    currentTab.updateThumbnail(image)
                    controller.saveThumbnail(currentTab)
                } else if (image != null) image.recycle()
            }'''),
        ('''            menuOverlayCapture = null
            revealMenuOverlay(onShown)
        }
    }''',
         '''            menuOverlayCapture = null
            revealMenuOverlay(onShown)
        }
        menuOverlayCapture?.start()
    }'''),
    ])
    edit(src/'webengine/webview/WebViewWebEngine.kt',[
        ('''        val view = webView ?: return null
        //A software draw waits for the renderer of the page, blocking the main thread while its scripts run
        //(ANRs): the thumbnail is taken only once the renderer has drawn the state of the page, else the old one stays
        if (!view.isAttachedToWindow || !view.isShown) return null
        withTimeoutOrNull(THUMBNAIL_RENDERER_TIMEOUT_MS) { WebViewScreenCapture.awaitVisualState(view) } ?: return null
        if (webView !== view || !view.isAttachedToWindow) return null
        //WebView draws a page it showed again at once (going back to it while another page loads) squashed in
        //software until it loads again, while the screen shows it right
        if (onScreen) {
            val window = callback?.getActivity()?.window
            if (window != null) {
                WebViewScreenCapture.capture(view, cursorLayout, window, bitmap)?.let { return it }
            }
            if (webView !== view) return null
        }
        return view.renderThumbnail(bitmap)''',
         '''        val view = webView ?: return null
        val capturedUrl = url
        if (!view.isAttachedToWindow || !view.isShown) return null
        withTimeoutOrNull(THUMBNAIL_RENDERER_TIMEOUT_MS) { WebViewScreenCapture.awaitVisualState(view) } ?: return null
        if (webView !== view || !view.isAttachedToWindow || url != capturedUrl) return null
        val image = if (onScreen) {
            // PixelCopy scales to a new small native bitmap, so a failed
            // read never damages a previous preview and never blocks on software draw.
            val window = callback?.getActivity()?.window ?: return null
            withTimeoutOrNull(THUMBNAIL_RENDERER_TIMEOUT_MS) {
                WebViewScreenCapture.capture(view, cursorLayout, window, null)
            }
        } else view.renderThumbnail(null)
        if (image == null || webView !== view || url != capturedUrl ||
            !com.phlox.tvwebbrowser.webengine.BridgeThumbnailBitmap.useful(image)) return null
        return image'''),
    ])
    edit(src/'webengine/webview/WebViewScreenCapture.kt',[
        ('''        val target = bitmap?.takeIf { it.isMutable && it.config != Bitmap.Config.HARDWARE }
            ?: try {
                createBitmap(view.width, view.height, Bitmap.Config.RGB_565)
            } catch (e: Throwable) {
                Log.e(TAG, "no bitmap for the thumbnail", e)
                return null
            }''',
         '''        val target = com.phlox.tvwebbrowser.webengine.BridgeThumbnailBitmap
            .create(view.width, view.height, Bitmap.Config.ARGB_8888) ?: return null'''),
    ])
    edit(src/'webengine/webview/WebViewEx.kt',[
        ('''        var thumbnail = bitmap
        if (thumbnail == null) {
            try {
                thumbnail = createBitmap(width, height, Bitmap.Config.RGB_565)
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
        if (thumbnail == null) {
            return null
        }''',
         '''        val thumbnail = com.phlox.tvwebbrowser.webengine.BridgeThumbnailBitmap
            .create(width, height, Bitmap.Config.ARGB_8888) ?: return null'''),
    ])
    edit(gecko/'webengine/gecko/GeckoViewEx.kt',[
        ('''        var thumbnail = bitmap
        if (thumbnail == null) {
            try {
                thumbnail = Bitmap.createBitmap(width / 2, height / 2, Bitmap.Config.ARGB_8888)
            } catch (e: Throwable) {
                e.printStackTrace()
                try {
                    thumbnail = Bitmap.createBitmap(width / 4, height / 4, Bitmap.Config.ARGB_8888)
                } catch (e: OutOfMemoryError) {
                    e.printStackTrace()
                }
            }
        }
        if (thumbnail == null) {
            return null
        }''',
         '''        val thumbnail = com.phlox.tvwebbrowser.webengine.BridgeThumbnailBitmap
            .create(width, height, Bitmap.Config.ARGB_8888) ?: return null'''),
        ('        return withTimeoutOrNull(SCREENSHOT_TIMEOUT_MS) { capture(screenshotBuilder, target) }',
         '''        return withTimeoutOrNull(SCREENSHOT_TIMEOUT_MS) { capture(screenshotBuilder, target) }
            ?.takeIf(com.phlox.tvwebbrowser.webengine.BridgeThumbnailBitmap::useful)'''),
    ])
    for name in ('BridgeThumbnailPolicy.kt','BridgeThumbnailBitmap.kt'):
        (common/'webengine'/name).write_bytes((here/name).read_bytes())
    common_test=root/'app/common/src/test/java/com/phlox/tvwebbrowser/webengine/BridgeThumbnailPolicyTest.kt'
    common_test.parent.mkdir(parents=True,exist_ok=True)
    common_test.write_bytes((here/'BridgeThumbnailPolicyTest.kt').read_bytes())

    # Test-only: await the actual asynchronous page-zoom writes before closing Room.
    # The fake WebEngine invokes zoom callbacks synchronously, so all new appScope
    # children of each explicit call can be tracked without changing test assertions.
    zoom_test=test/'browser/BrowserControllerEventsTest.kt'
    edit(zoom_test,[
        ('    private val eventsScope = CoroutineScope(Dispatchers.Unconfined)',
         """    private val eventsScope = CoroutineScope(Dispatchers.Unconfined)
    private val zoomWriteJobs = LinkedHashSet<Job>()

    private fun trackZoomWrites(operation: () -> Unit) {
        val parentJob = checkNotNull(TVBro.container.appScope.coroutineContext[Job])
        val before = parentJob.children.toSet()
        try {
            operation()
        } finally {
            zoomWriteJobs.addAll(parentJob.children.filterNot { it in before }.toList())
        }
    }

    private fun awaitZoomWritesBeforeClosingDatabase() {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (zoomWriteJobs.any { !it.isCompleted }) {
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("pending page zoom writes before database close",
                System.nanoTime() < deadline)
            Thread.sleep(1)
        }
        assertTrue("page zoom writes completed without cancellation",
            zoomWriteJobs.none { it.isCancelled })
    }"""),
        ('        controller.clear()\n        AppDatabase.setInstanceForTests(null)\n        db.close()',
         """        awaitZoomWritesBeforeClosingDatabase()
        controller.clear()
        AppDatabase.setInstanceForTests(null)
        db.close()"""),
    ])
    zoom_source=zoom_test.read_text()
    for call,count in (
        ('controller.zoomOut(tab) { told += it }',8),
        ('controller.zoomIn(tab) { told += it }',3),
        ('controller.zoomOut(tab) { fail("the home page has no page zoom") }',1),
    ):
        if zoom_source.count(call)!=count:
            raise RuntimeError(('unexpected page zoom test call count',call,zoom_source.count(call)))
        zoom_source=zoom_source.replace(call,'trackZoomWrites { '+call+' }')
    zoom_test.write_text(zoom_source)
