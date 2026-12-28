    // Latest effective palette is retained even when the lazy drawer has not been created.
    private var bridgeDrawerPalette: BridgeAdaptivePalette? = null
    private fun applyBridgeDrawerPalette(palette: BridgeAdaptivePalette?) {
        if (bridgeDrawerPalette == palette) return
        bridgeDrawerPalette = palette
        bridgeDrawer?.applyPalette(palette)
        bridgeEmbedded?.let { BridgeVideoDrawer.paintEmbedded(it, bridgeEmbeddedPlay, bridgeEmbeddedClose, palette) }
    }

    private var bridgeEmbedded: android.widget.LinearLayout? = null
    private val bridgeEmbeddedCursorRenderer by lazy { com.phlox.tvwebbrowser.widgets.cursor.CursorRenderer(activity) }
    private var bridgeEmbeddedPointer: android.graphics.PointF? = null
    private var bridgeEmbeddedPlay: View? = null
    private var bridgeEmbeddedClose: View? = null
    private var bridgeEmbeddedDismissed: String? = null
    private var bridgeEmbeddedKey: Int? = null
    private var bridgeEmbeddedTarget: View? = null
    private var bridgeEmbeddedSource: String? = null

    private fun bridgeEmbeddedAllowed(): Boolean =
        !bridgeDrawerBlocked() && bridgeDrawer?.opened != true && media?.drm == false &&
            media?.bridgeVideoRect != null && mediaVideo != null &&
            bridgeEmbeddedDismissed != bridgeDrawerPage

    private fun bridgeEmbeddedHide() {
        bridgeEmbeddedPointer = null
        bridgeEmbedded?.visibility = View.GONE
        bridgeEmbeddedPlay?.isHovered = false
        bridgeEmbeddedClose?.isHovered = false
    }

    private fun bridgeEmbeddedSync() {
        val rect = media?.bridgeVideoRect
        val cursor = currentEngine?.virtualCursor?.getCursorDrawerDelegate()
        if (!bridgeEmbeddedAllowed() || rect == null || rect.size != 4 || cursor == null || !cursor.drawsCursor) {
            bridgeEmbeddedHide()
            return
        }
        val density = activity.resources.displayMetrics.density
        val size = (58 * density).toInt()
        val page = vb.flWebViewContainer
        val origin = IntArray(2)
        val rootOrigin = IntArray(2)
        page.getLocationOnScreen(origin)
        vb.rlRoot.getLocationOnScreen(rootOrigin)
        if (page.width <= 0 || page.height <= 0 || (rect[2]-rect[0])*page.width < size*2 ||
            (rect[3]-rect[1])*page.height < size*2) {
            bridgeEmbeddedHide()
            return
        }
        val videoLeft = rect[0]*page.width
        val videoRight = rect[2]*page.width
        val videoTop = rect[1]*page.height
        val videoBottom = rect[3]*page.height
        val pos = cursor.cursorPosition
        val left = (origin[0]-rootOrigin[0]+(videoLeft+videoRight)/2-size).toInt()
        val top = (origin[1]-rootOrigin[1]+videoTop+4*density).toInt()
        if (left < 0 || top < 0 || left + size*2 > vb.rlRoot.width || top + size > vb.rlRoot.height ||
            pos.x < videoLeft || pos.x > videoRight || pos.y < videoTop || pos.y > videoBottom) {
            bridgeEmbeddedHide()
            return
        }
        val tools = bridgeEmbedded ?: object : android.widget.LinearLayout(activity) {
            override fun dispatchDraw(canvas: android.graphics.Canvas) {
                super.dispatchDraw(canvas)
                bridgeEmbeddedPointer?.let {
                    bridgeEmbeddedCursorRenderer.draw(canvas, it, false,
                        com.phlox.tvwebbrowser.widgets.cursor.CursorRenderer.Grab.NONE, 1f)
                }
            }
        }.apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            elevation = 8*density
            clipChildren = false
            clipToPadding = false
            background = activity.getDrawable(R.drawable.ds_control_group_bg)
            fun control(label: String, desc: String, action: () -> Unit): View =
                android.widget.TextView(activity).apply {
                    text = label; textSize = 28f
                    gravity = android.view.Gravity.CENTER
                    setTextColor(BridgeVideoDrawer.themeColor(activity, R.attr.tbColorDsIcon))
                    background = activity.getDrawable(R.drawable.ds_icon_button_bg)
                    contentDescription = desc; isFocusable = false; isClickable = true
                    setPadding(0,0,0,0)
                    setOnClickListener { action() }
                }.also { addView(it, android.widget.LinearLayout.LayoutParams(size,size)) }
            bridgeEmbeddedPlay = control("⛶", "Odtwórz film na pełnym ekranie") {
                if (bridgeEmbeddedAllowed()) openMediaVideoInPlayer()
            }
            bridgeEmbeddedClose = control("×", "Ukryj przycisk pełnego ekranu") {
                bridgeEmbeddedDismissed = bridgeDrawerPage
                bridgeEmbeddedHide()
            }
            vb.rlRoot.addView(this, android.widget.RelativeLayout.LayoutParams(size*2,size))
        }.also {
            bridgeEmbedded = it
            BridgeVideoDrawer.paintEmbedded(it, bridgeEmbeddedPlay, bridgeEmbeddedClose, bridgeDrawerPalette)
        }
        val lp = tools.layoutParams as android.widget.RelativeLayout.LayoutParams
        if (lp.leftMargin != left || lp.topMargin != top || lp.width != size*2 || lp.height != size) {
            lp.leftMargin = left; lp.topMargin = top; lp.width = size*2; lp.height = size
            tools.layoutParams = lp
        }
        if (tools.visibility != View.VISIBLE) tools.visibility = View.VISIBLE
        val x = pos.x+origin[0]-rootOrigin[0]-left
        val y = pos.y+origin[1]-rootOrigin[1]-top
        val pointer = if (x >= 0 && x < size*2 && y >= 0 && y < size)
            android.graphics.PointF(x,y) else null
        bridgeEmbeddedPlay?.isHovered = pointer != null && x < size
        bridgeEmbeddedClose?.isHovered = pointer != null && x >= size
        if (bridgeEmbeddedPointer != pointer) {
            bridgeEmbeddedPointer = pointer
            tools.invalidate()
        }
    }

    private fun bridgeEmbeddedHit(): View? {
        if (!bridgeEmbeddedAllowed() || bridgeEmbedded?.isShown != true) return null
        val cursor = currentEngine?.virtualCursor?.getCursorDrawerDelegate()?.cursorPosition ?: return null
        val pageLoc = IntArray(2)
        vb.flWebViewContainer.getLocationOnScreen(pageLoc)
        val x = pageLoc[0]+cursor.x
        val y = pageLoc[1]+cursor.y
        return listOfNotNull(bridgeEmbeddedPlay,bridgeEmbeddedClose).firstOrNull { view ->
            val loc = IntArray(2); view.getLocationOnScreen(loc)
            view.isShown && x >= loc[0] && x < loc[0]+view.width && y >= loc[1] && y < loc[1]+view.height
        }
    }

    private fun bridgeEmbeddedKey(event: KeyEvent): Boolean {
        if (bridgeEmbeddedKey == event.keyCode) {
            if (event.action == KeyEvent.ACTION_UP) {
                val target = bridgeEmbeddedTarget
                val source = bridgeEmbeddedSource
                bridgeEmbeddedKey = null; bridgeEmbeddedTarget = null; bridgeEmbeddedSource = null
                if (!event.isCanceled && target != null && source == media?.source && target === bridgeEmbeddedHit())
                    target.performClick()
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            event.keyCode in setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) {
            val target = bridgeEmbeddedHit() ?: return false
            bridgeEmbeddedKey = event.keyCode; bridgeEmbeddedTarget = target; bridgeEmbeddedSource = media?.source
            return true
        }
        return false
    }

    private var bridgeDrawer: BridgeVideoDrawer? = null
    private var bridgeDrawerPage: String? = null
    private var bridgeDrawerHost: String? = null
    private var bridgeDrawerLoading = false
    private var bridgeDrawerOffered = false
    private var bridgeDrawerVideos = emptyList<PageVideo>()
    private val bridgeNativeMetadata by lazy { BridgeNativeMetadataCoordinator(activity.applicationContext, lifecycleScope) }
    private var bridgeEdgeKey: Int? = null
    private var bridgeHoverPending = false
    private val bridgeEdgeGate = BridgeDrawerEdgeGate()
    private var bridgeDrawerReconcileNeeded = false
    private var bridgeDrawerOpening = false
    private val bridgeAutoGate = BridgeDrawerAutoGate()
    private val bridgeAutoOpen = Runnable {
        if (bridgeAutoGate.consume(bridgeDrawerPage, !bridgeDrawerOffered &&
            bridgeDrawerAuto() && !bridgeDrawerBlocked() && bridgeDrawerVideos.isNotEmpty())) {
            bridgeOpenDrawer()
        }
    }
    private fun bridgeCancelAuto() {
        if (bridgeAutoGate.cancel()) uiHandler.removeCallbacks(bridgeAutoOpen)
    }
    private fun bridgeScheduleAuto() {
        if (bridgeDrawerOpening || bridgeDrawer?.opened == true) return
        if (!bridgeAutoGate.schedule(bridgeDrawerPage)) return
        // Never open an overlay inside media callbacks or a pre-draw traversal.
        uiHandler.postDelayed(bridgeAutoOpen, 900L)
    }
    private val bridgeHoverOpen = Runnable {
        bridgeHoverPending = false
        // A swept crossing may end beyond the narrow band on a fast cursor step.
        // The observed crossing is authoritative; recheck availability, not the endpoint.
        val pointer = bridgeDrawerPointer()
        val region = bridgeDrawer?.edgeRegion()
        if (bridgeEdgeGate.latched && pointer != null && region != null &&
            bridgeDrawer?.opened != true) {
            bridgeOpenDrawer()
        }
    }
    private fun bridgeCancelHover() {
        uiHandler.removeCallbacks(bridgeHoverOpen)
        bridgeHoverPending = false
    }
    // Invoked from pre-draw on cursor invalidations. Never engage inside traversal:
    // post immediately and suppress only the triggering frame, so a fast cursor
    // cannot visibly draw underneath the handle before the drawer opens.
    private fun bridgeDrawerHover(): Boolean {
        val drawer = bridgeDrawer ?: return false
        if (drawer.opened || bridgeDrawerBlocked() || bridgeEdgeKey != null) {
            bridgeCancelHover()
            bridgeEdgeGate.forgetPosition()
            drawer.edgeHover(false)
            return false
        }
        val pointer = bridgeDrawerPointer()
        val region = drawer.edgeRegion()
        if (pointer == null || region == null) {
            bridgeCancelHover()
            bridgeEdgeGate.forgetPosition()
            drawer.edgeHover(false)
            return false
        }
        val (x, y) = pointer
        drawer.edgeHover(region.hit(x, y))
        if (!region.approach(x, y)) {
            drawer.highlightOffer(bridgeDrawerOffered && bridgeDrawerAuto())
        }
        val intent = currentEngine?.virtualCursor?.getCursorDrawerDelegate()?.bridgeDrawerApproachIntent() == true
        if (bridgeEdgeGate.observe(region, x, y, intent) && !bridgeHoverPending) {
            bridgeHoverPending = true
            uiHandler.post(bridgeHoverOpen)
            return true
        }
        return false
    }
    private fun bridgeDrawerReconcile() {
        if (!bridgeDrawerReconcileNeeded || bridgeDrawerLoading) return
        val tab = controller.currentTab.value ?: return
        if (!tab.isWebEngineCreated || tab.loading) return
        bridgeDrawerReconcileNeeded = false
        bridgeDrawerUpdate(tab.webEngine.pageVideosSupport?.pageVideos?.value.orEmpty())
    }
    private val bridgeDrawerBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = bridgeCloseDrawer(true)
    }
    private fun bridgeDrawerPrefs() =
        activity.getSharedPreferences("bridge_video_drawer", android.content.Context.MODE_PRIVATE)
    private fun bridgeDrawerSiteAuto(): Boolean = bridgeDrawerHost?.let {
        bridgeDrawerPrefs().getBoolean(it, true)
    } ?: false
    private fun bridgeDrawerAuto(): Boolean = bridgeDrawerSiteAuto()
    private fun bridgeDrawerVisit(page: String?, site: String?, loading: Boolean) {
        if (page != bridgeDrawerPage || (loading && !bridgeDrawerLoading)) {
            bridgeCancelAuto()
            bridgeCloseDrawer(false)
            bridgeDrawer?.edgeVisible(false)
            bridgeDrawerPage = page
            bridgeDrawerOffered = false
            bridgeDrawerReconcileNeeded = true
            bridgeCancelHover()
            bridgeEdgeGate.reset()
            bridgeEmbeddedDismissed = null
            bridgeEmbedded?.visibility = View.GONE
            bridgeEmbeddedTarget = null
            bridgeDrawerVideos = emptyList()
            bridgeNativeMetadata.clear()
            bridgeDrawer?.render(emptyList())
        }
        bridgeDrawerHost = site?.takeIf { it.isNotBlank() }?.lowercase(java.util.Locale.ROOT)
        bridgeDrawerLoading = loading
    }
    private fun bridgeDrawerBlocked(): Boolean {
        val tab = controller.currentTab.value ?: return true
        return bridgeDrawerPage == null || bridgeDrawerLoading || tab.loading || policy.kids || tab.incognito ||
            activity.isFinishing || activity.isDestroyed ||
            !activity.hasWindowFocus() || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            fullscreen || vb.vPlayerScreen.isOpen || vb.vVideoChoice.isOpen || videoMode.isActive ||
            isPageUnderOverlay() || host.bridgeReaderPlaying() || cursorModes.grab || cursorModes.directNavigation
    }
    private fun bridgeDrawerUpdate(videos: List<PageVideo>) {
        val updated = videos.filter {
            it.kind != PageVideo.Kind.XML &&
                (it.url.startsWith("https://") || it.url.startsWith("http://")) &&
                (it.bridgeDrawerVideo == true ||
                    (it.bridgeDrawerVideo == null && it.kind != PageVideo.Kind.FILE &&
                        mediaVideo?.url == it.url && media?.bridgeVideoContent == true && media?.drm == false))
        }.distinctBy { it.url }.take(50)
        bridgeDrawerVideos = updated
        if (bridgeDrawerVideos.isNotEmpty() && bridgeDrawer == null && !policy.kids &&
            controller.currentTab.value?.incognito == false) {
            bridgeDrawer = BridgeVideoDrawer(vb.rlRoot,
                play = { requested ->
                    val selected = bridgeDrawerVideos.firstOrNull { it.url == requested.url }
                    if (selected != null && bridgeDrawer?.opened == true && !bridgeDrawerBlocked() &&
                        !(isPageMedia(selected) && media?.drm == true)) {
                        bridgeCloseDrawer(false)
                        videosCallback.play(selected)
                    }
                },
                close = { bridgeCloseDrawer(true) },
                toggle = {
                    bridgeDrawerHost?.let { site ->
                        bridgeDrawerPrefs().edit().putBoolean(site, !bridgeDrawerSiteAuto()).apply()
                        bridgeCancelAuto()
                        bridgeDrawer?.setAuto(bridgeDrawerSiteAuto())
                    }
                },
                reopen = { bridgeOpenDrawer() }).also { it.applyPalette(bridgeDrawerPalette) }
        }
        val metadataTab = controller.currentTab.value
        bridgeNativeMetadata.update(metadataTab, bridgeDrawerPage, bridgeDrawerVideos,
            metadataTab != null && !metadataTab.incognito && !metadataTab.loading && !policy.kids && !bridgeDrawerLoading) {
            bridgeDrawer?.render(bridgeNativeMetadata.display(bridgeDrawerVideos))
        }
        bridgeDrawer?.render(bridgeNativeMetadata.display(bridgeDrawerVideos))
        bridgeDrawerSync()
    }
    private fun bridgeDrawerSync() {
        val drawer = bridgeDrawer ?: return
        if (bridgeDrawerBlocked() || bridgeDrawerVideos.isEmpty()) {
            bridgeCancelAuto()
            if (drawer.opened && !bridgeDrawerOpening) bridgeCloseDrawer(false)
            drawer.edgeVisible(false)
            return
        }
        drawer.setAuto(bridgeDrawerSiteAuto())
        if (!bridgeDrawerOffered && bridgeDrawerAuto()) bridgeScheduleAuto()
        else bridgeCancelAuto()
        drawer.edgeVisible(!drawer.opened && !bridgeDrawerOpening)
    }
    private fun bridgeOpenDrawer() {
        val drawer = bridgeDrawer ?: return
        if (bridgeDrawerOpening || bridgeDrawerBlocked() || bridgeDrawerVideos.isEmpty() || drawer.interactive) return
        bridgeDrawerOpening = true
        bridgeDrawerOffered = true
        bridgeCancelAuto()
        bridgeCancelHover()
        bridgeEdgeGate.latch()
        try {
            BridgeEngineSelection.panelCheckpoint("engage")
            currentEngine?.virtualCursor?.getCursorDrawerDelegate()?.cancelActiveGestures()
            BridgeEngineSelection.panelCheckpoint("cursor_cancelled")
            bridgeEmbeddedHide()
            pageVideoHint.setBlocked(true)
            coverPage(true)
            BridgeEngineSelection.panelCheckpoint("page_covered")
            drawer.engage()
            BridgeEngineSelection.panelCheckpoint("engage_done")
            bridgeDrawerBack.isEnabled = drawer.opened
            if (!drawer.interactive) coverPage(false)
        } finally {
            bridgeDrawerOpening = false
        }
    }
    private fun bridgeCloseDrawer(animated: Boolean) {
        bridgeCancelAuto()
        val drawer = bridgeDrawer ?: return
        if (!drawer.opened) return
        val wasInteractive = drawer.interactive
        BridgeEngineSelection.panelCheckpoint("close")
        drawer.hide(animated)
        BridgeEngineSelection.panelCheckpoint("close_done")
        bridgeDrawerBack.isEnabled = false
        if (wasInteractive && !vb.rlActionBar.isVisible && !fullscreen) {
            coverPage(false)
            if (!isPageUnderOverlay() && activity.hasWindowFocus()) focusPage()
        }
        // The edge returns only after closing. Keep the hover latch until
        // the pointer leaves the edge, so Back cannot immediately reopen it.
        drawer.edgeVisible(!bridgeDrawerBlocked() && bridgeDrawerVideos.isNotEmpty())
    }
    private fun bridgeDetectedVideoId(video: PageVideo): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest((bridgeDrawerPage.orEmpty()+"\n"+video.url).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }.take(32)

    override fun bridgeVideoPanel(args: org.json.JSONObject): org.json.JSONObject {
        val tab = requireNotNull(controller.currentTab.value)
        require(!policy.kids && !tab.incognito && tab.isWebEngineCreated && !tab.loading &&
            activity.hasWindowFocus() && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            tab.url == args.getString("expected_url")) { "page_unavailable" }
        val host = requireNotNull(bridgeDrawerHost) { "site_unavailable" }
        require(!bridgeDrawerBlocked()) { "panel_unavailable" }
        when (args.getString("operation")) {
            "status" -> Unit
            "open" -> {
                require(!bridgeDrawerBlocked() && bridgeDrawerVideos.isNotEmpty()) { "panel_unavailable" }
                bridgeOpenDrawer()
            }
            "close" -> bridgeCloseDrawer(false)
            "play" -> {
                require(BridgeRuntime.browserAiControlEnabled())
                val selected=bridgeDrawerVideos.singleOrNull { bridgeDetectedVideoId(it)==args.getString("video_id") }
                    ?: error("video_changed")
                require(!(isPageMedia(selected) && media?.drm == true)) { "video_protected" }
                bridgeCloseDrawer(false)
                videosCallback.play(selected)
            }
            "set_global_auto" -> error("global_auto_removed")
            "set_site_auto" -> {
                require(bridgeDrawerPrefs().edit().putBoolean(host, args.getString("enabled") == "on").commit()) { "settings_write_failed" }
                bridgeCancelAuto()
                bridgeDrawer?.setAuto(bridgeDrawerSiteAuto())
                bridgeDrawer?.highlightOffer(bridgeDrawerAuto())
                // Apply on the next navigation; never open during a settings command.
                bridgeDrawerOffered = true
            }
            else -> error("invalid_panel_operation")
        }
        val items = org.json.JSONArray()
        bridgeDrawerVideos.forEach { video ->
            val item=org.json.JSONObject().put("kind", video.kind.name)
                .put("width", video.width ?: org.json.JSONObject.NULL)
                .put("height", video.height ?: org.json.JSONObject.NULL)
                .put("preview_available", !video.bridgePreview.isNullOrEmpty())
            if(BridgeRuntime.browserAiControlEnabled())item.put("video_id",bridgeDetectedVideoId(video))
            items.put(item)
        }
        return org.json.JSONObject().put("site", host)
            .put("site_auto", bridgeDrawerSiteAuto())
            .put("effective_auto", bridgeDrawerAuto()).put("opened", bridgeDrawer?.opened == true)
            .put("interactive", bridgeDrawer?.interactive == true)
            .put("videos", items)
    }

    private fun bridgeDrawerPointer(): Pair<Float, Float>? {
        if (bridgeDrawerBlocked()) return null
        val cursor = currentEngine?.virtualCursor ?: return null
        if (!cursor.isVirtualCursorMode()) return null
        val delegate = cursor.getCursorDrawerDelegate() ?: return null
        if (!delegate.drawsCursor) return null
        val pos = delegate.cursorPosition
        val loc = IntArray(2)
        vb.flWebViewContainer.getLocationOnScreen(loc)
        return (loc[0] + pos.x) to (loc[1] + pos.y)
    }
    private fun bridgeDrawerAtEdge(): Boolean = bridgeDrawerPointer()?.let { (x, y) ->
        bridgeDrawer?.atEdge(x, y) == true
    } ?: false
    private fun bridgeDrawerKey(event: KeyEvent): Boolean {
        if (bridgeEmbeddedKey(event)) return true
        if (bridgeDrawer?.key(event) == true) return true
        if (bridgeEdgeKey == event.keyCode) {
            if (event.action == KeyEvent.ACTION_UP) {
                bridgeEdgeKey = null
                if (!event.isCanceled && bridgeDrawerAtEdge()) bridgeOpenDrawer()
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            event.keyCode in setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER) &&
            bridgeDrawerAtEdge()) {
            bridgeEdgeKey = event.keyCode
            return true
        }
        return false
    }

