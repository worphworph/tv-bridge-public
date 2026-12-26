    /** A standalone, read-only action. Do not re-enter the giant legacy coroutine. */
    private suspend fun executeSafeObservationBridge(
        step: org.json.JSONObject, standalone: Boolean
    ): org.json.JSONObject {
        bridgeAfterAck = null
        val action = step.optString("action")
        fun receipt(out: org.json.JSONObject, reason: String) = org.json.JSONObject()
            .put("results", org.json.JSONArray().put(out))
            .put("remaining_steps", 0).put("stop_reason", reason)
        fun reject(code: String) = receipt(org.json.JSONObject().put("action", action)
            .put("state", "rejected").put("error", code), "rejected")
        if (!standalone || action !in setOf("browser.screenshot", "page.dom_read"))
            return org.json.JSONObject().put("error", "invalid_observation")
        val args = step.optJSONObject("args") ?: return reject("invalid_observation")
        val expectedUrl = args.opt("expected_url") as? String ?: return reject("invalid_observation")
        if (!tabsLoaded) return reject("no_active_tab")
        val tab = controller.currentTab.value ?: return reject("no_active_tab")
        if (tab.incognito || space != BrowserSpace.MAIN || com.phlox.tvwebbrowser.AppContext.kidsProfile)
            return reject("profile_unavailable")
        if (switchingSpace || !hasWindowFocus() || isFinishing || isDestroyed || isFullscreen)
            return reject("browser_unavailable")
        if (!BridgeRuntime.readerAllowed(this@MainActivity)) return reject("local_blocked")
        if (shell.takesDpad() || !shell.bridgeCaptureReady()) return reject("browser_overlay_blocks_input")
        val screenshot = action == "browser.screenshot"
        val actualUrl = tab.url
        fun uiReady(): Boolean = tabsLoaded && controller.currentTab.value === tab &&
            !tab.incognito && tab.url == actualUrl && !tab.loading && tab.isWebEngineCreated &&
            hasWindowFocus() && !shell.takesDpad() && !isFinishing && !isDestroyed &&
            space == BrowserSpace.MAIN && !switchingSpace && !isFullscreen &&
            !com.phlox.tvwebbrowser.AppContext.kidsProfile
        fun visibleTabsSafe(): Boolean = !screenshot || controller.tabsStates.none {
            it.incognito || !BridgeSafeObservation.safeTabTitle(it.title)
        }
        fun unchanged(): Boolean = uiReady() && shell.bridgeCaptureReady() &&
            BridgeRuntime.readerAllowed(this@MainActivity) && visibleTabsSafe()
        if (!uiReady()) return reject("browser_unavailable")
        if (!BridgeRuntime.readerAllowed(this@MainActivity)) return reject("local_blocked")
        if (!shell.bridgeCaptureReady()) return reject("browser_overlay_blocks_input")
        if (!visibleTabsSafe()) return reject("capture_protected")
        val out = org.json.JSONObject().put("action", action).put("state", "completed")
        try {
            val ownedHome = screenshot &&
                com.phlox.tvwebbrowser.BridgeGeneratedPreview.homeUrl(this@MainActivity) == actualUrl &&
                BridgeGeneratedPage.publicUrl(actualUrl) == expectedUrl
            if (ownedHome) {
                val revision = com.phlox.tvwebbrowser.BridgeGeneratedPreview
                    .authorizedAuthored(this@MainActivity, actualUrl)?.revision
                    ?: return reject("capture_protected")
                if (!unchanged()) return reject("page_changed")
                val shot = BridgeSafeObservation.captureWindow(this@MainActivity)
                if (!unchanged() ||
                    com.phlox.tvwebbrowser.BridgeGeneratedPreview.homeUrl(this@MainActivity) != actualUrl ||
                    com.phlox.tvwebbrowser.BridgeGeneratedPreview.authorizedAuthored(this@MainActivity, actualUrl)?.revision != revision)
                    return reject("page_changed")
                return receipt(out.put("screenshot", shot), "finished")
            }
            if (actualUrl != expectedUrl) return reject("page_changed")
            if (!tvBridge.validPage(expectedUrl) || !BridgeSafeObservation.publicUrl(expectedUrl, screenshot))
                return reject("observation_unavailable")
            val request = org.json.JSONObject().put("expected_url", expectedUrl)
            if (screenshot) {
                request.put("action", "safe_capture")
                val before = tab.webEngine.bridgeDocument(request)
                if (!unchanged() || !before.optBoolean("safe") || before.has("error"))
                    return reject("capture_protected")
                val documentId = before.optString("document_id")
                if (documentId.isEmpty()) return reject("capture_protected")
                val shot = BridgeSafeObservation.captureWindow(this@MainActivity)
                if (!unchanged()) return reject("page_changed")
                val after = tab.webEngine.bridgeDocument(request.put("expected_document_id", documentId))
                if (!unchanged() || !after.optBoolean("safe") || after.has("error"))
                    return reject("capture_protected")
                return receipt(out.put("screenshot", shot), "finished")
            }
            val scope = args.optString("scope", "viewport")
            val max = args.optInt("max_chars", 3000)
            if (scope !in setOf("viewport", "document") || max !in 100..6000 ||
                (args.has("include_css") && args.opt("include_css") !is Boolean) ||
                (args.has("include_scripts") && args.opt("include_scripts") !is Boolean))
                return reject("invalid_observation")
            val includeCss = args.optBoolean("include_css", false)
            val includeScripts = args.optBoolean("include_scripts", false)
            val result = tab.webEngine.bridgeDocument(request.put("action", "safe_dom")
                .put("scope", scope).put("max_chars", max)
                .put("include_css", includeCss).put("include_scripts", includeScripts))
            if (!unchanged() || result.has("error")) return reject("document_unavailable")
            val markup = result.optString("markup")
            if (markup.length > max || result.optString("scope") != scope) return reject("document_unavailable")
            val document = org.json.JSONObject().put("scope", scope).put("markup", markup)
                .put("nodes", result.optInt("nodes").coerceIn(0, 4000))
                .put("truncated", result.optBoolean("truncated"))
            if (includeCss) document.put("css", BridgeSafeObservation.cssMetadata(result.getJSONObject("css")))
            if (includeScripts) document.put("scripts", BridgeSafeObservation.scriptMetadata(result.getJSONObject("scripts")))
            out.put("document", document)
            if (org.json.JSONArray().put(out).toString().toByteArray(Charsets.UTF_8).size > 32000) {
                return receipt(org.json.JSONObject().put("action", action)
                    .put("state", "completed").put("result_omitted", true), "output_budget")
            }
            return receipt(out, "finished")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { return reject("action_failed_or_unavailable") }
    }
