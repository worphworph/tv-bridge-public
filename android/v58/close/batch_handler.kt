    /** Only homogeneous explicit close batches bypass the ordinary navigation boundary.
     * Resolve every original index before any mutation. Mixed and single steps keep legacy semantics. */
    private suspend fun executeBridgeTabCloseBatch(steps: org.json.JSONArray): org.json.JSONObject {
        bridgeAfterAck = null
        val receipts = sortedMapOf<Int, org.json.JSONObject>()
        fun available() = tabsLoaded && space == BrowserSpace.MAIN && !switchingSpace &&
            hasWindowFocus() && !isFinishing && !isDestroyed && !isFullscreen &&
            !com.phlox.tvwebbrowser.AppContext.kidsProfile && !controller.currentTab.value.let { it?.incognito == true }
        fun response(reason: String): org.json.JSONObject {
            val completed = receipts.values.count { it.optJSONObject("observation")?.optBoolean("tab_absent") == true }
            val rows = org.json.JSONArray()
            receipts.values.forEach { rows.put(it) }
            val untouched = org.json.JSONArray()
            (0 until steps.length()).filterNot { receipts.containsKey(it) }.forEach { untouched.put(it) }
            return org.json.JSONObject().put("results", rows)
                .put("remaining_steps", steps.length() - receipts.size)
                .put("stop_reason", reason).put("closed_count", completed)
                .put("unattempted_request_indices", untouched)
        }
        fun reject(request: Int, code: String) {
            receipts[request] = org.json.JSONObject().put("action", "tabs.close")
                .put("request_index", request).put("state", "rejected")
                .put("error", code).put("delivery", "not_dispatched")
        }
        if (!available()) return response("browser_unavailable")
        val guards = ArrayList<BridgeCloseBatch.Guard>()
        for (i in 0 until steps.length()) {
            val args = steps.optJSONObject(i)?.optJSONObject("args")
            val rawIndex = args?.opt("index")
            val index = (rawIndex as? Number)?.toDouble()
            val url = args?.opt("tab_url") as? String
            if (index == null || !index.isFinite() || index % 1.0 != 0.0 || index !in 0.0..10000.0 ||
                url.isNullOrEmpty() || url.length > 2048 || args?.length() != 2) {
                reject(i, "invalid_tab_guard"); return response("rejected")
            }
            guards += BridgeCloseBatch.Guard(index.toInt(), url)
        }
        val snapshot = BridgeCloseBatch(controller.tabsStates.toList(), controller.currentTab.value,
            { it.url }, { BridgeGeneratedPage.publicUrl(it.url) }, { it.pinned }, { it.incognito })
        snapshot.plan(guards)?.let {
            reject(it.request, it.code)
            return response("rejected")
        }
        // Prepare chrome once, not once per tab. This is the only suspension before mutations.
        val ready = kotlinx.coroutines.withTimeoutOrNull(1200L) {
            var state = shell.bridgePreparePageInput()
            while (state == "closing") {
                kotlinx.coroutines.delay(25)
                state = shell.bridgePreparePageInput()
            }
            state == "ready"
        } == true
        if (!ready || !available()) {
            reject(0, "browser_overlay_blocks_input")
            return response("rejected")
        }
        if (!snapshot.matches(controller.tabsStates.toList(), controller.currentTab.value)) {
            reject(0, "tab_changed")
            return response("rejected")
        }
        shell.showPage()
        for (target in snapshot.ordered()) {
            if (!available() || !snapshot.matches(controller.tabsStates.toList(), controller.currentTab.value)) {
                reject(target.request, "tab_changed")
                return response("rejected")
            }
            var home: com.phlox.tvwebbrowser.model.BrowserTab? = null
            var failed = false
            try {
                // Last tab: create the ordinary configured Home first. If it fails,
                // leave the old tab intact. This is the existing close-last-tab behavior.
                if (snapshot.isLast(target)) {
                    home = controller.openInNewTab(config.homePage, 0, navigateImmediately = true)
                    val live = controller.tabsStates.toList()
                    if (home == null || controller.currentTab.value !== home ||
                        live.size != 2 || live.none { it === target.tab } || live.none { it === home } ||
                        !snapshot.targetUnchanged(target)) {
                        reject(target.request, "home_unavailable")
                        return response("rejected")
                    }
                }
                controller.closeTab(target.tab)
            } catch (_: Exception) {
                failed = true
            }
            val live = controller.tabsStates.toList()
            val gone = live.none { it === target.tab }
            val verified = gone && snapshot.closed(target, live, controller.currentTab.value, home)
            val out = org.json.JSONObject().put("action", "tabs.close")
                .put("request_index", target.request).put("original_index", target.originalIndex)
                .put("state", if (gone && verified && !failed) "completed" else "rejected")
                .put("observation", org.json.JSONObject().put("kind", "exact_tab_removed")
                    .put("verified", verified).put("tab_absent", gone))
            if (!gone) out.put("error", "tab_close_failed").put("delivery", "unknown")
            if (gone && (!verified || failed)) out.put("error", "remaining_tabs_changed")
                .put("delivery", "dispatched")
            receipts[target.request] = out
            if (!verified || failed) return response("rejected")
        }
        return response("finished")
    }
