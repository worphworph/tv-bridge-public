    // Explicit, bounded native capabilities; no arbitrary JavaScript from the relay.
    private data class BridgePointShot(val id: String, val tab: com.phlox.tvwebbrowser.model.BrowserTab,
        val url: String, val view: android.view.View, val viewWidth: Int, val viewHeight: Int,
        val width: Int, val height: Int, val digest: String, val until: Long)
    private var bridgePointShot: BridgePointShot? = null
    private data class BridgeDocumentTarget(val handle: String, val tab: com.phlox.tvwebbrowser.model.BrowserTab,
        val url: String, val documentId: String, val until: Long)
    private var bridgeDocumentTarget: BridgeDocumentTarget? = null
    private fun bridgeSafePageUrl(url: String): String {
        val uri = android.net.Uri.parse(url)
        if (url.length > 2048 || uri.host == "accounts.google.com" ||
            (uri.encodedQuery?.contains(Regex("(?i)(^|&)(code|token|access_token|id_token|state|session_state|oauth_token)=")) == true)) {
            if (uri.scheme in listOf("http", "https") && uri.host != null)
                return uri.buildUpon().encodedQuery(null).fragment(null).build().toString().take(500)
        }
        return BridgeGeneratedPage.publicUrl(url)
    }
    private fun bridgeShotDigest(shot: org.json.JSONObject): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(shot.getString("image_base64").toByteArray(Charsets.US_ASCII))
            .joinToString("") { "%02x".format(it.toInt() and 255) }

    private val bridgeReaderMutex = kotlinx.coroutines.sync.Mutex()
    private var bridgeReaderJob: kotlinx.coroutines.Job? = null
    private suspend fun bridgeReadArticle(a: org.json.JSONObject, local: Boolean): org.json.JSONObject {
        check(bridgeReaderMutex.tryLock()) { "reader_busy" }
        try {
            val language = a.optString("language", "auto")
            val tab = requireNotNull(controller.currentTab.value)
            val url=a.getString("expected_url")
            val valid = {
                controller.currentTab.value === tab && tab.url == url && !tab.loading &&
                    !tab.incognito && space == BrowserSpace.MAIN &&
                    (local || hasWindowFocus()) && BridgeRuntime.readerAllowed(this) &&
                    lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) &&
                    !switchingSpace && !isFullscreen && !isFinishing && !com.phlox.tvwebbrowser.AppContext.kidsProfile
            }
            require(valid() && !shell.takesDpad() && tab.isWebEngineCreated) { "document_unavailable" }
            bridgeTts.stop()
            val text = StringBuilder()
            var cursor: String? = null
            var limited = false
            var actualScope = "article"
            var detectedLanguage: String? = null
            val extracted = if (local && BridgeGeneratedPage.isPage(url)) {
                text.append(BridgeGeneratedPage.localReaderText(url))
                detectedLanguage = "pl"
                actualScope = "generated_page"
                true
            } else kotlinx.coroutines.withTimeoutOrNull(6000L) {
                for (part in 0 until 10) {
                    require(valid()) { "page_changed" }
                    val request = org.json.JSONObject().put("action","read")
                        .put("expected_url",url).put("scope","article").put("max_chars",6000)
                    cursor?.let { request.put("cursor",it) }
                    val reply = tab.webEngine.bridgeDocument(request)
                    require(!reply.has("error")) {
                        reply.optString("error").takeIf { it in setOf("document_unavailable", "document_busy", "document_timeout", "page_changed", "unsupported_engine") } ?: "article_read_failed"
                    }
                    require(valid()) { "page_changed" }
                    text.append(reply.getString("text"))
                    actualScope = reply.optString("scope","page")
                    reply.optString("language").takeIf { it in listOf("pl","en") }?.let { detectedLanguage = it }
                    limited = reply.optBoolean("limit_reached")
                    if (!reply.optBoolean("has_more")) break
                    cursor = reply.getString("cursor")
                    if (part == 9) limited = true
                }
                true
            } == true
            require(extracted) { "article_read_timeout" }
            require(valid()) { "page_changed" }
            require(text.isNotBlank()) { "no_readable_text" }
            val speechLanguage = if(language=="auto") {
                if(local) bridgeTts.localReadingLanguage(detectedLanguage)
                else detectedLanguage ?: error("article_language_unknown")
            } else language
            val saved = bridgeTts.preferences(speechLanguage)
            if(local && !a.has("voice") && saved.voice == null)
                error(if(speechLanguage=="pl") "choose_polish_voice" else "choose_english_voice")
            return bridgeTts.start(text.toString(),speechLanguage,
                if(a.has("voice")) a.getString("voice") else null,
                a.optInt("rate", if(local) saved.rate else 100), a.optInt("pitch", if(local) saved.pitch else 100),
                a.optString("network", if(local && saved.network) "yes" else "no") == "yes",limited,valid,
                if (local) ({ reason: String -> bridgeReaderMessage(reason) }) else null)
                .put("scope",actualScope).put("language",speechLanguage)
        } finally { bridgeReaderMutex.unlock() }
    }
    private fun bridgeReaderMessage(reason: String?) {
        val message = when(reason) {
            "choose_voice_first" -> "Zapisany głos jest niedostępny. Wybierz go ponownie w ustawieniach."
            "choose_polish_voice" -> "Brak zapisanego polskiego głosu. Ustaw lektora lub zmień język odczytu."
            "choose_english_voice" -> "Brak zapisanego angielskiego głosu. Ustaw English lub wybierz domyślny zapisany głos."
            "voice_save_failed" -> "Nie udało się zapisać ustawień lektora."
            "network_voice_requires_opt_in" -> "Ten głos wymaga zgody na połączenie internetowe."
            "reader_busy" -> "Lektor przygotowuje już tekst."
            "private_page" -> "Lektor jest niedostępny w trybie prywatnym."
            "protected_screen" -> "Lektor jest niedostępny na chronionym ekranie."
            "page_loading" -> "Strona jest jeszcze ładowana."
            "browser_overlay_blocks_input" -> "Zamknij otwarte okno, aby uruchomić lektora."
            "document_unavailable", "document_timeout", "document_busy" -> "Lektor: silnik nie udostępnił tekstu strony."
            "unsupported_engine" -> "Ten silnik nie obsługuje odczytu tekstu strony."
            "no_readable_text" -> "Nie znaleziono tekstu do przeczytania."
            "article_read_timeout", "article_read_failed" -> "Nie udało się pobrać tekstu artykułu."
            "audio_focus_denied" -> "Inna aplikacja blokuje odtwarzanie dźwięku."
            "chirp_not_configured" -> "Skonfiguruj klucz Google Chirp w ustawieniach lektora."
            "chirp_no_local_fallback" -> "Google Chirp nie odpowiedział, a głos lokalny jest niedostępny."
            "chirp_playback_failed", "speak_rejected", "speech_timeout" -> "Nie udało się odtworzyć głosu lektora."
            "tts_init_timeout", "tts_init_failed" -> "Nie udało się uruchomić systemowego silnika mowy."
            "page_changed" -> "Strona zmieniła się przed uruchomieniem lektora."
            else -> "Nie można odczytać strony."
        }
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
    }
    override fun bridgeReadPage() {
        val tab = controller.currentTab.value
        val reason = when {
            tab == null -> "no_readable_text"
            tab.incognito -> "private_page"
            space != BrowserSpace.MAIN || com.phlox.tvwebbrowser.AppContext.kidsProfile ||
                isFullscreen || switchingSpace || !BridgeRuntime.readerAllowed(this) -> "protected_screen"
            tab.loading || !tab.isWebEngineCreated -> "page_loading"
            else -> null
        }
        if (reason != null) { bridgeReaderMessage(reason); return }
        val selected = requireNotNull(tab)
        val url = selected.url
        if (bridgeReaderJob?.isActive == true) { bridgeReaderMessage("reader_busy"); return }
        bridgeReaderJob = lifecycleScope.launch {
            try {
                val ready = kotlinx.coroutines.withTimeoutOrNull(2000L) {
                    while (!shell.bridgeReaderReady()) kotlinx.coroutines.delay(40)
                    true
                } == true
                require(ready) { "browser_overlay_blocks_input" }
                require(controller.currentTab.value === selected && selected.url == url && !selected.loading) { "page_changed" }
                val result = bridgeReadArticle(org.json.JSONObject().put("expected_url",url), true)
                if (result.optBoolean("truncated")) android.widget.Toast.makeText(this@MainActivity,
                    "Lektor: odczyt ograniczony do dostępnego fragmentu", android.widget.Toast.LENGTH_LONG).show()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { bridgeReaderMessage(e.message) }
        }
    }
    override fun bridgeReaderPlaying(): Boolean = bridgeSpeech.isInitialized() && bridgeTts.hasPlayback()
    override fun bridgeReaderToggle() { if (bridgeSpeech.isInitialized()) bridgeTts.toggle() }
    override fun bridgeReaderStop() { bridgeReaderJob?.cancel(); if (bridgeSpeech.isInitialized()) bridgeTts.stop() }
    override fun bridgeReaderRate(delta:Int) {
        if(!bridgeSpeech.isInitialized()||!bridgeTts.hasPlayback())return
        try {
            val rate=bridgeTts.adjustRate(delta)
            android.widget.Toast.makeText(this,"Tempo: "+rate+"% (od kolejnego fragmentu)",android.widget.Toast.LENGTH_SHORT).show()
        } catch(_:Exception) {
            android.widget.Toast.makeText(this,"Nie zmieniono tempa lektora.",android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    // Only a locally approved, one-use handoff can enter this private operation.
    private fun bridgeRunProtectedApiKey() {
        if(space!=BrowserSpace.INCOGNITO || com.phlox.tvwebbrowser.AppContext.kidsProfile)return
        val plan=BridgeProtectedKey.take()?:return
        lifecycleScope.launch {
            var filled=false
            try {
                fun eligible()=space==BrowserSpace.INCOGNITO && !isFinishing && !switchingSpace &&
                    !isFullscreen && !com.phlox.tvwebbrowser.AppContext.kidsProfile
                val focused=kotlinx.coroutines.withTimeoutOrNull(3000L){
                    while(eligible() && !hasWindowFocus())kotlinx.coroutines.delay(50)
                    eligible() && hasWindowFocus()
                }==true
                require(focused && intent.data==null && !shell.takesDpad())
                val tab=requireNotNull(openInNewTab(plan.url,controller.tabsStates.size))
                fun sameTab()=eligible() && hasWindowFocus() && controller.currentTab.value===tab &&
                    tab.incognito && !shell.takesDpad()
                val prepared=kotlinx.coroutines.withTimeoutOrNull(10000L){
                    while(sameTab()){
                        if(!tab.loading && tab.url==plan.url && tab.isWebEngineCreated){
                            val r=tab.webEngine.bridgeDocument(org.json.JSONObject()
                                .put("action","prepare_api_keys").put("expected_url",plan.url)
                                .put("origin",plan.origin).put("fields",org.json.JSONArray(plan.items.map { it.field })))
                            if(r.has("key_id"))return@withTimeoutOrNull r
                            if(r.optString("error")=="api_key_ambiguous")break
                        }else if(!tab.loading && tab.url!=plan.url && tab.url!="about:blank")break
                        kotlinx.coroutines.delay(200)
                    }
                    null
                }
                require(prepared!=null && sameTab() && tab.url==plan.url && !tab.loading &&
                    android.os.SystemClock.elapsedRealtime()<plan.expires)
                val vault=BridgeVault(this@MainActivity)
                val items=org.json.JSONArray()
                for (item in plan.items) {
                    val secret=vault.localApiKey(item.entryId,item.revision,plan.origin,plan.autoApproved)
                    items.put(org.json.JSONObject().put("field",item.field).put("secret",secret))
                }
                require(sameTab() && tab.url==plan.url && !tab.loading && android.os.SystemClock.elapsedRealtime()<plan.expires)
                val result=tab.webEngine.bridgeDocument(org.json.JSONObject()
                    .put("action","local_api_keys").put("expected_url",plan.url).put("origin",plan.origin)
                    .put("key_id",prepared.getString("key_id")).put("items",items))
                filled=result.optBoolean("filled")
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){}
            android.widget.Toast.makeText(this@MainActivity,
                if(filled)"Wypełniono klucze. Sprawdź i zakończ konfigurację lokalnie."
                else "Nie potwierdzono wypełnienia klucza. Nie ponawiaj bez sprawdzenia strony.",
                android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private suspend fun bridgeRequestLogin(a:org.json.JSONObject,out:org.json.JSONObject,
                                          tab:com.phlox.tvwebbrowser.model.BrowserTab) {
        val url=tab.url
        require(a.getString("expected_url")==url)
        val origin=BridgeVault.pageOrigin(url)
        val vault=BridgeVault(this)
        val id=a.getString("entry_id")
        val revision=a.getInt("revision")
        val mode=a.optString("mode","login")
        require(mode in listOf("login","register"))
        fun validLogin()=controller.currentTab.value===tab && tab.url==url &&
            !tab.incognito && !tab.loading && tab.isWebEngineCreated && hasWindowFocus() &&
            !shell.takesDpad() && !isFinishing && !isFullscreen && !switchingSpace &&
            space==BrowserSpace.MAIN && !com.phlox.tvwebbrowser.AppContext.kidsProfile
        require(validLogin())
        val rows=vault.list()
        val entry=(0 until rows.length()).map{rows.getJSONObject(it)}.singleOrNull{
            it.getString("id")==id && it.getInt("revision")==revision &&
                it.getString("origin")==origin && it.getString("kind")=="password"
        }?:error("vault_entry_unavailable")
        require(validLogin())
        val prepared=tab.webEngine.bridgeDocument(org.json.JSONObject()
            .put("action","prepare_login").put("expected_url",url).put("origin",origin)
            .put("has_username",entry.optString("username").isNotEmpty()).put("mode",mode))
        val plan=prepared.optString("login_id")
        if(plan.isEmpty()||!validLogin()){
            out.put("state","rejected").put("error","login_form_unavailable")
            return
        }
        val automatic=entry.optBoolean("allow_ai_fill",false)
        val deadline=android.os.SystemClock.elapsedRealtime()+30000L
        suspend fun applyLogin(requireAuto:Boolean):Boolean {
            require(validLogin() && android.os.SystemClock.elapsedRealtime()<deadline)
            val login=vault.localLogin(id,revision,origin,requireAuto)
            require(validLogin() && android.os.SystemClock.elapsedRealtime()<deadline)
            val result=tab.webEngine.bridgeDocument(org.json.JSONObject()
                .put("action","local_login").put("expected_url",url).put("origin",origin)
                .put("login_id",plan).put("mode",mode).put("username",login.username).put("password",login.password))
            return result.optBoolean("filled")
        }
        if(automatic){
            val filled=applyLogin(true)
            out.put("state",if(filled)"completed" else "input_requested")
                .put("observation",org.json.JSONObject().put("verified",filled).put("kind","vault_form_filled"))
                .put("origin",origin)
            return
        }
        fun fill(requireAuto:Boolean){
            lifecycleScope.launch{
                try{
                    kotlinx.coroutines.withTimeoutOrNull(1000L){
                        while(!hasWindowFocus())kotlinx.coroutines.delay(50)
                    }
                    val filled=applyLogin(requireAuto)
                    android.widget.Toast.makeText(this@MainActivity,
                        if(filled)"Wypełniono formularz." else "Nie potwierdzono wypełnienia formularza.",
                        android.widget.Toast.LENGTH_LONG).show()
                }catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(_:Exception){
                    android.widget.Toast.makeText(this@MainActivity,"Nie wypełniono formularza. Sprawdź stronę i wpis w sejfie.",
                        android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
        bridgeAfterAck={
            if(validLogin() && android.os.SystemClock.elapsedRealtime()<deadline){
                run{
                    val dialog=android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("TV Bridge — wypełnij logowanie?")
                        .setMessage("Wpis: "+entry.getString("name")+"\nWitryna: "+origin+
                            "\nHasło pozostaje na urządzeniu. Formularz nie zostanie wysłany automatycznie.")
                        .setNegativeButton("Anuluj",null)
                        .setPositiveButton("Wypełnij"){_,_->fill(false)}.create()
                    BridgeRuntime.showProtected(this@MainActivity,dialog)
                }
            }
        }
        out.put("state","input_requested").put("confirmation",if(automatic)"saved_entry_permission" else "local_dialog_required")
            .put("origin",origin)
    }

    private suspend fun bridgeRequestApiKeys(a:org.json.JSONObject,out:org.json.JSONObject,
                                             tab:com.phlox.tvwebbrowser.model.BrowserTab) {
        val url=tab.url
        require(a.getString("expected_url")==url)
        val origin=BridgeVault.pageOrigin(url)
        val parsed=java.net.URI(url)
        require(parsed.rawQuery==null && parsed.rawFragment==null)
        val group=a.optJSONArray("items")
        require(group==null||(!a.has("entry_id")&&!a.has("revision")&&!a.has("field")))
        val items=(if(group==null)listOf(a) else (0 until group.length()).map{group.getJSONObject(it)}).map{
            val field=it.getString("field").trim()
            require(field.length in 1..120)
            BridgeProtectedKey.Item(it.getString("entry_id"),it.getInt("revision"),field)
        }
        require(items.size in 1..8 && items.map{it.field.lowercase(java.util.Locale.ROOT)}.distinct().size==items.size)
        fun valid()=controller.currentTab.value===tab && tab.url==url && !tab.incognito &&
            !tab.loading && !isFinishing && !switchingSpace && !isFullscreen && space==BrowserSpace.MAIN &&
            !com.phlox.tvwebbrowser.AppContext.kidsProfile && hasWindowFocus() && !shell.takesDpad()
        require(valid())
        val rows=BridgeVault(this).list()
        val entries=items.map{item->
            (0 until rows.length()).map{rows.getJSONObject(it)}.singleOrNull{
                it.getString("id")==item.entryId && it.getInt("revision")==item.revision &&
                    it.getString("origin")==origin && it.getString("kind")=="api_key"
            }?:error("vault_entry_unavailable")
        }
        require(valid())
        val automatic=entries.all{it.optBoolean("allow_ai_fill",false)}
        val deadline=android.os.SystemClock.elapsedRealtime()+30000L
        bridgeAfterAck={
            if(valid() && android.os.SystemClock.elapsedRealtime()<deadline){
                if(automatic){
                    BridgeProtectedKey.offer(url,origin,items,true)
                    toggleIncognitoMode()
                }else{
                    val dialog=android.app.AlertDialog.Builder(this)
                        .setTitle("TV Bridge — wypełnij klucze API")
                        .setMessage("Witryna: "+origin+"\n"+items.zip(entries).joinToString("\n"){(item,entry)->entry.getString("name")+" → "+item.field}+
                            "\nOtworzę nową kartę prywatną. Formularz nie zostanie wysłany automatycznie.")
                        .setNegativeButton("Anuluj",null)
                        .setPositiveButton("Otwórz i wypełnij"){_,_->
                            if(controller.currentTab.value===tab && tab.url==url && !tab.loading &&
                                !isFinishing && !switchingSpace && space==BrowserSpace.MAIN &&
                                android.os.SystemClock.elapsedRealtime()<deadline){
                                BridgeProtectedKey.offer(url,origin,items,false)
                                toggleIncognitoMode()
                            }
                        }.create()
                    BridgeRuntime.showProtected(this,dialog)
                }
            }
        }
        out.put("state","input_requested").put("confirmation",if(automatic)"saved_entry_permission" else "local_dialog_required")
            .put("origin",origin).put("private_handoff",true).put("requested_fields",items.size)
    }

    private suspend fun bridgeVaultCandidates(tab:com.phlox.tvwebbrowser.model.BrowserTab,doc:org.json.JSONObject) {
        val fields=doc.optJSONObject("protected_fields")?.optJSONArray("fields")?:return
        if(fields.length()==0)return
        val origin=try{BridgeVault.pageOrigin(tab.url)}catch(_:Exception){return}
        val kinds=(0 until fields.length()).map{fields.getJSONObject(it).getString("kind")}.toSet()
        val rows=BridgeVault(this).list()
        val result=org.json.JSONArray()
        for(i in 0 until rows.length()){
            val row=rows.getJSONObject(i)
            if(row.getString("origin")!=origin||row.getString("kind") !in kinds)continue
            row.remove("username")
            result.put(row)
            if(result.length()>=20)break
        }
        doc.put("vault_candidates",result)
        while(result.length()>0&&doc.toString().toByteArray(Charsets.UTF_8).size>27500){
            result.remove(result.length()-1);doc.put("vault_candidates_limited",true)
        }
    }

    // Dispatch generated source operations before entering the large coroutine state machine.
    // Android 11 ART crashed on an expected guard rejection in the former inline case.
    private suspend fun executeBridge(command: org.json.JSONObject): org.json.JSONObject {
        val steps = command.optJSONArray("steps")
        val first = steps?.optJSONObject(0)
        if (steps != null && first != null) {
            fun isolated(action: String) = BridgeGeneratedCommands.handles(action) ||
                action in setOf("appearance.read", "appearance.patch", "browser.screenshot", "page.dom_read", "downloads.recovery", "native.filters", "native.ui", "page.zoom_fit")
            // The authenticated worker already requires standalone p15 requests. Fail closed
            // here too, before executing even the first action from a malformed batch.
            if (steps.length() > 1 && (0 until steps.length()).any {
                    isolated(steps.optJSONObject(it)?.optString("action").orEmpty()) }) {
                bridgeAfterAck = null
                return org.json.JSONObject().put("error", "invalid_standalone_action")
            }
            val action = first.optString("action")
            if (action == "page.zoom_fit")
                return executeSmartZoomBridge(first, steps.length()==1, command.optLong("local_claim_deadline",0L))
            if (action == "native.filters")
                return executeNativeFilterBridge(first, steps.length() == 1,
                    command.optLong("local_claim_deadline", 0L))
            if (action == "native.ui")
                return executeBrowserAiControl(first, steps.length() == 1,
                    command.optLong("local_claim_deadline", 0L))
            if (action == "downloads.recovery") {
                bridgeAfterAck = null
                require(steps.length() == 1 && space == BrowserSpace.MAIN &&
                    !com.phlox.tvwebbrowser.AppContext.kidsProfile && controller.currentTab.value?.incognito != true &&
                    hasWindowFocus() && BridgeRuntime.readerAllowed(this@MainActivity)) { "profile_unavailable" }
                val args = first.getJSONObject("args")
                val recovered = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    BridgeFiles(this@MainActivity).recoverPublication(args.getString("command_id"), args.getString("mode"))
                }
                return org.json.JSONObject().put("results", org.json.JSONArray().put(org.json.JSONObject()
                    .put("action", action).put("state", "completed").put("recovery", recovered)))
                    .put("remaining_steps", 0).put("stop_reason", "finished")
            }
            if (BridgeGeneratedCommands.handles(action)) return executeGeneratedBridge(first, steps.length() == 1)
            if (action == "appearance.read" || action == "appearance.patch")
                return executeAppearanceBridge(first, steps.length() == 1)
            if (action == "browser.screenshot" || action == "page.dom_read")
                return executeSafeObservationBridge(first, steps.length() == 1)
        }
        return executeBridgeLegacy(command)
    }

    private suspend fun executeSmartZoomBridge(step:org.json.JSONObject,standalone:Boolean,deadline:Long):org.json.JSONObject {
        bridgeAfterAck=null
        fun receipt(row:org.json.JSONObject)=org.json.JSONObject().put("results",org.json.JSONArray().put(row.put("action","page.zoom_fit")))
            .put("remaining_steps",0).put("stop_reason",if(row.optString("state")=="rejected")"rejected" else "finished")
        fun reject(reason:String)=receipt(org.json.JSONObject().put("state","rejected").put("error",reason))
        if(!standalone||android.os.SystemClock.elapsedRealtime()>=deadline)return reject("claim_deadline")
        if(BridgeConfig.read(this@MainActivity)?.browserAiControl!=true)return reject("browser_ai_control_disabled")
        val args=step.optJSONObject("args")?:return reject("invalid_args")
        val target=args.optString("target","auto")
        val described=target=="described"
        val exact=target in setOf("region","element")||described&&args.has("document_handle")
        val tab=controller.currentTab.value?:return reject("no_active_tab")
        val selected=if(exact||described){
            val result=org.json.JSONObject()
            if(exact){
                val bound=bridgeDocumentTarget
                if(bound==null||bound.handle!=args.optString("document_handle")||bound.tab!==tab||bound.url!=tab.url||
                    android.os.SystemClock.elapsedRealtime()>=bound.until)return reject("page_changed")
                result.put("expected_document_id",bound.documentId)
            }
            if(described){
                val query=args.opt("query")
                val role=args.opt("role")
                val position=args.opt("position")
                if(args.keys().asSequence().any { it !in setOf("target",if(exact)"document_handle"else "expected_url","query","role","position") }||
                    !args.has(if(exact)"document_handle"else "expected_url")||
                    query!=null&&(query !is String||query.length !in 2..300||query!=query.trim()||query.any { it.code<32||it.code==127 })||
                    role!=null&&role !in setOf("image","figure","heading","paragraph","section","article","main","header","footer","table","aside","nav","form","group","control","block")||
                    position!=null&&position !in setOf("left","right","top","bottom")||
                    query==null&&(role==null||position==null))return reject("invalid_args")
                if(query!=null)result.put("query",query)
                if(role!=null)result.put("role",role)
                if(position!=null)result.put("position",position)
            }else{
                val field=if(target=="region")"region_id" else "element_id"
                if(args.keys().asSequence().toSet()!=setOf("target","document_handle","snapshot_id",field)||
                    !args.optString("snapshot_id").matches(Regex("[a-f0-9]{32}")))return reject("invalid_args")
                val rawId=args.opt(field)
                if(rawId !is Int||rawId !in 1..(if(target=="region")48 else 24))return reject("invalid_args")
                result.put("snapshot_id",args.optString("snapshot_id")).put(field,rawId)
            }
            result
        }else{
            if(target !in setOf("auto","form","main")||args.keys().asSequence().any { it !in setOf("expected_url","target") }||!args.has("expected_url"))return reject("invalid_args")
            null
        }
        val expected=if(exact)tab.url else args.optString("expected_url")
        if(described&&!exact){
            val alias=if(BridgeGeneratedPage.isPage(tab.url))BridgeGeneratedPage.publicUrl(tab.url) else null
            if(!BridgeNativeAddressPolicy.currentGuard(expected,tab.url,alias))return reject("page_changed")
        }
        if(expected!=tab.url&&expected!=BridgeGeneratedPage.publicUrl(tab.url))return reject("page_changed")
        if(BridgeGeneratedPage.isPage(tab.url)&&!com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(tab.url))return reject("generated_page_isolated")
        if(!tab.isWebEngineCreated)return reject("document_unavailable")
        val engine=tab.webEngine as? com.phlox.tvwebbrowser.webengine.webview.WebViewWebEngine ?: return reject("unsupported_engine")
        fun valid()=tabsLoaded&&controller.currentTab.value===tab&&tab.isWebEngineCreated&&tab.webEngine===engine&&
            (expected==tab.url||expected==BridgeGeneratedPage.publicUrl(tab.url))&&!tab.loading&&!tab.incognito&&
            space==BrowserSpace.MAIN&&!com.phlox.tvwebbrowser.AppContext.kidsProfile&&hasWindowFocus()&&
            !switchingSpace&&!isFullscreen&&!isFinishing&&!isDestroyed&&!shell.takesDpad()&&
            BridgeRuntime.readerAllowed(this@MainActivity)&&android.os.SystemClock.elapsedRealtime()<deadline&&
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        if(!valid())return reject("document_unavailable")
        return receipt(engine.bridgeZoomFit(expected,target,selected,::valid))
    }

    private suspend fun executeBrowserAiControl(step: org.json.JSONObject, standalone: Boolean,
                                        deadline: Long): org.json.JSONObject {
        bridgeAfterAck = null
        fun receipt(row: org.json.JSONObject): org.json.JSONObject =
            org.json.JSONObject().put("results",org.json.JSONArray().put(row.put("action","native.ui")))
                .put("remaining_steps",0).put("stop_reason",if(row.optString("state")=="rejected")"rejected" else "finished")
        fun reject(reason: String) = receipt(BrowserAiControl.rejection(reason))
        if (!standalone || android.os.SystemClock.elapsedRealtime() >= deadline) return reject("claim_deadline")
        if (BridgeConfig.read(this@MainActivity)?.browserAiControl != true) return reject("browser_ai_control_disabled")
        val args=step.optJSONObject("args") ?: return reject("invalid_args")
        val uiMode=args.optString("mode")
        // Native UI is not a page click: the bar/settings can be visible.
        // Keep profile, window, protected dialogs and video safeguards.
        val tab=controller.currentTab.value
        val denial=when{
            !tabsLoaded||tab==null -> "no_active_tab"
            tab.incognito||space!=BrowserSpace.MAIN||com.phlox.tvwebbrowser.AppContext.kidsProfile -> "profile_unavailable"
            !hasWindowFocus()||isFinishing||isDestroyed||switchingSpace||isFullscreen -> "browser_unavailable"
            !BridgeRuntime.readerAllowed(this@MainActivity) -> "local_blocked"
            shell.bridgeNativeMediaActive() -> "media_active"
            shell.takesDpad()&&uiMode !in setOf("state","close","open","address") -> "browser_overlay_blocks_input"
            else -> null
        }
        if(denial!=null)return reject(denial)
        if(args.optString("mode")=="site_apply") return receipt(executeBrowserAiSiteGroup(args))
        if(uiMode=="context"||uiMode=="address_workflow"||uiMode=="address"&&args.optString("operation")=="go")
            return try { receipt(shell.bridgeAiNativeScenario(args,deadline)) }
            catch (cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
            catch (_: Exception){reject("interface_operation_unconfirmed")}
        if(uiMode=="address")return try { receipt(shell.bridgeAiAddress(args)) } catch (_: Exception) { reject("address_operation_unconfirmed") }
        if (args.optString("target") in setOf("site","site_data")) {
            val tab=controller.currentTab.value ?: return reject("no_active_tab")
            if (!tvBridge.validPage(tab.url) || args.optString("expected_url") != tab.url || tab.loading)
                return reject("site_changed")
        }
        return try { receipt(shell.bridgeAiControl(args)) }
        catch (_: Exception) { reject("interface_operation_unconfirmed") }
    }

    private fun bridgeAiSiteRevision(tab: com.phlox.tvwebbrowser.model.BrowserTab): String {
        val state=controller.currentTabState.value
        val stored=controller.findHostConfig(tab)
        val values=listOf(tab.url, state.adBlockEnabled.toString(), stored?.adblock.toString(),
            state.popupBlockLevel.toString(), stored?.popupBlockLevel.toString(), state.siteView.name,state.player.name,
            state.siteDataClearable.toString(),config.adBlockEnabled.toString(),
            BridgeSiteLeases.remaining(tab,"adblock").let { it>0 }.toString(),
            BridgeSiteLeases.remaining(tab,"popups").let { it>0 }.toString())
        return java.security.MessageDigest.getInstance("SHA-256").digest(values.joinToString("\n").toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    /** A whole site task, preserving one local confirmation for permission reductions or data clearing. */
    private suspend fun executeBrowserAiSiteGroup(args: org.json.JSONObject): org.json.JSONObject {
        fun reject(code:String)=BrowserAiControl.rejection(code)
        val allowed=setOf("mode","expected_url","expected_revision","adblock_enabled","popup_level","site_view","player",
            "clear_cookies","clear_storage","clear_cache")
        if(args.keys().asSequence().any { it !in allowed })return reject("invalid_args")
        val tab=controller.currentTab.value ?: return reject("no_active_tab")
        val url=tab.url
        if(!tvBridge.validPage(url)||url!=args.optString("expected_url")||tab.loading)return reject("site_changed")
        val host=android.net.Uri.parse(url).host ?: return reject("site_unavailable")
        val state=controller.currentTabState.value
        if(state.host!=host)return reject("site_changed")
        controller.loadHostConfig(tab)
        val revision=bridgeAiSiteRevision(tab)
        if(revision!=args.optString("expected_revision"))return reject("site_changed")
        val boolKeys=listOf("adblock_enabled","clear_cookies","clear_storage","clear_cache")
        if(boolKeys.any { args.has(it)&&args.opt(it) !is Boolean })return reject("invalid_args")
        val ads=args.opt("adblock_enabled") as? Boolean
        val popup=if(args.has("popup_level")) (args.opt("popup_level") as? Number)?.toInt()
            ?.takeIf { it in 0..3 && args.opt("popup_level").toString()==it.toString() } ?: return reject("invalid_args") else null
        val view=if(args.has("site_view")) SiteView.entries.firstOrNull { it.name==args.optString("site_view") }
            ?.takeIf { state.siteViewAvailable } ?: return reject("invalid_args") else null
        val player=if(args.has("player")) com.phlox.tvwebbrowser.model.FullscreenPlayer.entries
            .firstOrNull { it.name==args.optString("player") } ?: return reject("invalid_args") else null
        val clear=buildSet {
            if(args.optBoolean("clear_cookies"))add(com.phlox.tvwebbrowser.webengine.SiteDataKind.COOKIES)
            if(args.optBoolean("clear_storage"))add(com.phlox.tvwebbrowser.webengine.SiteDataKind.STORAGE)
            if(args.optBoolean("clear_cache"))add(com.phlox.tvwebbrowser.webengine.SiteDataKind.CACHE)
        }
        if(clear.isNotEmpty()&&!state.siteDataClearable)return reject("site_unavailable")
        if(ads==null&&popup==null&&view==null&&player==null&&clear.isEmpty())return reject("invalid_args")
        fun sameSite()=controller.currentTab.value===tab&&tab.url==url&&!tab.incognito&&
            space==BrowserSpace.MAIN&&!isFinishing&&!switchingSpace&&!isFullscreen&&!com.phlox.tvwebbrowser.AppContext.kidsProfile&&
            BridgeRuntime.browserAiControlEnabled()
        if(!sameSite()||!hasWindowFocus())return reject("site_changed")
        val confirm=(ads==false&&state.adBlockEnabled)||(popup!=null&&popup<state.popupBlockLevel)||clear.isNotEmpty()
        val out=org.json.JSONObject().put("state","site_update_requested").put("confirmation_required",confirm)
        if(confirm) {
            val deadline=android.os.SystemClock.elapsedRealtime()+30000L
            bridgeAfterAck={
                if(sameSite()&&hasWindowFocus()&&bridgeAiSiteRevision(tab)==revision&&android.os.SystemClock.elapsedRealtime()<deadline) {
                    val description=buildList {
                        ads?.let { add("AdBlock: "+(if(it)"włączony" else "wyłączony")) }
                        popup?.let { add("Wyskakujące okna, poziom: "+it) }
                        view?.let { add("Widok: "+it.name) }
                        player?.let { add("Odtwarzacz: "+it.name) }
                        if(clear.isNotEmpty())add("Wyczyść: "+clear.joinToString { it.name })
                    }
                    val dialog=android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Ustawienia witryny: "+host).setMessage(description.joinToString("\n"))
                        .setNegativeButton("Anuluj",null)
                        .setPositiveButton("Potwierdź") { _,_ ->
                            if(sameSite()&&bridgeAiSiteRevision(tab)==revision&&android.os.SystemClock.elapsedRealtime()<deadline)
                                lifecycleScope.launch {
                                    try { controller.bridgeAiApplySite(tab,ads,popup,view,player,clear,::sameSite) }
                                    catch(e:kotlinx.coroutines.CancellationException){throw e}
                                    catch(_:Exception){android.widget.Toast.makeText(this@MainActivity,"Nie potwierdzono wszystkich zmian witryny",android.widget.Toast.LENGTH_LONG).show()}
                                }
                        }.create()
                    BridgeRuntime.showProtected(this@MainActivity,dialog)
                }
            }
        } else {
            try { controller.bridgeAiApplySite(tab,ads,popup,view,player,clear,::sameSite) }
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){return reject("site_write_unconfirmed")}
        }
        return out
    }

    /** First experimental native action. It intentionally does not open or traverse dialogs. */
    private fun executeNativeFilterBridge(step: org.json.JSONObject, standalone: Boolean,
                                          deadline: Long): org.json.JSONObject {
        bridgeAfterAck = null
        val action = "native.filters"
        fun receipt(row: org.json.JSONObject, reason: String) = org.json.JSONObject()
            .put("results",org.json.JSONArray().put(row.put("action",action)))
            .put("remaining_steps",0).put("stop_reason",reason)
        fun reject(reason: String) = receipt(org.json.JSONObject()
            .put("state","rejected").put("error",reason),"rejected")
        if (!standalone || android.os.SystemClock.elapsedRealtime() >= deadline) return reject("claim_deadline")
        if (BridgeConfig.read(this@MainActivity)?.browserAiControl != true) return reject("browser_ai_control_disabled")
        bridgeProtocol15ReaderDenial(controller.currentTab.value)?.let { return reject(it) }
        val a = step.optJSONObject("args") ?: return reject("invalid_args")
        val mode = a.optString("mode")
        val keys = a.keys().asSequence().toSet()
        val service = TVBro.container.adBlock
        if (mode == "state") {
            if (keys != setOf("mode")) return reject("invalid_args")
            val state = service.status.value
            val lists = org.json.JSONArray()
            state.customSources.forEach { list ->
                lists.put(org.json.JSONObject().put("id",list.id).put("enabled",list.enabled)
                    .put("active",list.id in state.activeLists))
            }
            val status = org.json.JSONObject().put("generation",state.generation)
                .put("loaded",state.loaded).put("updating",state.updating).put("lists",lists)
            service.listOperation()?.let { operation ->
                if (operation.mode == "native_upsert") status.put("operation",org.json.JSONObject()
                    .put("id",operation.id).put("state",operation.state).put("generation",operation.generation))
            }
            return receipt(org.json.JSONObject().put("state","completed").put("status",status),"finished")
        }
        val required = setOf("mode","expected_generation","url","enabled")
        if (mode != "upsert" || (keys != required && keys != required + "list_id") ||
            a.opt("enabled") !is Boolean || a.opt("url") !is String ||
            a.opt("expected_generation") !is Number ||
            (a.has("list_id") && a.opt("list_id") !is String)) return reject("invalid_args")
        val generation = a.optLong("expected_generation",-1)
        if (generation !in 0L..2147483647L || a.getDouble("expected_generation") != generation.toDouble())
            return reject("invalid_args")
        if (android.os.SystemClock.elapsedRealtime() >= deadline) return reject("claim_deadline")
        return try {
            val requested = service.requestNativeFilterChange(generation,
                if(a.has("list_id")) a.getString("list_id") else null,a.getString("url"),a.getBoolean("enabled"))
            receipt(org.json.JSONObject().put("state","list_update_requested")
                .put("operation_id",requested.first).put("list_id",requested.second)
                .put("readback","native.filters"),"finished")
        } catch (e: IllegalArgumentException) {
            reject(if(e.message in setOf("lists_busy","generation_changed","operation_active","profile_changed","invalid_list"))
                e.message!! else "invalid_args")
        }
    }

    private fun executeGeneratedBridge(step: org.json.JSONObject, standalone: Boolean): org.json.JSONObject {
        bridgeAfterAck = null
        val tab = controller.currentTab.value
        val denial = bridgeProtocol15ReaderDenial(tab)
        return BridgeGeneratedCommands.execute(this@MainActivity, step.optString("action"),
            step.optJSONObject("args"), standalone, denial == null, tab?.url,
            BridgeEngineSelection.active == BridgeEngineSelection.CHROMIUM, denial) { newUrl, title ->
            // Always open a distinct isolated preview; never save or replace Home implicitly.
            bridgeTts.stop()
            val opened = openInNewTab(newUrl, controller.tabsStates.size)
            opened?.let { org.json.JSONObject().put("id", it.id.toString())
                .put("url", BridgeGeneratedPage.publicUrl(newUrl)).put("title", title).put("loading", it.loading) }
        }
    }

    // Publicly safe, bounded reasons; never return a page title, URL or dialog contents.
    private fun bridgeProtocol15ReaderDenial(tab: com.phlox.tvwebbrowser.model.BrowserTab?): String? = when {
        !tabsLoaded || tab == null -> "no_active_tab"
        tab.incognito || space != BrowserSpace.MAIN || com.phlox.tvwebbrowser.AppContext.kidsProfile -> "profile_unavailable"
        !hasWindowFocus() || isFinishing || isDestroyed || switchingSpace || isFullscreen -> "browser_unavailable"
        !BridgeRuntime.readerAllowed(this@MainActivity) -> "local_blocked"
        shell.takesDpad() || !shell.bridgeReaderReady() -> "browser_overlay_blocks_input"
        else -> null
    }

    /** Isolated synchronous native palette handler. Only the local OK callback can write colors. */
    private fun executeAppearanceBridge(step: org.json.JSONObject, standalone: Boolean): org.json.JSONObject {
        bridgeAfterAck = null
        val action = step.optString("action")
        fun receipt(out: org.json.JSONObject, reason: String) = org.json.JSONObject()
            .put("results", org.json.JSONArray().put(out)).put("remaining_steps", 0).put("stop_reason", reason)
        fun reject(reason: String) = receipt(org.json.JSONObject().put("action", action)
            .put("state", "rejected").put("error", reason), "rejected")
        if (!standalone) return org.json.JSONObject().put("error", "appearance_unavailable")
        val tab = controller.currentTab.value ?: return reject("no_active_tab")
        bridgeProtocol15ReaderDenial(tab)?.let { return reject(it) }
        val originalUrl = tab.url
        fun eligible() = controller.currentTab.value === tab && tab.url == originalUrl &&
            !tab.incognito && !isFinishing && !isDestroyed && space == BrowserSpace.MAIN &&
            !switchingSpace && !isFullscreen && !com.phlox.tvwebbrowser.AppContext.kidsProfile &&
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        if (!eligible() || !BridgeNativeColors.available()) return reject("appearance_unavailable")
        try {
            val profiles = BridgeColorProfiles(config.prefs)
            fun adaptiveEnabled() = BridgeAdaptiveChrome.enabled(config.prefs)
            val revision = profiles.revision(adaptiveEnabled())
            val out = org.json.JSONObject().put("action", action).put("state", "completed")
            if (action == "appearance.read") {
                val values = profiles.state().working
                val roles = org.json.JSONArray()
                BridgeColorRole.entries.forEach { role ->
                    roles.put(org.json.JSONObject().put("role", role.name)
                        .put("argb", values[role]?.let { BridgeColorProfiles.hex(it) } ?: org.json.JSONObject.NULL)
                        .put("default_argb", BridgeColorProfiles.hex(BridgeNativeColors.defaultColor(this@MainActivity, role))))
                }
                return receipt(out.put("appearance", org.json.JSONObject().put("revision", revision)
                    .put("adaptive_enabled", adaptiveEnabled()).put("roles", roles)), "finished")
            }
            val a = step.optJSONObject("args") ?: return reject("appearance_changes_invalid")
            if (a.opt("expected_revision") != revision) return reject("appearance_revision_changed")
            val entries = a.optJSONArray("changes") ?: return reject("appearance_changes_invalid")
            if (entries.length() !in 1..BridgeColorRole.entries.size) return reject("appearance_changes_invalid")
            val changes = linkedMapOf<BridgeColorRole, Int>()
            for (index in 0 until entries.length()) {
                val entry = entries.optJSONObject(index) ?: return reject("appearance_changes_invalid")
                if (entry.keys().asSequence().toSet() != setOf("role", "argb")) return reject("appearance_changes_invalid")
                val role = BridgeColorRole.entries.firstOrNull { it.name == entry.opt("role") }
                    ?: return reject("appearance_role_invalid")
                val color = entry.opt("argb") as? String ?: return reject("appearance_changes_invalid")
                if (!color.matches(Regex("#[0-9a-fA-F]{8}")) || role in changes) return reject("appearance_changes_invalid")
                changes[role] = BridgeColorProfiles.parse(color) ?: return reject("appearance_changes_invalid")
            }
            val review = changes.entries.joinToString("\n") { (role, value) ->
                getString(role.label) + ": " + BridgeColorProfiles.hex(value)
            }
            val deadline = android.os.SystemClock.elapsedRealtime() + 30_000L
            fun freshProposal() = eligible() && android.os.SystemClock.elapsedRealtime() < deadline &&
                profiles.revision(adaptiveEnabled()) == revision
            bridgeAfterAck = {
                if (freshProposal() && bridgeProtocol15ReaderDenial(tab) == null) {
                    val dialog = android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("TV Bridge — zmiana kolorów")
                        .setMessage("Zmiany ręcznej palety (bez zmiany zapisanych profili i trybu adaptacyjnego):\n\n" +
                            review + "\n\nZaczną działać po ponownym uruchomieniu przeglądarki.")
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            val applied = freshProposal() && profiles.patchWorking(revision, changes, adaptiveEnabled())
                            android.widget.Toast.makeText(this@MainActivity,
                                if (applied) "Zapisano kolory. Uruchom ponownie przeglądarkę, aby zastosować."
                                else "Nie zmieniono kolorów: ustawienia lub ekran zmieniły się.",
                                android.widget.Toast.LENGTH_LONG).show()
                        }.create()
                    BridgeRuntime.showProtected(this@MainActivity, dialog)
                }
            }
            return receipt(out.put("state", "confirmation_required")
                .put("appearance", org.json.JSONObject().put("state", "confirmation_required")
                    .put("expected_revision", revision).put("change_count", changes.size)
                    .put("restart_required_on_apply", true)), "action_boundary")
        } catch (_: Exception) {
            bridgeAfterAck = null
            return reject("action_failed_or_unavailable")
        }
    }

    // Keep the dispatcher coroutine small: each domain uses its own state machine.

    private suspend fun bridgeLegacyWorkflow(steps: org.json.JSONArray, a: org.json.JSONObject, out: org.json.JSONObject, current: () -> com.phlox.tvwebbrowser.model.BrowserTab) {
                        require(steps.length() == 1 && a.has("expected_url"))
                        val tab = current()
                        val url = a.getString("expected_url")
                        val rawUrl=tab.url
                        require(BridgeGeneratedPage.publicUrl(rawUrl)==url || rawUrl==url)
                        val initialForm=a.optJSONObject("form")
                        if(initialForm!=null)require(BridgeConfig.read(this@MainActivity)?.browserAiControl==true)
                        val items = a.getJSONArray("items")
                        require(items.length() in 1..3)
                        // Validate every item before the first mutation.
                        for (n in 0 until items.length()) {
                            val item = items.getJSONObject(n)
                            require(item.getString("action") == "click")
                            val label = item.getString("label").trim()
                            val verify = item.getString("verify_label").trim()
                            require(label.length in 1..120 && verify.length in 1..120 && !label.equals(verify, true))
                            require(item.optString("scope", "document") in listOf("document", "viewport"))
                            require(item.optInt("observe_ms", 1200) in 200..6000)
                            require(!item.has("tag") || item.getString("tag") in listOf("a","button","summary","input","div","span","li"))
                        }
                        fun sameWorkflowPage() = controller.currentTab.value === tab && tab.url == rawUrl &&
                            !tab.incognito && !tab.loading && tab.isWebEngineCreated && hasWindowFocus() &&
                            !shell.takesDpad() && !isFinishing && space == BrowserSpace.MAIN && !switchingSpace && !isFullscreen &&
                            !com.phlox.tvwebbrowser.AppContext.kidsProfile
                        require(sameWorkflowPage())
                        val deadline = android.os.SystemClock.elapsedRealtime() + 7000L
                        val ready = tab.webEngine.bridgeDocument(org.json.JSONObject().put("action", "ready").put("expected_url", url))
                        val documentId = ready.optString("document_id")
                        require(ready.optBoolean("ready") && documentId.isNotEmpty() && sameWorkflowPage())
                        val workflowRows = org.json.JSONArray()
                        var verifiedCount = 0
                        var reason = "finished"
                        val total=items.length()+(if(initialForm!=null)1 else 0)
                        if(initialForm!=null) {
                            require(initialForm.keys().asSequence().toSet()==setOf("snapshot_id","items"))
                            val fields=initialForm.getJSONArray("items")
                            require(fields.length() in 1..8 && (0 until fields.length()).all{
                                fields.getJSONObject(it).optString("action") in setOf("fill","select","check")
                            })
                            val args=org.json.JSONObject(initialForm.toString()).put("expected_url",url)
                                .put("action","form").put("expected_document_id",documentId)
                            val result=tab.webEngine.bridgeDocument(args)
                            val observed=result.optBoolean("observed") && result.optInt("remaining_items",-1)==0
                            workflowRows.put(org.json.JSONObject().put("index",0).put("state",result.optString("state","rejected")).put("observed",observed))
                            if(observed && sameWorkflowPage())verifiedCount++ else reason="form_unverified"
                        }
                        for (n in 0 until items.length()) {
                            if(reason!="finished")break
                            if (!sameWorkflowPage()) { reason = "page_or_browser_changed"; break }
                            if (android.os.SystemClock.elapsedRealtime() >= deadline) { reason = "time_budget"; break }
                            val item = items.getJSONObject(n)
                            val args = org.json.JSONObject().put("expected_url", url)
                                .put("expected_document_id", documentId).put("operation", "click")
                                .put("label", item.getString("label")).put("verify_label", item.getString("verify_label"))
                                .put("scope", item.optString("scope", "document")).put("observe_ms", item.optInt("observe_ms", 1200).coerceAtMost((deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(200L).toInt()))
                            if (item.has("tag")) args.put("tag", item.getString("tag"))
                            // Reuse the existing guarded locate and observation path; do not retry an uncertain click.
                            val command = org.json.JSONObject().put("steps", org.json.JSONArray().put(
                                org.json.JSONObject().put("action", "page.locate").put("args", args)))
                            val result = executeBridge(command)
                            val row = result.optJSONArray("results")?.optJSONObject(0)
                            val observed = row?.optJSONObject("observation")?.optBoolean("verified") == true
                            val compact = org.json.JSONObject().put("index", n+(if(initialForm!=null)1 else 0)).put("state", row?.optString("state") ?: "unavailable")
                                .put("observed", observed)
                            row?.optString("error")?.takeIf { it.isNotEmpty() }?.let { compact.put("error", it) }
                            row?.optJSONObject("observation")?.optString("kind")?.let { compact.put("observation", it) }
                            workflowRows.put(compact)
                            if (!observed) { reason = if (row?.optString("state") == "rejected") "rejected" else "effect_unverified"; break }
                            if (!sameWorkflowPage()) { reason = "page_or_browser_changed"; break }
                            val after = tab.webEngine.bridgeDocument(org.json.JSONObject().put("action", "ready").put("expected_url", url))
                            if (!sameWorkflowPage() || !after.optBoolean("ready") || after.optString("document_id") != documentId) {
                                reason = "document_changed"; break
                            }
                            verifiedCount++
                        }
                        val verified = verifiedCount == total
                        out.put("state", if (workflowRows.length() == 0) "rejected" else "input_requested")
                            .put("workflow", org.json.JSONObject().put("items", workflowRows).put("verified", verified)
                                .put("verified_items", verifiedCount).put("remaining_items", total - workflowRows.length())
                                .put("stop_reason", reason))
                            .put("observation", org.json.JSONObject().put("verified", verified)
                                .put("kind", if (verified) "workflow_verified" else reason))
    }

    private suspend fun bridgeLegacyDocument(action: String, a: org.json.JSONObject, out: org.json.JSONObject, current: () -> com.phlox.tvwebbrowser.model.BrowserTab, usable: (com.phlox.tvwebbrowser.model.BrowserTab) -> Boolean, safePage: (com.phlox.tvwebbrowser.model.BrowserTab) -> org.json.JSONObject, bindState: (com.phlox.tvwebbrowser.model.BrowserTab, org.json.JSONObject) -> org.json.JSONObject, snippets: BridgeSnippets) {
                        val tab = current()
                        require(!shell.takesDpad() && !tab.incognito && !tab.loading && tab.isWebEngineCreated) { "document_unavailable" }
                        require(a.has("expected_url")) { "expected_url_required" }
                        val request = org.json.JSONObject(a.toString()).put("action", action.substringAfter('.'))
                        if (action == "page.fill_snippet") {
                            val entry = snippets.read(a.getString("snippet_id"), a.getInt("revision"))
                            require(controller.currentTab.value === tab && tab.url == a.getString("expected_url") &&
                                !tab.loading && hasWindowFocus() && space == BrowserSpace.MAIN && !tab.incognito)
                            request.remove("snippet_id")
                            request.remove("revision")
                            request.put("text", entry.getString("text"))
                        }
                        if (action == "page.form") {
                            val items = a.getJSONArray("items")
                            require(items.length() in 1..8)
                            val resolved = org.json.JSONArray()
                            var textSize = 0
                            for (n in 0 until items.length()) {
                                val item = org.json.JSONObject(items.getJSONObject(n).toString())
                                if (item.getString("action") == "fill_snippet") {
                                    val entry = snippets.read(item.getString("snippet_id"), item.getInt("revision"))
                                    item.remove("snippet_id"); item.remove("revision")
                                    item.put("text",entry.getString("text"))
                                }
                                textSize += item.optString("text").length
                                require(textSize <= 12000) { "form_text_limit" }
                                resolved.put(item)
                            }
                            require(controller.currentTab.value === tab && (tab.url == a.getString("expected_url") || BridgeGeneratedPage.publicUrl(tab.url)==a.getString("expected_url")) &&
                                !tab.loading && hasWindowFocus() && !shell.takesDpad() && !tab.incognito &&
                                space == BrowserSpace.MAIN && !switchingSpace && !isFullscreen)
                            request.put("items",resolved)
                        }
                        val observeMs = if (action == "page.locate" && a.optString("operation") == "click")
                            a.optInt("observe_ms", if (a.optString("return_state") == "yes") 1200 else 0).coerceIn(0, 6000) else 0
                        request.remove("return_state")
                        if (observeMs > 0) request.put("observe_ms", observeMs)
                        val beforeIds = if (observeMs > 0) controller.tabsStates.map { it.id }.toSet() else emptySet()
                        val beforeUrl = tab.url
                        val beforeBlocked = tab.blockedPopups
                        val document = tab.webEngine.bridgeDocument(request)
                        if (document.has("url")) document.put("url", bridgeSafePageUrl(beforeUrl))
                        if (observeMs > 0 && (!document.has("error") ||
                                document.optString("delivery") == "unknown")) {
                            // A disconnected port can lose a click receipt after navigation. Never replay.
                            val acknowledged = !document.has("error")
                            val token = document.optString("observation_id")
                            document.remove("observation_id")
                            out.put("state", "input_requested").put("document", document)
                            val observation = org.json.JSONObject().put("verified", false)
                                .put("kind", if (acknowledged) "not_observed" else "ack_uncertain")
                            fun safeLocation(url: String): String = try {
                                val uri = android.net.Uri.parse(url)
                                if (uri.scheme in listOf("https", "http") && uri.host != null)
                                    (uri.scheme + "://" + uri.host + (if (uri.port >= 0) ":" + uri.port else "")).take(300)
                                else if (url == "about:blank") url else "other"
                            } catch (_: Exception) { "other" }
                            kotlinx.coroutines.withTimeoutOrNull(observeMs.toLong()) {
                                while (true) {
                                    if (!hasWindowFocus() || isFinishing || space != BrowserSpace.MAIN ||
                                        switchingSpace || shell.takesDpad() || isFullscreen) {
                                        observation.put("kind", "browser_state_changed")
                                        break
                                    }
                                    val active = controller.currentTab.value
                                    if (active == null || active.incognito) {
                                        observation.put("kind", "browser_state_changed"); break
                                    }
                                    val newTabs = controller.tabsStates.filter { it.id !in beforeIds && !it.incognito }
                                    if (active !== tab || newTabs.isNotEmpty()) {
                                        val candidate = newTabs.singleOrNull()
                                        if (candidate != null && active === candidate && candidate.openerTab === tab && controller.tabsStates.any { it.id == tab.id }) {
                                            observation.put("kind", "new_tab_observed").put("tab_id", candidate.id.toString())
                                                .put("origin", safeLocation(candidate.url)).put("loading", candidate.loading)
                                            // A blank popup may still be redirecting; do not inspect a new origin automatically.
                                            if (candidate.loading || candidate.url == "about:blank" || candidate.url.isBlank()) {
                                                kotlinx.coroutines.delay(100); continue
                                            }
                                        } else observation.put("kind", "tab_state_changed")
                                        break
                                    }
                                    if (tab.url != beforeUrl) {
                                        observation.put("kind", "navigation_observed").put("tab_id", tab.id.toString())
                                            .put("origin", safeLocation(tab.url)).put("loading", tab.loading)
                                        if (tab.loading) { kotlinx.coroutines.delay(100); continue }
                                        break
                                    }
                                    if (tab.loading) {
                                        observation.put("kind", "loading_observed")
                                        kotlinx.coroutines.delay(100); continue
                                    }
                                    if (tab.blockedPopups > beforeBlocked) {
                                        observation.put("kind", "popup_blocked").put("count", tab.blockedPopups-beforeBlocked); break
                                    }
                                    if (acknowledged && document.optBoolean("observed")) {
                                        observation.put("kind", if (document.optString("observation")=="new_visible_text") "new_visible_text" else "new_visible_control").put("verified", true); break
                                    }
                                    if (token.isNotEmpty() && tab.isWebEngineCreated) {
                                        val probe = tab.webEngine.bridgeDocument(org.json.JSONObject()
                                            .put("action", "probe_observation").put("expected_url", beforeUrl)
                                            .put("observation_id", token))
                                        if (probe.optBoolean("observed") && controller.currentTab.value === tab &&
                                            tab.url == beforeUrl && !tab.loading && hasWindowFocus()) {
                                            observation.put("kind", if (probe.optString("status")=="new_visible_text") "new_visible_text" else "new_visible_control").put("verified", true); break
                                        }
                                    }
                                    kotlinx.coroutines.delay(150)
                                }
                            }
                            out.put("observation", observation)
                            if (a.optString("return_state") == "yes") {
                                val active = controller.currentTab.value
                                // A different origin must be inspected in a separate authorized read.
                                if (active != null && usable(active)) {
                                    out.put("page", safePage(active))
                                    if (active === tab && tab.url == beforeUrl && !tab.loading && tab.isWebEngineCreated) {
                                        val fresh = tab.webEngine.bridgeDocument(org.json.JSONObject()
                                            .put("action", "state").put("expected_url", beforeUrl))
                                        if (!fresh.has("error") && usable(tab) && tab.url == beforeUrl && !tab.loading)
                                            out.put("after_state", bindState(tab, fresh))
                                    }
                                }
                            }
                        } else if (document.has("error")) {
                            val stage = document.optString("error_stage")
                            val delivery = document.optString("delivery")
                            val uncertain = delivery == "unknown" && action in listOf("page.locate", "page.form", "page.click", "page.fill", "page.fill_snippet", "page.select", "page.check")
                            out.put("state", if (uncertain) "input_requested" else "rejected").put("error", document.optString("error").take(100))
                            if (stage in setOf("document_url_mismatch","document_identity_mismatch","body_replaced","url_changed_during_locate","document_hidden","document_ready_again","document_port_replaced","document_port_disconnected","navigation_started","reply_timeout","reply_too_large","post_message_failed")) out.put("error_stage",stage)
                            if (delivery in setOf("unknown","not_dispatched")) out.put("delivery",delivery)
                        } else {
                            out.put("document", document)
                            if (action in listOf("page.locate", "page.form", "page.click", "page.fill", "page.fill_snippet", "page.select", "page.check")) out.put("state", "input_requested")
                        }
    }

    private suspend fun bridgeLegacyCopy(a: org.json.JSONObject, out: org.json.JSONObject, current: () -> com.phlox.tvwebbrowser.model.BrowserTab, usable: (com.phlox.tvwebbrowser.model.BrowserTab) -> Boolean) {
                        require(BridgeConfig.read(this@MainActivity)?.browserAiControl == true)
                        val tab=current()
                        require(usable(tab)&&!tab.loading&&tab.isWebEngineCreated&&BridgeRuntime.readerAllowed(this@MainActivity))
                        val original=tab.url
                        val text=a.getString("text")
                        require(text.isNotBlank()&&text.length<=4000)
                        val found=tab.webEngine.bridgeDocument(org.json.JSONObject().put("action","copy_fragment")
                            .put("expected_url",original).put("text",text).put("select",a.optBoolean("select",false)))
                        require(!found.has("error")&&usable(tab)&&tab.url==original&&!tab.loading)
                        val verified=found.getString("text")
                        require(verified.isNotBlank()&&verified.length<=4000)
                        copyToClipboard(verified)
                        out.put("copied_chars",verified.length).put("selected",found.optBoolean("selected"))
    }

    private suspend fun bridgeLegacyMedia(action: String, a: org.json.JSONObject, out: org.json.JSONObject, current: () -> com.phlox.tvwebbrowser.model.BrowserTab) {
                        require(a.has("expected_url"))
                        val tab = current()
                        val aiEnabled=BridgeConfig.read(this@MainActivity)?.browserAiControl == true
                        val extra=action in setOf("media.configure","media.pip","media.download")
                        if(extra)require(aiEnabled)
                        if(aiEnabled && shell.bridgeNativeMediaActive()) {
                            require(BridgeRuntime.readerAllowed(this@MainActivity) && !tab.incognito &&
                                tab.url==a.getString("expected_url")) { "media_unavailable" }
                            val native=if(action=="media.pip") {
                                val currentPlayer=shell.bridgeNativeMedia("media.status",a) ?: error("media_unavailable")
                                require(currentPlayer.optJSONObject("media")?.optBoolean("pip_available")==true) { "pip_unavailable" }
                                val expected=tab.url
                                bridgeAfterAck={
                                    if(controller.currentTab.value===tab && tab.url==expected && hasWindowFocus() &&
                                        BridgeRuntime.readerAllowed(this@MainActivity) && shell.bridgeNativeMediaActive())
                                        lifecycleScope.launch { shell.bridgeNativeMedia(action,a) }
                                }
                                org.json.JSONObject().put("requested",true)
                            } else shell.bridgeNativeMedia(action,a) ?: error("media_unavailable")
                            if(native.has("error")) {
                                out.put("state","rejected").put("error",native.getString("error"))
                            } else if(native.optBoolean("requested")) {
                                out.put("state","input_requested")
                            } else {
                                out.put("media",native.getJSONObject("media"))
                                    .put("observation",org.json.JSONObject().put("verified",native.optBoolean("verified")).put("kind","media_state"))
                                if(action!="media.status")out.put("state","input_requested")
                            }
                        } else {
                        require(!extra) { "media_operation_unavailable" }
                        require((isFullscreen || !shell.takesDpad()) && !tab.incognito && !tab.loading && tab.isWebEngineCreated)
                        val media = tab.webEngine as? com.phlox.tvwebbrowser.webengine.MediaPlaybackSupport
                            ?: error("media_unsupported")
                        val before = media.mediaState.value ?: error("media_unavailable")
                        val started = android.os.SystemClock.elapsedRealtime()
                        val target = a.optInt("position_seconds", 0).toDouble()
                        when (action) {
                            "media.play" -> media.resumePlayback()
                            "media.pause" -> media.pausePlayback()
                            "media.seek" -> {
                                require(!before.live && before.duration != null && target <= before.duration!!)
                                media.seekTo(target)
                            }
                        }
                        fun matches(state: com.phlox.tvwebbrowser.webengine.MediaState): Boolean {
                            if (state.source != before.source) return false
                            return when (action) {
                                "media.play" -> state.playing
                                "media.pause" -> !state.playing
                                "media.seek" -> state.at >= started && kotlin.math.abs(state.positionAt(android.os.SystemClock.elapsedRealtime()) - target) <= 2.0
                                else -> true
                            }
                        }
                        val observed = if (action == "media.status") before else kotlinx.coroutines.withTimeoutOrNull(2500L) {
                            var state = media.mediaState.value
                            while (state == null || !matches(state)) {
                                kotlinx.coroutines.delay(100)
                                state = media.mediaState.value
                            }
                            state
                        }
                        require(controller.currentTab.value === tab && tab.url == a.getString("expected_url") && !tab.loading)
                        val state = observed ?: media.mediaState.value
                        if (state != null && state.source == before.source) {
                            val position = state.positionAt(android.os.SystemClock.elapsedRealtime())
                            out.put("media", org.json.JSONObject().put("playing", state.playing)
                                .put("position_seconds", if (position.isFinite()) position else org.json.JSONObject.NULL)
                                .put("duration_seconds", state.duration?.takeIf { it.isFinite() } ?: org.json.JSONObject.NULL)
                                .put("fullscreen", state.fullscreen).put("muted", state.muted).put("live", state.live))
                        }
                        if (action != "media.status") out.put("state", "input_requested")
                        out.put("observation", org.json.JSONObject().put("verified", observed != null).put("kind", "media_state"))
                        }
    }

    private suspend fun bridgeLegacyTabs(steps: org.json.JSONArray, a: org.json.JSONObject, out: org.json.JSONObject) {
                        require(steps.length()==1 && BridgeConfig.read(this@MainActivity)?.browserAiControl==true)
                        val mode=a.getString("mode")
                        require(mode in setOf("close","pin","unpin","reorder"))
                        val items=a.getJSONArray("items")
                        require(items.length() in 1..25)
                        val before=controller.tabsStates.toList()
                        val plan=ArrayList<Pair<com.phlox.tvwebbrowser.model.BrowserTab,String>>()
                        val ids=HashSet<Long>()
                        for(n in 0 until items.length()) {
                            val item=items.getJSONObject(n)
                            val tab=before.getOrNull(item.getInt("index")) ?: error("tab_not_found")
                            val url=item.getString("tab_url")
                            require(tab.id!=0L && tab.id.toString()==item.getString("id") &&
                                ids.add(tab.id) && !tab.incognito && BridgeGeneratedPage.publicUrl(tab.url)==url) { "tab_changed" }
                            if(mode=="close")require(!tab.pinned) { "tab_pinned" }
                            plan+=tab to url
                        }
                        val applied=org.json.JSONArray()
                        out.put("applied",applied)
                        if(mode=="reorder"){
                            val ordered=plan.map{it.first}
                            require(before.size==ordered.size && controller.commitTabMove(before,ordered)) { "tab_order_changed" }
                            ordered.forEach { applied.put(it.id.toString()) }
                        }else for((tab,url) in plan){
                            if(tab !in controller.tabsStates || tab.incognito || BridgeGeneratedPage.publicUrl(tab.url)!=url ||
                                mode=="close"&&tab.pinned){
                                out.put("state","rejected").put("error","tab_changed");break
                            }
                            if(mode=="close")controller.closeTab(tab)
                            else if(tab.pinned!=(mode=="pin"))controller.setTabPinned(tab,mode=="pin")
                            if(if(mode=="close")tab in controller.tabsStates else tab.pinned!=(mode=="pin")){
                                out.put("state","rejected").put("error","tab_write_unconfirmed");break
                            }
                            applied.put(tab.id.toString())
                        }
                        controller.awaitBridgeTabPersistence()
    }

    private suspend fun bridgeLegacyBookmarks(steps: org.json.JSONArray, a: org.json.JSONObject, out: org.json.JSONObject, folder: suspend (Long) -> Long) {
        val favorites = TVBro.container.data.favorites
                        require(steps.length()==1 && BridgeConfig.read(this@MainActivity)?.browserAiControl == true)
                        val mode=a.getString("mode")
                        require(mode in setOf("move","delete","reorder"))
                        val items=a.getJSONArray("items")
                        require(items.length() in 1..25 && (mode!="delete") == a.has("folder_id"))
                        val destination=if(mode!="delete") folder(a.getString("folder_id").toLong()) else null
                        val plan=ArrayList<Triple<com.phlox.tvwebbrowser.model.FavoriteItem,String,Long>>()
                        val ids=HashSet<Long>()
                        for(n in 0 until items.length()) {
                            val obj=items.getJSONObject(n)
                            require(obj.keys().asSequence().toSet()==setOf("id","expected_title","expected_folder_id"))
                            val id=obj.getString("id").toLong()
                            require(ids.add(id))
                            val item=favorites.get(id) ?: error("bookmark_not_found")
                            val title=obj.getString("expected_title")
                            val parent=obj.getString("expected_folder_id").toLong()
                            require(item.title.orEmpty()==title && favorites.folderOf(item)==parent) { "bookmark_changed" }
                            if(mode=="delete")require(!item.isFolder || favorites.children(item.id).isEmpty()) { "folder_not_empty" }
                            if(mode=="move" && item.isFolder) {
                                require(destination!=com.phlox.tvwebbrowser.data.FavoritesRepository.HOME_PAGE)
                                var ancestor=requireNotNull(destination)
                                val visited=HashSet<Long>()
                                while(ancestor!=com.phlox.tvwebbrowser.data.FavoritesRepository.ROOT && ancestor!=com.phlox.tvwebbrowser.data.FavoritesRepository.HOME_PAGE) {
                                    require(ancestor!=item.id && visited.add(ancestor)) { "invalid_folder_move" }
                                    ancestor=favorites.folderOf(favorites.get(ancestor) ?: error("folder_not_found"))
                                }
                            }
                            plan+=Triple(item,title,parent)
                        }
                        val applied=org.json.JSONArray()
                        out.put("applied",applied)
                        if(mode=="reorder") {
                            val dest=requireNotNull(destination)
                            val before=favorites.children(dest)
                            require(plan.all { it.third==dest } && before.map{it.id}.toSet()==ids) { "bookmark_order_changed" }
                            // The native UI always puts folders before links.
                            val ordered=plan.map{it.first}
                            require(ordered==ordered.sortedByDescending{it.isFolder}) { "folders_must_precede_links" }
                            for((index,item) in ordered.withIndex()) {
                                val current=favorites.children(dest)
                                val at=current.indexOfFirst{it.id==item.id}
                                if(current.map{it.id}.toSet()!=ids || at<0 ||
                                    current[at].title.orEmpty()!=plan[index].second) {
                                    out.put("state","rejected").put("error","bookmark_order_changed");break
                                }
                                if(at!=index && !favorites.move(current[at],index-at)) {
                                    out.put("state","rejected").put("error","bookmark_order_unconfirmed");break
                                }
                                if(favorites.children(dest).getOrNull(index)?.id!=item.id) {
                                    out.put("state","rejected").put("error","bookmark_order_unconfirmed");break
                                }
                                applied.put(item.id.toString())
                            }
                            if(favorites.children(dest).map{it.id}!=ordered.map{it.id})
                                out.put("state","rejected").put("error","bookmark_order_unconfirmed")
                        } else for((item,title,parent) in plan) {
                            val live=favorites.get(item.id)
                            if(live==null||live.title.orEmpty()!=title||favorites.folderOf(live)!=parent||
                                mode=="delete"&&live.isFolder&&favorites.children(live.id).isNotEmpty()) {
                                out.put("state","rejected").put("error","bookmark_changed"); break
                            }
                            try {
                                if(mode=="move"){
                                    if(!favorites.moveTo(live,requireNotNull(destination))) {
                                        out.put("state","rejected").put("error","invalid_folder_move"); break
                                    }
                                    require(favorites.get(live.id)?.let { favorites.folderOf(it)==destination }==true)
                                } else {
                                    favorites.delete(live)
                                    require(favorites.get(live.id)==null)
                                }
                                applied.put(live.id.toString())
                            } catch(e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (_: Exception) { out.put("state","rejected").put("error","bookmark_write_unconfirmed"); break }
                        }
    }

    private suspend fun bridgeLegacyZoom(a: org.json.JSONObject, out: org.json.JSONObject, tab: com.phlox.tvwebbrowser.model.BrowserTab) {
        val expected=tab.url
        val value=kotlinx.coroutines.CompletableDeferred<Int>()
        when(a.getString("direction")){
            "in" -> controller.zoomIn(tab){value.complete(it)}
            "out" -> controller.zoomOut(tab){value.complete(it)}
            else -> error("invalid_direction")
        }
        out.put("state","zoom_requested")
        val measured=kotlinx.coroutines.withTimeoutOrNull(1800L){value.await()}
        if(measured!=null && controller.currentTab.value===tab && tab.url==expected && measured>0)
            out.put("zoom_percent",measured).put("observation",org.json.JSONObject().put("verified",true).put("kind","zoom_percent_observed"))
    }

    private suspend fun executeBridgeLegacy(command: org.json.JSONObject): org.json.JSONObject {
        bridgeAfterAck = null
        require(space == BrowserSpace.MAIN && !com.phlox.tvwebbrowser.AppContext.kidsProfile) { "profile_unavailable" }
        val steps = command.getJSONArray("steps")
        require(steps.length() in 1..8)
        val results = org.json.JSONArray()
        command.put("local_partial_results", results)
        var stopReason = "finished"
        fun current() = requireNotNull(controller.currentTab.value) { "no_tab" }
        fun checkUrl(url: String): String {
            require(tvBridge.validPage(url)) { "invalid_url" }
            return url
        }
        fun page(tab: com.phlox.tvwebbrowser.model.BrowserTab) = org.json.JSONObject()
            .put("id", tab.id.toString()).put("url", BridgeGeneratedPage.publicUrl(tab.url))
            .put("title", tab.title.take(300)).put("loading", tab.loading)
        fun bindState(tab: com.phlox.tvwebbrowser.model.BrowserTab, doc: org.json.JSONObject): org.json.JSONObject {
            doc.put("url", bridgeSafePageUrl(tab.url))
            val id = doc.optString("document_id")
            if (id.matches(Regex("[a-f0-9]{32}")) && doc.optBoolean("ready") && controller.currentTab.value === tab && !tab.loading) {
                val handle = java.util.UUID.randomUUID().toString().replace("-", "")
                bridgeDocumentTarget = BridgeDocumentTarget(handle, tab, tab.url, id, android.os.SystemClock.elapsedRealtime() + 60000)
                doc.put("document_handle", handle)
            }
            return doc
        }
        fun safePage(tab: com.phlox.tvwebbrowser.model.BrowserTab) = page(tab).put("url", bridgeSafePageUrl(tab.url))
        fun usable(tab: com.phlox.tvwebbrowser.model.BrowserTab) = controller.currentTab.value === tab &&
            !tab.incognito && hasWindowFocus() && !shell.takesDpad() && !isFinishing &&
            space == BrowserSpace.MAIN && !switchingSpace && !isFullscreen &&
            !com.phlox.tvwebbrowser.AppContext.kidsProfile
        val favorites = TVBro.container.data.favorites
        val history = TVBro.container.mainData.history
        val downloads = TVBro.container.mainData.downloads
        val sessions = BridgeSessions(this)
        val snippets = BridgeSnippets(this)
        fun bookmark(item: com.phlox.tvwebbrowser.model.FavoriteItem) = org.json.JSONObject()
            .put("id", item.id.toString()).put("folder_id", favorites.folderOf(item).toString())
            .put("title", item.title.orEmpty().take(300)).put("url", item.url?.take(2048) ?: org.json.JSONObject.NULL)
            .put("is_folder", item.isFolder)
        suspend fun folder(id: Long): Long {
            require(favorites.existingFolder(id) == id) { "folder_not_found" }
            return id
        }
        for (i in 0 until steps.length()) {
            if (android.os.SystemClock.elapsedRealtime() >= command.optLong("local_claim_deadline", Long.MAX_VALUE)) {
                stopReason = "claim_deadline"; break
            }
            val step = steps.getJSONObject(i)
            val action = step.getString("action")
            if (!tabsLoaded || space != BrowserSpace.MAIN || switchingSpace ||
                (!hasWindowFocus() && action !in setOf("page.current", "tabs.list")) || isFinishing || (isFullscreen && action !in
                    listOf("media.status", "media.play", "media.pause", "media.seek", "media.exit_fullscreen","media.configure","media.pip","media.download"))) {
                stopReason = "browser_unavailable"; break
            }
            val a = org.json.JSONObject(step.optJSONObject("args")?.toString() ?: "{}")
            val out = org.json.JSONObject().put("action", action)
            BridgeEngineSelection.logTestAction(action, "start")
            try {
                if (action == "tabs.open") require(!a.has("background") || a.opt("background") is Boolean)
                val preserveDomChrome = shell is TvShell && action in setOf("page.click","page.fill","page.fill_snippet","page.select","page.check","page.form","page.workflow","page.locate")
                val backgroundTab = action == "tabs.open" && a.optBoolean("background", false)
                if (!backgroundTab && action in setOf("page.open", "page.open_state", "page.back", "page.forward",
                        "page.reload", "page.reload_state", "page.home", "page.open_html",
                        "page.scroll", "page.click_cursor", "page.zoom", "page.click", "page.fill",
                        "page.fill_snippet", "page.select", "page.check", "page.form", "page.workflow",
                        "page.locate", "tabs.open", "tabs.open_state", "tabs.select", "tabs.close")) {
                    // DOM input has its own isolated transport and needs no physical focus change.
                    // Preserve the user's explicit page/chrome mode; reject protected overlays.
                    val ready = if (preserveDomChrome) shell.bridgeBackgroundCloseAllowed()
                    else kotlinx.coroutines.withTimeoutOrNull(1200L) {
                        var state = shell.bridgePreparePageInput()
                        while (state == "closing") {
                            kotlinx.coroutines.delay(25)
                            state = shell.bridgePreparePageInput()
                        }
                        state == "ready"
                    } == true
                    require(ready) { "browser_overlay_blocks_input" }
                }
                if (BridgeGeneratedPage.isPage(controller.currentTab.value?.url)) {
                    val localDocument = com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(controller.currentTab.value?.url) &&
                        BridgeConfig.read(this@MainActivity)?.browserAiControl == true
                    val documentAction = action in setOf("page.state","page.inspect","page.controls","page.read",
                        "page.locate","page.click","page.fill","page.select","page.check","page.form","page.workflow","page.copy")
                    val snippetForm = action == "page.form" && a.optJSONArray("items")?.let { items ->
                        (0 until items.length()).any { items.optJSONObject(it)?.optString("action") == "fill_snippet" }
                    } == true
                    require(action in setOf("page.current","tabs.list","tabs.select","tabs.close","page.open_html",
                        "page.open","tabs.open","tabs.open_state","page.back","page.home","page.reload","page.stop","page.scroll","page.zoom","page.click_cursor",
                        "generated.info","generated.read","generated.replace","appearance.read","appearance.patch") ||
                        (localDocument && documentAction && !snippetForm) ||
                        (localDocument && action in setOf("bookmarks.list","bookmarks.add","bookmarks.folder",
                            "tabs.batch","bookmarks.update","bookmarks.delete","bookmarks.batch","bookmarks.open","history.list",
                            "history.open","history.delete","downloads.list","downloads.show"))) { "generated_page_isolated" }
                }
                if (a.has("document_handle")) {
                    require(action in setOf("page.locate","page.click","page.controls","page.inspect","page.form","page.fill","page.fill_snippet","page.select","page.check") && !a.has("expected_url"))
                    val target = bridgeDocumentTarget
                    if (target == null || target.handle != a.optString("document_handle") ||
                        target.tab !== current() || target.url != current().url ||
                        android.os.SystemClock.elapsedRealtime() >= target.until || !usable(target.tab) || target.tab.loading) {
                        out.put("state", "rejected").put("error", "page_changed")
                            .put("error_stage", "native_document_handle_expired").put("delivery", "not_dispatched")
                        results.put(out); stopReason = "rejected"; break
                    }
                    a.put("expected_url", target.url).put("expected_document_id", target.documentId).remove("document_handle")
                } else if (a.has("expected_url") && action != "page.wait_ready" &&
                    current().url != a.getString("expected_url") && BridgeGeneratedPage.publicUrl(current().url) != a.getString("expected_url")) {
                    out.put("state", "rejected").put("error", "page_changed")
                        .put("error_stage", "native_url_mismatch").put("delivery", "not_dispatched")
                    results.put(out); stopReason = "rejected"; break
                }
                when (action) {
                    "page.current" -> {
                        val tab = current()
                        out.put("page", page(tab))
                        if (!tab.incognito && !com.phlox.tvwebbrowser.AppContext.kidsProfile)
                            out.put("lifecycle_diagnostics", BridgeEngineSelection.lifecycleDiagnostics())
                    }
                    "adblock.status", "adblock.metrics", "adblock.explain", "adblock.test.begin", "adblock.test.end", "adblock.configure", "adblock.lists.change", "adblock.measure.begin", "adblock.measure.end" -> {
                        val tab = current()
                        require(a.has("expected_url") && usable(tab) && tvBridge.validPage(tab.url)) { "page_unavailable" }
                        require(!tab.loading) { "page_loading" }
                        val native = com.phlox.tvwebbrowser.browser.adblock.BridgeRustNative
                        val host = requireNotNull(BridgeAdStats.siteHost(android.net.Uri.parse(tab.url))) { "invalid_host" }
                        fun scopeHost(): String? = when(a.getString("scope")) {
                            "normal_profile_session" -> null
                            "normal_profile_site" -> host
                            else -> error("invalid_scope")
                        }
                        when (action) {
                            "adblock.status" -> out.put("status", BridgeAdStats.filterStatus())
                                .put("modules", BridgeAdStats.modules(host))
                                .put("site_enabled",controller.isAdBlockEnabled(tab))
                                .put("renderer",BridgeEngineSelection.active)
                                .put("scriptlet_coverage","known_main_frame_navigation_experimental")
                                .put("service_worker_coverage",if(BridgeEngineSelection.active==BridgeEngineSelection.CHROMIUM)
                                    "dedicated_interception_not_enabled_missing_reliable_initiator"
                                    else "webrequest_observed_only_worker_coverage_unverified")
                                .put("request_context_limitations",org.json.JSONObject()
                                    .put("worker_initiator_verified",false)
                                    .put("worker_cache_responses_verified",false)
                                    .put("full_ubo_parity",false))
                            "adblock.metrics" -> out.put("metrics",BridgeAdStats.snapshot(tab))
                                .put("measurement",BridgeAdMeasure.snapshot(host,BridgeAdStats.revision(),TVBro.container.adBlock.status.value.generation))
                                .put("blocked_callbacks",tab.blockedAds)
                                .put("blocked_popups",tab.blockedPopups)
                                .put("modules",BridgeAdStats.modules(host))
                                .put("generation",TVBro.container.adBlock.status.value.generation)
                            "adblock.explain" -> {
                                require(native.ready) { "engine_not_ready" }
                                val url = a.getString("request_url")
                                val uri = android.net.Uri.parse(url)
                                require(url.length in 1..4096 && uri.scheme in setOf("https","http") &&
                                    !uri.host.isNullOrBlank() && uri.userInfo == null) { "invalid_request_url" }
                                val type = a.getString("resource_type")
                                require(type in setOf("document","subdocument","script","image","stylesheet","font",
                                    "media","xmlhttprequest","object","ping","websocket","other")) { "invalid_resource_type" }
                                val method = a.optString("method","GET")
                                require(method in setOf("GET","HEAD","POST","PUT","PATCH","DELETE","OPTIONS")) { "invalid_method" }
                                val result = native.explain(url,tab.url,type,method)
                                if (result.has("error")) out.put("error",result.optString("error"))
                                else {
                                    val enabled = controller.isAdBlockEnabled(tab) && BridgeAdStats.moduleEnabled(BridgeAdStats.NETWORK,android.net.Uri.parse(tab.url))
                                    out.put("decision",org.json.JSONObject()
                                        .put("network_rule_block",result.optBoolean("blocked"))
                                        .put("exception",result.optBoolean("exception"))
                                        .put("important",result.optBoolean("important"))
                                        .put("redirect_available",!result.isNull("redirect"))
                                        .put("rewrite_available",!result.isNull("rewritten_url"))
                                        .put("network_module_effective",enabled)
                                        .put("would_block_in_model",enabled && result.optBoolean("blocked"))
                                        .put("coverage","synthetic_request_not_observed_browser_action"))
                                }
                            }
                            "adblock.measure.begin" -> {
                                require(steps.length()==1)
                                val generation=TVBro.container.adBlock.status.value.generation
                                val revision=BridgeAdStats.revision()
                                require(generation==a.getLong("expected_generation") && revision==a.getLong("expected_revision"))
                                val id=BridgeAdMeasure.begin(host,a.getInt("duration_seconds"),revision,generation)
                                out.put("measurement_id",id).put("measurement",BridgeAdMeasure.snapshot(host,revision,generation))
                            }
                            "adblock.measure.end" -> {
                                require(steps.length()==1)
                                require(BridgeAdMeasure.end(host,a.getString("measurement_id"))) { "measurement_changed" }
                                out.put("measurement",BridgeAdMeasure.snapshot(host,BridgeAdStats.revision(),TVBro.container.adBlock.status.value.generation))
                            }
                            "adblock.lists.change" -> {
                                require(steps.length()==1)
                                val mode=a.getString("mode")
                                val id=if(a.has("list_id")) a.getString("list_id") else null
                                val choice=if(a.has("enabled")) a.getString("enabled") else null
                                require(choice==null || choice in setOf("on","off"))
                                val operationId=TVBro.container.adBlock.requestListOperation(
                                    a.getLong("expected_generation"),mode,id,choice?.let { it=="on" })
                                out.put("state","list_update_requested").put("operation_id",operationId)
                                    .put("readback","adblock.status")
                            }
                            "adblock.configure" -> {
                                require(steps.length()==1)
                                val target = scopeHost()
                                val mode = a.getString("mode")
                                require(mode in setOf("set","reset") && (a.has("mask") == (mode=="set")))
                                BridgeAdStats.configure(a.getLong("expected_revision"),target,if(mode=="set") a.getInt("mask") else null)
                                out.put("modules",BridgeAdStats.modules(host)).put("saved",true).put("reload_required",true)
                            }
                            "adblock.test.begin" -> {
                                require(steps.length()==1)
                                val id = BridgeAdStats.beginTest(a.getLong("expected_revision"),a.getInt("mask"),a.getInt("duration_seconds"),scopeHost())
                                out.put("test_id",id).put("modules",BridgeAdStats.modules(host))
                                    .put("reload_required",true).put("automatic_restore",true)
                            }
                            "adblock.test.end" -> {
                                require(steps.length()==1)
                                require(BridgeAdStats.endTest(a.getString("test_id"),a.getLong("expected_revision"),scopeHost())) { "test_revision_changed" }
                                out.put("modules",BridgeAdStats.modules(host)).put("reload_required",true)
                            }
                        }
                    }
                    "browser.site_settings" -> {
                        val tab = current()
                        require(!tab.incognito && tvBridge.validPage(tab.url))
                        val host = requireNotNull(android.net.Uri.parse(tab.url).host)
                        val state = controller.currentTabState.value
                        require(state.host == host)
                        val saved = controller.findHostConfig(tab)
                        out.put("settings", org.json.JSONObject().put("host", host)
                            .put("adblock_enabled", controller.isAdBlockEnabled(tab))
                            .put("temporary_adblock_seconds", BridgeSiteLeases.remaining(tab,"adblock"))
                            .put("temporary_popup_seconds", BridgeSiteLeases.remaining(tab,"popups"))
                            .put("adblock_override", saved?.adblock ?: org.json.JSONObject.NULL)
                            .put("global_adblock_enabled", config.adBlockEnabled)
                            .put("tracking_protection", config.trackingProtection)
                            .put("popup_block_level", saved?.popupBlockLevel ?: com.phlox.tvwebbrowser.model.HostConfig.DEFAULT_BLOCK_POPUPS_VALUE)
                            .put("effective_popup_block_level", if (BridgeSiteLeases.remaining(tab,"popups") > 0) com.phlox.tvwebbrowser.model.HostConfig.POPUP_BLOCK_NONE else saved?.popupBlockLevel ?: com.phlox.tvwebbrowser.model.HostConfig.DEFAULT_BLOCK_POPUPS_VALUE)
                            .put("blocked_ads", tab.blockedAds).put("blocked_popups", tab.blockedPopups)
                            .put("site_revision", bridgeAiSiteRevision(tab)).put("site_zoom_percent",controller.bridgeStoredPageZoom(tab) ?: org.json.JSONObject.NULL)
                            .put("site_view", state.siteView.name).put("site_view_available", state.siteViewAvailable)
                            .put("site_view_is_default", state.siteViewIsDefault).put("player", state.player.name)
                            .put("player_is_default", state.playerIsDefault).put("site_data_clearable", state.siteDataClearable)
                            .put("engine", BridgeEngineSelection.active)
                            .put("webview_provider_version", if (BridgeEngineSelection.active == BridgeEngineSelection.CHROMIUM) BridgeEngineSelection.providerVersion() ?: org.json.JSONObject.NULL else org.json.JSONObject.NULL)
                            .put("engine_tracking_protection_supported", BridgeEngineSelection.active == BridgeEngineSelection.GECKO)
                            .put("adblock_modules", BridgeAdStats.modules(BridgeAdStats.siteHost(android.net.Uri.parse(tab.url))))
                            .put("adblock_diagnostics", BridgeAdStats.snapshot(tab))
                            .put("filter_status", BridgeAdStats.filterStatus()))
                    }
                    "browser.request_temporary_permission" -> {
                        require(steps.length() == 1 && a.has("expected_url"))
                        val tab = current()
                        val url = tab.url
                        val origin = BridgeVault.pageOrigin(url)
                        val policy = a.getString("policy")
                        val mode = a.getString("mode")
                        val duration = a.optInt("duration_seconds",300)
                        require(policy in listOf("adblock","popups") && mode in listOf("allow","revoke") &&
                            duration in 30..900 && (mode=="allow" || !a.has("duration_seconds")))
                        fun validSite() = controller.currentTab.value === tab && tab.url == url &&
                            !tab.incognito && !tab.loading && !isFinishing && space == BrowserSpace.MAIN &&
                            !switchingSpace && !isFullscreen && !com.phlox.tvwebbrowser.AppContext.kidsProfile
                        require(validSite() && hasWindowFocus() && !shell.takesDpad())
                        val deadline = android.os.SystemClock.elapsedRealtime() + 30000L
                        bridgeAfterAck = {
                            if (validSite() && hasWindowFocus() && !shell.takesDpad() &&
                                android.os.SystemClock.elapsedRealtime() < deadline) {
                                val subject = if (policy=="adblock") "reklamy" else "wyskakujące okna"
                                val message = if(mode=="allow") "Zezwolić na $subject w tej karcie na $duration s?\n$origin\nZapisane ustawienia pozostaną bez zmian."
                                    else "Zakończyć tymczasowy wyjątek dla $subject?\n$origin"
                                val dialog = android.app.AlertDialog.Builder(this)
                                    .setTitle("TV Bridge — tymczasowe uprawnienie")
                                    .setMessage(message).setNegativeButton("Anuluj",null)
                                    .setPositiveButton("Potwierdź") { _, _ ->
                                        if(validSite() && android.os.SystemClock.elapsedRealtime() < deadline) {
                                            if(mode=="allow") BridgeSiteLeases.grant(tab,origin,policy,duration)
                                            else BridgeSiteLeases.clear(tab,policy)
                                            // Only change future policy decisions. Never reload a possibly edited form.
                                            controller.bridgeRefreshSitePolicy()
                                            if(mode=="allow") lifecycleScope.launch {
                                                kotlinx.coroutines.delay(duration*1000L+100L)
                                                controller.bridgeRefreshSitePolicy()
                                            }
                                        }
                                    }.create()
                                BridgeRuntime.showProtected(this, dialog)
                            }
                        }
                        out.put("state","input_requested").put("confirmation","local_dialog_required")
                            .put("origin",origin).put("policy",policy).put("mode",mode)
                            .put("duration_seconds",if(mode=="allow") duration else 0)
                    }
                    "browser.request_site_permission" -> {
                        require(steps.length() == 1 && a.has("expected_url"))
                        val tab = current()
                        val url = tab.url
                        require(!tab.incognito && !tab.loading && !shell.takesDpad() && tvBridge.validPage(url))
                        val host = requireNotNull(android.net.Uri.parse(url).host)
                        val kind = a.getString("policy")
                        val mode = a.getString("mode")
                        require(kind in listOf("adblock", "popups") && mode in listOf("allow", "restore_default"))
                        val prior = controller.loadHostConfig(tab)
                        val priorAds = prior?.adblock
                        val priorPopups = prior?.popupBlockLevel
                        val priorGlobal = config.adBlockEnabled
                        fun sameSite() = controller.currentTab.value === tab && tab.url == url &&
                            !tab.incognito && !tab.loading && !isFinishing && space == BrowserSpace.MAIN &&
                            !switchingSpace && !isFullscreen && !com.phlox.tvwebbrowser.AppContext.kidsProfile
                        fun samePolicy(): Boolean {
                            val saved = controller.findHostConfig(tab)
                            return saved?.adblock == priorAds && saved?.popupBlockLevel == priorPopups &&
                                config.adBlockEnabled == priorGlobal
                        }
                        require(sameSite() && samePolicy() && hasWindowFocus())
                        // The relay cannot approve its own permission request. Only local UI confirmation can.
                        bridgeAfterAck = {
                            if (sameSite() && samePolicy() && hasWindowFocus() && !shell.takesDpad()) {
                                val subject = if (kind == "adblock") "ads" else "pop-ups"
                                val message = if (mode == "allow")
                                    "Allow $subject on $host? This site-only setting persists until changed."
                                else "Restore the default $subject policy for $host?"
                                val dialog = android.app.AlertDialog.Builder(this)
                                    .setTitle("TV Bridge: site permission")
                                    .setMessage(message)
                                    .setNegativeButton("Cancel", null)
                                    .setPositiveButton("Confirm") { _, _ ->
                                        lifecycleScope.launch {
                                            if (sameSite() && samePolicy()) {
                                                if (kind == "adblock") {
                                                    controller.setSiteAdBlock(tab, if (mode == "allow") false else priorGlobal)?.join()
                                                } else {
                                                    controller.changePopupBlockingLevel(if (mode == "allow")
                                                        com.phlox.tvwebbrowser.model.HostConfig.POPUP_BLOCK_NONE
                                                    else com.phlox.tvwebbrowser.model.HostConfig.DEFAULT_BLOCK_POPUPS_VALUE, tab)
                                                }
                                            }
                                        }
                                    }.create()
                                BridgeRuntime.showProtected(this, dialog)
                            }
                        }
                        out.put("state", "input_requested").put("confirmation", "local_dialog_required")
                            .put("host", host).put("policy", kind).put("mode", mode)
                    }
                    "page.workflow" -> {
                        bridgeLegacyWorkflow(steps, a, out, ::current)
                    }
                    "page.state" -> {
                        val tab = current()
                        require(!tab.incognito && !shell.takesDpad()) { "document_unavailable" }
                        out.put("page", safePage(tab)).put("tab_count", controller.tabsStates.size)
                            .put("blocked_ads", tab.blockedAds).put("blocked_popups", tab.blockedPopups)
                        if (tab.loading || !tab.isWebEngineCreated) {
                            out.put("document_status", if (tab.loading) "loading" else "unavailable")
                        } else {
                            val request = org.json.JSONObject(a.toString()).put("action", "state").put("expected_url", tab.url)
                            val document = tab.webEngine.bridgeDocument(request)
                            if (controller.currentTab.value !== tab || tab.url != request.getString("expected_url") || tab.loading) {
                                out.put("document_status", "page_changed")
                            } else if (document.has("error")) {
                                out.put("document_status", document.optString("error").take(100))
                            } else {
                                if(a.optString("vault")=="yes")bridgeVaultCandidates(tab,document)
                                if(controller.currentTab.value!==tab||tab.url!=request.getString("expected_url")||tab.loading)out.put("document_status","page_changed")
                                else out.put("document_status", "ready").put("document", bindState(tab, document))
                            }
                        }
                    }
                    "page.inspect", "page.controls", "page.locate", "page.form", "page.click", "page.fill", "page.fill_snippet", "page.read", "page.select", "page.check" -> {
                        bridgeLegacyDocument(action, a, out, ::current, ::usable, ::safePage, ::bindState, snippets)
                    }
                    "page.copy" -> {
                        bridgeLegacyCopy(a, out, ::current, ::usable)
                    }
                    "page.download" -> {
                        require(steps.length() == 1 && policy.downloads && a.has("expected_url"))
                        val tab = current()
                        require(!shell.takesDpad() && !tab.incognito && !tab.loading && tab.isWebEngineCreated)
                        val request = org.json.JSONObject(a.toString()).put("action", "download")
                        val reply = tab.webEngine.bridgeDocument(request)
                        if (reply.has("error")) out.put("state", "rejected").put("error", reply.optString("error").take(100))
                        else {
                            val url = checkUrl(reply.getString("download_url"))
                            require(controller.currentTab.value === tab && tab.url == a.getString("expected_url") && !tab.loading)
                            // Reuse the engine's cookie/UA handling and native download policy/UI.
                            // Do not include URL, cookies or headers in the bridge receipt.
                            val downloadRequest = com.phlox.tvwebbrowser.webengine.DownloadRequest.forLink(
                                url, tab.url, tab.webEngine.userAgentString, tab.webEngine.getCookies(url))
                            bridgeAfterAck = { downloadLauncher.downloadFromPage(downloadRequest) }
                            out.put("state", "input_requested").put("verification", "check_downloads_list")
                        }
                    }
                    "page.find", "page.find_next", "page.find_clear" -> {
                        require(steps.length() == 1 && a.has("expected_url"))
                        val tab = current()
                        require(!shell.takesDpad() && !tab.incognito && !tab.loading && tab.isWebEngineCreated)
                        val finder = tab.webEngine as? com.phlox.tvwebbrowser.webengine.FindInPageSupport
                            ?: error("find_unsupported")
                        val previous = finder.findResult.value
                        if (action == "page.find_clear") {
                            finder.clearFind()
                            out.put("observation", org.json.JSONObject().put("verified", finder.findResult.value == null)
                                .put("kind", "find_cleared"))
                        } else {
                            val query = a.getString("query")
                            if (action == "page.find") {
                                finder.clearFind()
                                finder.find(query)
                            } else {
                                require(previous != null && previous.query == query && previous.total != 0)
                                finder.findNext(a.getString("direction") == "forward")
                            }
                            val found = kotlinx.coroutines.withTimeoutOrNull(2000L) {
                                var value = finder.findResult.value
                                while (value == null || value.query != query ||
                                    (action == "page.find_next" && value == previous && previous?.total != 1)) {
                                    kotlinx.coroutines.delay(100)
                                    value = finder.findResult.value
                                }
                                value
                            }
                            require(controller.currentTab.value === tab && tab.url == a.getString("expected_url") && !tab.loading)
                            out.put("state", "input_requested")
                            if (found != null) out.put("matches", org.json.JSONObject().put("current", found.current)
                                .put("total", found.total)).put("observation", org.json.JSONObject()
                                .put("verified", true).put("kind", "find_result"))
                            else out.put("verification", "find_result_pending")
                        }
                    }
                    "media.exit_fullscreen" -> {
                        if(BridgeRuntime.browserAiControlEnabled() && shell.bridgeNativeMediaActive()) {
                            require(BridgeRuntime.readerAllowed(this@MainActivity)&&!current().incognito&&current().url==a.getString("expected_url"))
                            val native=shell.bridgeNativeMedia(action,a) ?: error("media_unavailable")
                            require(native.optBoolean("requested"))
                            out.put("state","input_requested").put("observation",org.json.JSONObject()
                                .put("verified",!shell.bridgeNativeMediaActive()).put("kind","native_player_closed"))
                        } else {
                        require(a.has("expected_url") && isFullscreen)
                        val tab = current()
                        require(!tab.incognito && tab.isWebEngineCreated)
                        tab.webEngine.hideFullscreenView()
                        val exited = kotlinx.coroutines.withTimeoutOrNull(2500L) {
                            while (isFullscreen) kotlinx.coroutines.delay(100)
                            true
                        } ?: false
                        require(controller.currentTab.value === tab && tab.url == a.getString("expected_url"))
                        out.put("state", "input_requested").put("observation", org.json.JSONObject()
                            .put("verified", exited).put("kind", "fullscreen_exited"))
                        }
                    }
                    "video.panel" -> {
                        require(steps.length() == 1)
                        val tab = current()
                        require(a.has("expected_url") && controller.currentTab.value === tab && !tab.incognito &&
                            hasWindowFocus() && !isFinishing && space == BrowserSpace.MAIN && !switchingSpace &&
                            !isFullscreen && !com.phlox.tvwebbrowser.AppContext.kidsProfile &&
                            tvBridge.validPage(tab.url) && !tab.loading) { "page_unavailable" }
                        // Own panel status/close must be reachable even when its DPAD mode is active.
                        val playDetected=a.optString("operation")=="play"
                        if(playDetected)require(BridgeConfig.read(this@MainActivity)?.browserAiControl == true)
                        out.put("panel", shell.bridgeVideoPanel(a))
                            .put("observation", org.json.JSONObject().put("verified", !playDetected).put("kind", "panel_state"))
                        if(playDetected)out.put("state","input_requested")
                    }
                    "media.status", "media.play", "media.pause", "media.seek", "media.configure", "media.pip", "media.download" -> {
                        bridgeLegacyMedia(action, a, out, ::current)
                    }
                    "page.wait_ready" -> {
                        require(steps.length() == 1)
                        val tabId = a.getString("tab_id")
                        val url = checkUrl(a.getString("expected_url"))
                        val observed = kotlinx.coroutines.withTimeoutOrNull(a.optLong("timeout_ms", 5000).coerceIn(500L, 8000L)) {
                            var stable = false
                            while (true) {
                                val tab = current()
                                require(tab.id.toString() == tabId && !tab.incognito && hasWindowFocus() &&
                                    !shell.takesDpad() && !isFinishing) { "tab_changed" }
                                if (tab.url == url && !tab.loading && tab.isWebEngineCreated) {
                                    val ready = tab.webEngine.bridgeDocument(org.json.JSONObject()
                                        .put("action", "ready").put("expected_url", url)).optBoolean("ready")
                                    if (ready && stable && controller.currentTab.value === tab && tab.url == url && !tab.loading)
                                        return@withTimeoutOrNull page(tab)
                                    stable = ready
                                } else stable = false
                                kotlinx.coroutines.delay(200)
                            }
                            @Suppress("UNREACHABLE_CODE")
                            null
                        }
                        if (observed == null) out.put("state", "rejected").put("error", "readiness_timeout")
                        else out.put("page", observed).put("observation", org.json.JSONObject().put("verified", true).put("kind", "page_ready"))
                    }
                    "page.screenshot" -> {
                        val tab = current()
                        require(steps.length() == 1 && a.has("expected_url") && !shell.takesDpad()) { "capture_unavailable" }
                        bridgePointShot = null
                        require(!tab.incognito && !tab.loading && tab.isWebEngineCreated)
                        val view = requireNotNull(tab.webEngine.getView())
                        val width = view.width; val height = view.height
                        val shot = BridgePage.capture(tab)
                        require(controller.currentTab.value === tab && tab.url == a.getString("expected_url") &&
                            !tab.loading && hasWindowFocus() && !shell.takesDpad() && tab.webEngine.getView() === view &&
                            view.width == width && view.height == height) { "page_changed" }
                        val id = java.util.UUID.randomUUID().toString().replace("-", "")
                        bridgePointShot = BridgePointShot(id, tab, tab.url, view, view.width, view.height,
                            shot.getInt("width"), shot.getInt("height"), bridgeShotDigest(shot),
                            android.os.SystemClock.elapsedRealtime() + 30000L)
                        out.put("screenshot", shot.put("capture_id", id).put("click_valid_ms", 30000))
                    }
                    "page.click_point" -> {
                        val shot = bridgePointShot
                        bridgePointShot = null // a capture handle is consumed even if validation fails
                        require(shot != null && shot.id == a.getString("capture_id") &&
                            shot.url == a.getString("expected_url") &&
                            android.os.SystemClock.elapsedRealtime() <= shot.until)
                        val tab = current()
                        fun unchanged(): Boolean = controller.currentTab.value === shot.tab && tab === shot.tab &&
                            !tab.incognito && !tab.loading && tab.url == shot.url && hasWindowFocus() &&
                            space == BrowserSpace.MAIN && !shell.takesDpad() && !isFullscreen &&
                            tab.isWebEngineCreated && tab.webEngine.getView() === shot.view &&
                            shot.view.width == shot.viewWidth && shot.view.height == shot.viewHeight &&
                            android.os.SystemClock.elapsedRealtime() <= shot.until
                        require(unchanged())
                        val x = a.getInt("x"); val y = a.getInt("y")
                        require(x in 0 until shot.width && y in 0 until shot.height)
                        val cursor = tab.webEngine as? com.phlox.tvwebbrowser.webengine.VirtualCursorSupport
                            ?: error("cursor_unavailable")
                        require(!cursor.cursorModes.value.grab)
                        // Strict re-capture: refuse if pixels changed, rather than click stale coordinates.
                        val latest = BridgePage.capture(tab)
                        if (!unchanged() || latest.getInt("width") != shot.width ||
                            latest.getInt("height") != shot.height || bridgeShotDigest(latest) != shot.digest) {
                            out.put("state", "rejected").put("error", "screen_changed")
                        } else {
                            cursor.moveCursorTo(((x + 0.5f) * shot.viewWidth / shot.width),
                                ((y + 0.5f) * shot.viewHeight / shot.height))
                            require(unchanged() && !cursor.cursorModes.value.grab)
                            require(cursor.clickAtCursor())
                            out.put("state", "input_requested")
                        }
                    }
                    "tabs.list" -> {
                        val offset = a.optInt("offset", 0).coerceAtLeast(0)
                        val limit = a.optInt("limit", 10).coerceIn(1, 10)
                        val list = org.json.JSONArray()
                        controller.tabsStates.drop(offset).take(limit).forEachIndexed { index, tab ->
                            list.put(page(tab).put("index", offset + index).put("selected", tab == controller.currentTab.value).put("pinned",tab.pinned))
                        }
                        out.put("items", list).put("total", controller.tabsStates.size)
                    }
                    "page.open_state" -> {
                        require(steps.length() == 1 && a.has("expected_url"))
                        val tab = current()
                        val source = checkUrl(a.getString("expected_url"))
                        val target = checkUrl(a.getString("url"))
                        require(source != target) { "use_reload_state" }
                        fun sameTab() = controller.currentTab.value === tab && !tab.incognito &&
                            hasWindowFocus() && !shell.takesDpad() && !isFinishing &&
                            space == BrowserSpace.MAIN && !switchingSpace && !isFullscreen &&
                            !com.phlox.tvwebbrowser.AppContext.kidsProfile
                        require(sameTab() && tab.url == source && !tab.loading && tab.isWebEngineCreated)
                        val guard = tab.webEngine.bridgeDocument(org.json.JSONObject()
                            .put("action", "reload_guard").put("expected_url", source))
                        val oldDocument = guard.optString("document_id")
                        if (!guard.optBoolean("allowed") || oldDocument.isEmpty() || !sameTab() || tab.loading || tab.url != source) {
                            out.put("state", "rejected").put("error", "navigation_guard_refused")
                                .put("reason", guard.optString("reason", guard.optString("error", "page_changed")).take(100))
                        } else {
                            bridgePointShot = null
                            out.put("state", "navigation_requested")
                            val observation = org.json.JSONObject().put("verified", false).put("kind", "navigation_pending")
                            try {
                                navigate(target)
                                kotlinx.coroutines.withTimeoutOrNull(a.optLong("timeout_ms", 5500L).coerceIn(500L, 6000L)) {
                                    while (true) {
                                        if (!sameTab()) { observation.put("kind", "tab_or_browser_changed"); break }
                                        if (!tab.loading && tab.url != source && tab.url != target) {
                                            observation.put("kind", "unexpected_redirect")
                                            break
                                        }
                                        if (!tab.loading && tab.url == target && tab.isWebEngineCreated) {
                                            val ready = tab.webEngine.bridgeDocument(org.json.JSONObject()
                                                .put("action", "ready").put("expected_url", target))
                                            val generation = ready.optString("document_id")
                                            if (ready.optBoolean("ready") && generation.isNotEmpty() && generation != oldDocument &&
                                                sameTab() && tab.url == target && !tab.loading) {
                                                val request = org.json.JSONObject().put("action", "state")
                                                    .put("expected_url", target).put("expected_document_id", generation)
                                                if (a.has("query")) request.put("query", a.getString("query"))
                                                val fresh = tab.webEngine.bridgeDocument(request)
                                                val after = if (sameTab() && !tab.loading) tab.webEngine.bridgeDocument(org.json.JSONObject()
                                                    .put("action", "ready").put("expected_url", target)) else org.json.JSONObject()
                                                if (!fresh.has("error") && fresh.optBoolean("ready") &&
                                                    after.optString("document_id") == generation && sameTab() && tab.url == target && !tab.loading) {
                                                    out.put("page", safePage(tab)).put("document", bindState(tab, fresh))
                                                    observation.put("verified", true).put("kind", "new_document_ready")
                                                    break
                                                }
                                            }
                                        }
                                        kotlinx.coroutines.delay(150)
                                    }
                                }
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (_: Exception) { observation.put("kind", "navigation_uncertain") }
                            out.put("observation", observation)
                        }
                    }
                    "page.open" -> { navigate(checkUrl(a.getString("url"))); out.put("state", "navigation_requested") }
                    "page.back" -> out.put("state", if (controller.goBack()) "navigation_requested" else "no_history")
                    "page.forward" -> { controller.goForward(); out.put("state", "navigation_requested") }
                    "page.reload_state" -> {
                        require(steps.length() == 1 && a.has("expected_url"))
                        val tab = current()
                        val url = checkUrl(a.getString("expected_url"))
                        fun samePage() = controller.currentTab.value === tab && tab.url == url &&
                            !tab.incognito && hasWindowFocus() && !shell.takesDpad() && !isFinishing &&
                            space == BrowserSpace.MAIN && !switchingSpace && !isFullscreen
                        require(samePage() && !tab.loading && tab.isWebEngineCreated)
                        val guard = tab.webEngine.bridgeDocument(org.json.JSONObject()
                            .put("action", "reload_guard").put("expected_url", url))
                        val oldDocument = guard.optString("document_id")
                        if (!guard.optBoolean("allowed") || oldDocument.isEmpty() || !samePage() || tab.loading) {
                            out.put("state", "rejected").put("error", "reload_guard_refused")
                                .put("reason", guard.optString("reason", guard.optString("error", "page_changed")).take(100))
                        } else {
                            bridgePointShot = null
                            // One explicit reload only; never accept a resubmission prompt or repeat on timeout.
                            out.put("state", "navigation_requested")
                            val observation = org.json.JSONObject().put("verified", false).put("kind", "reload_pending")
                            try {
                                controller.reload()
                                kotlinx.coroutines.withTimeoutOrNull(a.optLong("timeout_ms", 4000).coerceIn(500L, 5000L)) {
                                    while (true) {
                                        if (!samePage()) {
                                            observation.put("kind", "page_or_browser_changed"); break
                                        }
                                        if (!tab.loading && tab.isWebEngineCreated) {
                                            val ready = tab.webEngine.bridgeDocument(org.json.JSONObject()
                                                .put("action", "ready").put("expected_url", url))
                                            val generation = ready.optString("document_id")
                                            if (ready.optBoolean("ready") && generation.isNotEmpty() && generation != oldDocument &&
                                                samePage() && !tab.loading) {
                                                val request = org.json.JSONObject().put("action", "state").put("expected_url", url)
                                                if (a.has("query")) request.put("query", a.getString("query"))
                                                val fresh = tab.webEngine.bridgeDocument(request)
                                                val after = if (samePage() && !tab.loading) tab.webEngine.bridgeDocument(org.json.JSONObject()
                                                    .put("action", "ready").put("expected_url", url)) else org.json.JSONObject()
                                                if (!fresh.has("error") && fresh.optBoolean("ready") &&
                                                    after.optString("document_id") == generation && samePage() && !tab.loading) {
                                                    out.put("page", safePage(tab)).put("document", bindState(tab, fresh))
                                                    observation.put("verified", true).put("kind", "new_document_ready")
                                                    break
                                                }
                                            }
                                        }
                                        kotlinx.coroutines.delay(200)
                                    }
                                }
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (_: Exception) { observation.put("kind", "reload_uncertain") }
                            out.put("observation", observation)
                        }
                    }
                    "page.reload" -> { controller.reload(); out.put("state", "navigation_requested") }
                    "page.stop" -> controller.stopLoading()
                    "page.home" -> { commands.perform(BrowserAction.NAVIGATE_HOME); out.put("state", "navigation_requested") }
                    "page.open_html" -> {
                        require(steps.length()==1 && !shell.takesDpad() && !current().incognito)
                        val format = a.optString("format", "simple")
                        require(format in setOf("simple", "interactive"))
                        val url = if (format == "interactive") {
                            require(BridgeEngineSelection.active == BridgeEngineSelection.CHROMIUM) { "interactive_preview_requires_chromium" }
                            com.phlox.tvwebbrowser.BridgeGeneratedPreview.render(a.getString("title"), a.getString("html"),
                                a.optString("favicon_png").takeIf { it.isNotEmpty() })
                        } else BridgeGeneratedPage.render(a.getString("title"),a.getString("html"))
                        bridgeTts.stop()
                        val tab=requireNotNull(openInNewTab(url,controller.tabsStates.size))
                        out.put("page",page(tab)).put("state","navigation_requested").put("generated",true)
                    }
                    "tabs.open_state" -> {
                        require(steps.length() == 1 && !shell.takesDpad() && !current().incognito)
                        val target = checkUrl(a.getString("url"))
                        val tab = requireNotNull(openInNewTab(target, controller.tabsStates.size))
                        out.put("state", "navigation_requested").put("page", safePage(tab))
                        val observation = org.json.JSONObject().put("verified", false).put("kind", "navigation_pending")
                        kotlinx.coroutines.withTimeoutOrNull(a.optLong("timeout_ms", 5500L).coerceIn(500L, 6000L)) {
                            while (true) {
                                if (!usable(tab)) { observation.put("kind", "tab_or_browser_changed"); break }
                                val url = tab.url
                                if (!tab.loading && tab.isWebEngineCreated && url != "about:blank" && url.isNotBlank()) {
                                    out.put("page", safePage(tab))
                                    if (url != target) {
                                        observation.put("kind", "redirect_observed")
                                        break
                                    }
                                    val request = org.json.JSONObject().put("action", "state").put("expected_url", url)
                                    if (a.has("query")) request.put("query", a.getString("query"))
                                    val fresh = tab.webEngine.bridgeDocument(request)
                                    if (!fresh.has("error") && fresh.optBoolean("ready") && usable(tab) && tab.url == url && !tab.loading) {
                                        out.put("document", bindState(tab, fresh))
                                        observation.put("kind", "new_document_ready").put("verified", true)
                                        break
                                    }
                                }
                                kotlinx.coroutines.delay(150)
                            }
                        }
                        out.put("observation", observation)
                    }
                    "tabs.open" -> {
                        val target = checkUrl(a.getString("url"))
                        val previouslySelected = controller.currentTab.value
                        val tab = if (backgroundTab) {
                            require(usable(current())) { "page_unavailable" }
                            // Restored/background tabs do not allocate a WebEngine until selection.
                            controller.addBackgroundTab(target, android.net.Uri.parse(target).host.orEmpty(),
                                controller.tabsStates.size)
                        } else {
                            requireNotNull(openInNewTab(target, controller.tabsStates.size))
                        }
                        val persisted = kotlinx.coroutines.withTimeoutOrNull(1500L) {
                            controller.awaitBridgeTabPersistence()
                            tab.id != 0L
                        } == true
                        val selected = controller.currentTab.value === tab
                        val selectedUnchanged = controller.currentTab.value === previouslySelected
                        val lazy = !tab.isWebEngineCreated
                        val receipt = page(tab).put("index", controller.tabsStates.indexOf(tab))
                            .put("selected", selected).put("lazy", lazy)
                        if (!persisted) receipt.remove("id")
                        out.put("page", receipt).put("background", backgroundTab)
                            .put("id_pending", !persisted)
                        if (backgroundTab) {
                            out.put("state", if (persisted) "completed" else "tab_creation_requested")
                            out.put("observation", org.json.JSONObject()
                                .put("kind", "background_tab_created")
                                .put("verified", persisted && selectedUnchanged && lazy)
                                .put("selected_unchanged", selectedUnchanged))
                        } else out.put("state", "navigation_requested")
                    }
                    "tabs.batch" -> {
                        bridgeLegacyTabs(steps, a, out)
                    }
                    "tabs.select", "tabs.close" -> {
                        val tab = controller.tabsStates.getOrNull(a.getInt("index")) ?: error("tab_not_found")
                        require(BridgeGeneratedPage.publicUrl(tab.url) == a.getString("tab_url")) { "tab_changed" }
                        shell.showPage()
                        if (action == "tabs.select") controller.changeTab(tab) else controller.closeTab(tab)
                    }
                    "page.scroll" -> {
                        require(!shell.takesDpad()) { "browser_menu_open" }
                        val direction = a.getString("direction")
                        require(direction == "up" || direction == "down") { "invalid_direction" }
                        repeat(a.optInt("pages", 1).coerceIn(1, 5)) {
                            commands.perform(if (direction == "up") BrowserAction.PAGE_UP else BrowserAction.PAGE_DOWN)
                        }
                        out.put("state", "input_requested")
                    }
                    "page.click_cursor" -> {
                        require(!shell.takesDpad()) { "browser_menu_open" }
                        commands.perform(BrowserAction.CLICK)
                        out.put("state", "input_requested")
                    }
                    "page.zoom" -> bridgeLegacyZoom(a,out,current())
                    "page.site_view" -> {
                        val view = when (a.getString("mode")) {
                            "desktop" -> SiteView.DESKTOP
                            "desktop_android" -> SiteView.DESKTOP_ANDROID
                            "mobile" -> SiteView.MOBILE
                            "tablet" -> SiteView.TABLET
                            else -> error("invalid_mode")
                        }
                        requireNotNull(controller.setSiteView(current(), view)).join()
                        out.put("state", "view_requested")
                    }
                    "history.list" -> {
                        val offset = a.optInt("offset", 0).coerceIn(0, 100000)
                        val limit = a.optInt("limit", 10).coerceIn(1, if (BridgeConfig.read(this@MainActivity)?.browserAiControl == true) 25 else 10)
                        val filtered = a.has("query") || a.has("from_ms") || a.has("until_ms")
                        if(filtered) require(BridgeConfig.read(this@MainActivity)?.browserAiControl == true) { "browser_ai_control_disabled" }
                        val from = a.optLong("from_ms",0L)
                        val until = a.optLong("until_ms",Long.MAX_VALUE)
                        require(from >= 0 && until > from) { "invalid_history_range" }
                        val rows = if(filtered) history.bridgeSearch(a.optString("query").take(300),from,until,offset,limit+1)
                            else history.bridgePage(offset, limit+1)
                        val list = org.json.JSONArray()
                        for (item in rows.take(limit)) {
                            val row=org.json.JSONObject().put("id",item.id.toString()).put("time",item.time)
                                .put("title",item.title.take(300)).put("url",item.url.take(2048))
                            if (list.toString().toByteArray(Charsets.UTF_8).size + row.toString().toByteArray(Charsets.UTF_8).size > 24000) break
                            list.put(row)
                        }
                        out.put("items",list).put("has_more",rows.size>list.length()).put("next_offset",offset+list.length())
                    }
                    "history.open" -> {
                        require(BridgeConfig.read(this@MainActivity)?.browserAiControl == true)
                        val row=history.bridgeGet(a.getString("id").toLong()) ?: error("history_not_found")
                        require(row.url == a.getString("item_url")) { "history_changed" }
                        requireNotNull(openInNewTab(checkUrl(row.url),controller.tabsStates.size))
                        out.put("state","navigation_requested")
                    }
                    "history.delete" -> {
                        val row = history.bridgeGet(a.getString("id").toLong()) ?: error("history_not_found")
                        require(row.url == a.getString("item_url")) { "history_changed" }
                        history.delete(listOf(row))
                    }
                    "downloads.list" -> {
                        val offset = a.optInt("offset",0).coerceIn(0,100000)
                        val limit = a.optInt("limit",10).coerceIn(1,10)
                        val rows = downloads.bridgePage(offset,limit+1)
                        val list = org.json.JSONArray()
                        rows.take(limit).forEach { d ->
                            list.put(org.json.JSONObject().put("id",d.id.toString()).put("name",d.filename.take(300))
                                .put("time",d.time).put("size",d.size).put("bytes_received",d.bytesReceived)
                                .put("status",d.status).put("mime",d.mimeType ?: org.json.JSONObject.NULL)
                                .put("source",com.phlox.tvwebbrowser.send.SendRules.senderOfFileUrl(d.url) ?: "browser"))
                        }
                        out.put("items",list).put("has_more",rows.size>limit)
                    }
                    "downloads.import_received" -> {
                        val count = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            BridgeFiles(this@MainActivity).importExisting()
                        }
                        out.put("imported",count)
                    }
                    "downloads.show" -> {
                        commands.perform(BrowserAction.DOWNLOADS)
                        out.put("state","input_requested")
                    }
                    "downloads.open", "downloads.delete" -> {
                        val d = downloads.get(a.getString("id").toLong()) ?: error("download_not_found")
                        require(!d.kids && d.filename == a.getString("expected_name")) { "download_changed" }
                        require(d.status != com.phlox.tvwebbrowser.model.Download.Status.IN_PROGRESS &&
                            d.status != com.phlox.tvwebbrowser.model.Download.Status.PAUSED) { "download_active" }
                        if (action == "downloads.open") {
                            require(d.status == com.phlox.tvwebbrowser.model.Download.Status.DONE &&
                                !com.phlox.tvwebbrowser.utils.DownloadFileActions.isApk(d)) { "open_manually" }
                            require(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                com.phlox.tvwebbrowser.utils.DownloadFiles.exists(this@MainActivity,d.filepath)
                            }) { "file_missing" }
                            bridgeAfterAck = {
                                com.phlox.tvwebbrowser.utils.DownloadFileActions.open(this@MainActivity,d)
                                Unit
                            }
                            out.put("state","input_requested")
                        } else {
                            if (a.getString("mode") == "file_and_record") {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    com.phlox.tvwebbrowser.utils.DownloadFileActions.deleteFile(this@MainActivity,d)
                                    require(!com.phlox.tvwebbrowser.utils.DownloadFiles.exists(this@MainActivity,d.filepath)) { "delete_failed" }
                                }
                            }
                            downloads.delete(d)
                        }
                    }
                    "tts.voices", "tts.select", "tts.reset", "tts.audition", "tts.read", "tts.status", "tts.pause", "tts.resume", "tts.step", "tts.stop" -> {
                        require(steps.length() == 1 && !current().incognito)
                        val language = a.optString("language", if (action == "tts.read") "auto" else "pl")
                        val rate = a.optInt("rate", 100)
                        val pitch = a.optInt("pitch", 100)
                        val network = a.optString("network", "no") == "yes"
                        try {
                            val speech = when (action) {
                                "tts.voices" -> bridgeTts.list(a.optString("language", "all"),
                                    a.optInt("offset",0), a.optInt("limit",10))
                                "tts.select" -> bridgeTts.select(language,a.getString("voice"),rate,pitch,network)
                                "tts.reset" -> bridgeTts.reset(language)
                                "tts.audition" -> bridgeTts.audition(language,a.getString("voice"),rate,pitch,network)
                                "tts.status" -> bridgeTts.status()
                                "tts.pause" -> bridgeTts.pause()
                                "tts.resume" -> bridgeTts.resume()
                                "tts.step" -> bridgeTts.step(a.getString("direction"))
                                "tts.stop" -> bridgeTts.stop()
                                "tts.read" -> bridgeReadArticle(a, false)
                                else -> error("unsupported_action")
                            }
                            out.put("speech",speech)
                            if (action in listOf("tts.read","tts.audition","tts.resume","tts.step")) {
                                out.put("state",if(speech.optString("state")=="error") "rejected" else "input_requested")
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) {
                            val known = setOf("tts_init_timeout","tts_init_failed","tts_listener_failed","choose_voice_first",
                                "voice_data_missing","network_voice_requires_opt_in","voice_selection_failed","speech_settings_failed",
                                "voice_save_failed","document_unavailable","page_changed","article_read_failed","article_read_timeout","no_readable_text","article_language_unknown")
                            out.put("state","rejected").put("error",e.message?.takeIf { it in known } ?: "tts_action_failed")
                        }
                    }
                    "vault.request_login" -> {
                        require(steps.length()==1 && a.has("expected_url"))
                        bridgeRequestLogin(a,out,current())
                    }
                    "vault.request_api_key" -> {
                        require(steps.length()==1 && policy.incognito && a.has("expected_url"))
                        bridgeRequestApiKeys(a,out,current())
                    }
                    "vault.prepare_import" -> {
                        require(steps.length()==1 && !current().incognito && !shell.takesDpad())
                        val tab=current()
                        val plan=BridgeVaultImport.prepare(BridgeVault(this),a)
                        val importId=plan.getString("import_id")
                        fun eligible()=controller.currentTab.value===tab && !tab.incognito &&
                            !isFinishing && !switchingSpace && !isFullscreen && space==BrowserSpace.MAIN &&
                            !com.phlox.tvwebbrowser.AppContext.kidsProfile
                        require(eligible() && hasWindowFocus())
                        bridgeAfterAck={
                            if(eligible() && hasWindowFocus() && !shell.takesDpad()){
                                var approved=false
                                val d=android.app.AlertDialog.Builder(this)
                                    .setTitle("TV Bridge — import zaszyfrowanego wpisu")
                                    .setMessage("Wpis: "+plan.getString("name")+"\nWitryna: "+plan.getString("origin")+
                                        "\nSprawdź odcisk klucza na telefonie: "+plan.getString("fingerprint")+
                                        "\nWażność: 5 minut. Nie wpisuj hasła do rozmowy.")
                                    .setNegativeButton("Anuluj",null)
                                    .setPositiveButton("Zezwól"){_,_->
                                        if(eligible())approved=BridgeVaultImport.approve(importId)
                                    }.create()
                                BridgeRuntime.showProtected(this, d) { if(!approved)BridgeVaultImport.cancel(importId) }
                            }else BridgeVaultImport.cancel(importId)
                        }
                        out.put("state","input_requested").put("confirmation","local_dialog_required").put("import",plan)
                    }
                    "vault.complete_import" -> {
                        require(steps.length()==1 && !current().incognito && !shell.takesDpad())
                        val item=BridgeVaultImport.complete(BridgeVault(this),a)
                        item.remove("username")
                        out.put("item",item)
                    }
                    "vault.generate", "vault.rename", "vault.delete" -> {
                        require(steps.length() == 1 && !current().incognito && !shell.takesDpad() &&
                            !com.phlox.tvwebbrowser.AppContext.kidsProfile)
                        val vault = BridgeVault(this)
                        when(action) {
                            "vault.generate" -> {
                                val item = vault.generate(a.getString("name"), a.getString("origin"), a.optString("username"))
                                item.remove("username")
                                out.put("item",item)
                            }
                            "vault.rename" -> {
                                val item = vault.rename(a.getString("entry_id"), a.getInt("revision"), a.getString("name"))
                                item.remove("username")
                                out.put("item",item)
                            }
                            "vault.delete" -> {
                                vault.delete(a.getString("entry_id"),a.getInt("revision"))
                                out.put("deleted",true)
                            }
                        }
                    }
                    "vault.list" -> {
                        require(steps.length() == 1 && !current().incognito)
                        val rows = BridgeVault(this).list()
                        val query = a.optString("query").trim()
                        val offset = a.optInt("offset",0).coerceAtLeast(0)
                        val limit = a.optInt("limit",10).coerceIn(1,10)
                        require(query.length <= 80)
                        val matches = (0 until rows.length()).map { rows.getJSONObject(it) }
                            .filter { it.getString("name").contains(query,ignoreCase=true) }
                        val page = org.json.JSONArray()
                        matches.drop(offset).take(limit).forEach { row ->
                            page.put(org.json.JSONObject().put("id",row.getString("id"))
                                .put("name",row.getString("name")).put("origin",row.getString("origin"))
                                .put("kind",row.getString("kind")).put("revision",row.getInt("revision"))
                                .put("allow_ai_fill",row.optBoolean("allow_ai_fill",false)))
                        }
                        out.put("items",page).put("total",matches.size).put("secret_fill_available",true).put("fill_requires_local_confirmation",true)
                    }
                    "snippets.list" -> {
                        val page = snippets.list(a.optString("query"), a.optInt("offset", 0), a.optInt("limit", 10))
                        out.put("items", page.getJSONArray("items")).put("total", page.getInt("total"))
                    }
                    "snippets.read" -> out.put("item", snippets.read(a.getString("snippet_id"), a.getInt("revision")))
                    "snippets.save" -> {
                        require(a.has("snippet_id") == a.has("revision"))
                        out.put("item", snippets.save(a.getString("name"), a.getString("text"),
                            if (a.has("snippet_id")) a.getString("snippet_id") else null,
                            if (a.has("revision")) a.getInt("revision") else null))
                    }
                    "snippets.delete" -> snippets.delete(a.getString("snippet_id"), a.getInt("revision"))
                    "sessions.save" -> {
                        val tabs = org.json.JSONArray()
                        controller.tabsStates.filter { !it.incognito && tvBridge.validPage(it.url) }.forEach { tab ->
                            tabs.put(org.json.JSONObject().put("url",tab.url).put("title",tab.title.take(300)))
                        }
                        out.put("session",sessions.save(a.getString("name"),tabs))
                    }
                    "sessions.list" -> out.put("items",sessions.list())
                    "sessions.restore" -> {
                        val group = sessions.get(a.getString("name"))
                        require(group.length() <= 30)
                        var added = 0
                        for (j in 0 until group.length()) {
                            val t = group.getJSONObject(j)
                            val url = checkUrl(t.getString("url"))
                            if (controller.tabsStates.none { it.url == url }) {
                                controller.addBackgroundTab(url,t.optString("title").take(300),controller.tabsStates.size)
                                added++
                            }
                        }
                        out.put("added",added).put("saved_count",group.length())
                    }
                    "sessions.delete" -> { sessions.delete(a.getString("name")) }
                    "bookmarks.list" -> {
                        val query = a.optString("query").trim()
                        val items = if (query.isNotEmpty()) favorites.search(query)
                            else if (a.has("folder_id")) favorites.children(folder(a.getString("folder_id").toLong()))
                            else favorites.all()
                        val offset = a.optInt("offset", 0).coerceAtLeast(0)
                        val limit = a.optInt("limit", 10).coerceIn(1, if (BridgeConfig.read(this@MainActivity)?.browserAiControl == true) 50 else 10)
                        val list = org.json.JSONArray()
                        for(item in items.drop(offset).take(limit)) {
                            val row=bookmark(item)
                            if(list.toString().toByteArray(Charsets.UTF_8).size + row.toString().toByteArray(Charsets.UTF_8).size > 24000)break
                            list.put(row)
                        }
                        out.put("items", list).put("total", items.size).put("next_offset",offset+list.length())
                    }
                    "bookmarks.add", "bookmarks.folder" -> {
                        val dest = folder(a.optString("folder_id", "0").toLong())
                        val title = a.getString("title").trim().take(300)
                        require(title.isNotBlank()) { "empty_title" }
                        val url = if (action == "bookmarks.add") checkUrl(a.getString("url")) else null
                        val existing = if (url != null) favorites.findByUrl(url) else null
                        val item = existing ?: com.phlox.tvwebbrowser.model.FavoriteItem().apply {
                            this.title = title; this.url = url
                        }
                        if (existing == null) favorites.add(item, dest)
                        out.put("item", bookmark(item)).put("already_exists", existing != null)
                    }
                    "bookmarks.update" -> {
                        val item = favorites.get(a.getString("id").toLong()) ?: error("bookmark_not_found")
                        if (a.has("title")) {
                            val title = a.getString("title").trim().take(300)
                            require(title.isNotBlank()) { "empty_title" }; item.title = title
                        }
                        if (a.has("url")) {
                            require(!item.isFolder) { "not_a_bookmark" }
                            item.url = checkUrl(a.getString("url"))
                        }
                        if (a.has("folder_id")) {
                            require(favorites.moveTo(item, folder(a.getString("folder_id").toLong()))) { "invalid_folder_move" }
                        } else favorites.save(item)
                        out.put("item", bookmark(item))
                    }
                    "bookmarks.batch" -> {
                        bridgeLegacyBookmarks(steps, a, out, ::folder)
                    }
                    "bookmarks.delete" -> {
                        val item = favorites.get(a.getString("id").toLong()) ?: error("bookmark_not_found")
                        require(item.title.orEmpty() == a.getString("expected_title")) { "bookmark_changed" }
                        require(!item.isFolder || favorites.children(item.id).isEmpty()) { "folder_not_empty" }
                        favorites.delete(item)
                    }
                    "bookmarks.open" -> {
                        val item = favorites.get(a.getString("id").toLong()) ?: error("bookmark_not_found")
                        navigate(checkUrl(requireNotNull(item.url))); out.put("state", "navigation_requested")
                    }
                    else -> error("unsupported_action")
                }
                if (!out.has("state")) out.put("state", "completed")
                results.put(out)
                // Never erase evidence that a step already ran, especially a mutation.
                if (action != "page.screenshot" && results.toString().toByteArray(Charsets.UTF_8).size > 32000) {
                    results.remove(results.length() - 1)
                    results.put(org.json.JSONObject().put("action", action)
                        .put("state", out.optString("state")).put("result_omitted", true))
                    stopReason = "output_budget"
                    break
                }
                if (out.optString("state") == "rejected") { stopReason = "rejected"; break }
                // Do not run dependent UI actions against a stale document.
                if (out.optString("state") in listOf("navigation_requested", "input_requested", "view_requested", "zoom_requested", "confirmation_required") ||
                    action in listOf("tabs.select", "tabs.close")) { stopReason = "action_boundary"; break }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                results.put(org.json.JSONObject().put("action", action).put("state", "rejected")
                    .put("error", "action_failed_or_unavailable"))
                stopReason = "rejected"
                break
            } finally {
                BridgeEngineSelection.logTestAction(action, out.optString("state", "interrupted"))
            }
            // Reserve room for a compact receipt before running another action.
            if (i + 1 < steps.length() && results.toString().toByteArray(Charsets.UTF_8).size > 30000) {
                stopReason = "output_budget"
                break
            }
        }
        return org.json.JSONObject().put("results", results).put("remaining_steps", steps.length() - results.length())
            .put("stop_reason", stopReason)
    }

