        // Route the native engine's context hit directly, without the radial palette.
        if (controller.currentTab.value !== tab || !tab.isWebEngineCreated ||
            tab.loading || isPageUnderOverlay() || !activity.hasWindowFocus() || fullscreen || takesDpad()) return
        val virtual = tab.webEngine.virtualCursor
        if (virtual?.getCursorDrawerDelegate() !== cursorDrawer ||
            activity.currentFocus?.onCheckIsTextEditor() == true) return
        if (virtual?.isVirtualCursorMode() == true &&
            (cursorDrawer.cursorPosition.x.toInt() != x || cursorDrawer.cursorPosition.y.toInt() != y)) return
        val url = tab.url
        val link = linkUri?.takeIf { it.isNotBlank() && it != "null" && it != "\"null\"" }
        val source = srcUri?.takeIf { it.isNotBlank() && it != "null" && it != "\"null\"" }
        val target = link ?: source
        val now = android.os.SystemClock.uptimeMillis()
        val sameHit = bridgeContextTab === tab && bridgeContextUrl == url &&
            bridgeContextX == x && bridgeContextY == y && now - bridgeContextAt < 450
        if (sameHit && bridgeContextHandled) return
        if (!sameHit) {
            bridgeContextJob?.cancel()
            bridgeContextTab = tab
            bridgeContextUrl = url
            bridgeContextX = x
            bridgeContextY = y
            bridgeContextAt = now
            bridgeContextHandled = false
        }
        if (bridgePickContext(tab,url,x,y)) {
            bridgeContextJob?.cancel()
            bridgeContextHandled=true
            return
        }
        if (target != null) {
            bridgeContextJob?.cancel()
            bridgeContextHandled = true
            uiHost.suggestActionsForLink(baseUri, link, source, title, altText, textContent, x, y)
        } else if (tab.webEngine.virtualCursor?.isVirtualCursorMode() == true && !sameHit) {
            // Gecko may emit an empty fallback as well as the real context event.
            bridgeContextJob = lifecycleScope.launch {
                kotlinx.coroutines.delay(180)
                if (bridgeContextTab === tab && bridgeContextUrl == url &&
                    bridgeContextAt == now && !bridgeContextHandled &&
                    controller.currentTab.value === tab && tab.url == url &&
                    !tab.loading && activity.hasWindowFocus() && !isPageUnderOverlay() &&
                    !fullscreen && !takesDpad() &&
                    tab.webEngine.virtualCursor?.isVirtualCursorMode() == true &&
                    cursorDrawer.cursorPosition.x.toInt() == x &&
                    cursorDrawer.cursorPosition.y.toInt() == y) {
                    bridgeContextHandled = true
                    cursorDrawer.goToGrabMode()
                }
            }
        }
