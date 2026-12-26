package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.text.BreakIterator
import java.util.Locale
import java.util.UUID

/** Main-thread, foreground-only system speech. No article text in receipts or on disk. */
internal class BridgeTts(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("tv_bridge_tts_v1", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val chirp=BridgeChirp(app)
    private val cloudScope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    private var cloudJob:Job?=null
    private var cloudPlayer:MediaPlayer?=null
    private var cloudBytes:ByteArray?=null
    private var cloudVoice:String?=null
    private var cloudRate=100
    private var activeLanguage="pl"
    private var activeRate=100
    private var fallbackName:String?=null
    private var fallbackReason:String?=null
    private var engine: TextToSpeech? = null
    private var init: CompletableDeferred<Int>? = null
    private var activeId: String? = null
    private var focus = false
    private var state = "idle"
    private var error: String? = null
    private var voiceName: String? = null
    private var segments = emptyList<String>()
    private var index = 0
    private var requestedAt = 0L
    private var startedAt: Long? = null
    private var finishedAt: Long? = null
    private var truncated = false
    private var guard: (() -> Boolean)? = null
    private var failureListener: ((String) -> Unit)? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change < 0) handler.post { if (focus) pause() }
    }
    private val watchdog = object : Runnable {
        override fun run() {
            if (activeId == null) return
            if (guard?.invoke() == false) { stop(); return }
            val elapsed = SystemClock.elapsedRealtime() - requestedAt
            if (elapsed > 90000L || startedAt == null && elapsed > 25000L) {
                fail("speech_timeout"); return
            }
            handler.postDelayed(this, 500)
        }
    }
    private fun releaseFocus() {
        if (focus) { focus = false; audio.abandonAudioFocus(focusListener) }
    }
    private fun requestFocus(): Boolean {
        if (focus) return true
        focus = audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return focus
    }
    private fun invalidate() {
        activeId = null
        handler.removeCallbacks(watchdog)
        cloudJob?.cancel();cloudJob=null
        cloudPlayer?.release();cloudPlayer=null
        cloudBytes?.fill(0);cloudBytes=null
        engine?.stop()
    }
    private fun fail(reason: String) {
        invalidate(); releaseFocus(); segments = emptyList(); guard = null
        state = "error"; error = reason
        val notify = failureListener
        failureListener = null
        notify?.invoke(reason)
    }
    private val listener = object : UtteranceProgressListener() {
        override fun onStart(id: String?) {
            handler.post {
                if (id != null && id == activeId) { startedAt = SystemClock.elapsedRealtime(); state = "speaking" }
            }
        }
        override fun onDone(id: String?) {
            handler.post {
                if (id == null || id != activeId) return@post
                activeId = null; handler.removeCallbacks(watchdog)
                if (guard?.invoke() == false) { stop(); return@post }
                finishedAt = SystemClock.elapsedRealtime()
                if (index + 1 < segments.size) { index++; speakCurrent() }
                else { state = "done"; releaseFocus(); segments = emptyList(); guard = null; failureListener = null }
            }
        }
        override fun onError(id: String?) { onError(id, TextToSpeech.ERROR) }
        override fun onError(id: String?, code: Int) {
            handler.post { if (id != null && id == activeId) fail("engine_error_" + code) }
        }
        override fun onStop(id: String?, interrupted: Boolean) {
            handler.post {
                if (id != null && id == activeId) { activeId = null; handler.removeCallbacks(watchdog); state = "paused"; releaseFocus() }
            }
        }
    }
    private suspend fun ready(): TextToSpeech {
        if (engine == null) {
            val signal = CompletableDeferred<Int>()
            init = signal
            engine = TextToSpeech(app) { code -> signal.complete(code) }
        }
        val status = withTimeoutOrNull(4500L) { init?.await() }
        if (status != TextToSpeech.SUCCESS) {
            // Reset only the unavailable Android engine, not an active Chirp fallback session.
            engine?.shutdown()
            engine = null
            init = null
            error(if (status == null) "tts_init_timeout" else "tts_init_failed")
        }
        val t = requireNotNull(engine)
        check(t.setOnUtteranceProgressListener(listener) == TextToSpeech.SUCCESS) { "tts_listener_failed" }
        return t
    }
    private fun voices(t: TextToSpeech): List<Voice> = t.voices.orEmpty()
        .filter { it.locale.language in listOf("pl", "en") && it.name.length <= 180 }
        .sortedWith(compareBy<Voice>({ it.locale.toLanguageTag() }, { it.isNetworkConnectionRequired }, { it.name }))
    private fun missing(v: Voice) = v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true
    private fun metadata(v: Voice) = JSONObject().put("voice",v.name).put("locale",v.locale.toLanguageTag())
        .put("quality",v.quality).put("latency",v.latency)
        .put("network",v.isNetworkConnectionRequired).put("missing_data",missing(v))
        .put("preferred",prefs.getString("voice_"+v.locale.language,null)==v.name)
    suspend fun list(language: String, offset: Int, limit: Int): JSONObject {
        require(language in listOf("pl","en","all") && offset >= 0 && limit in 1..20)
        val t = ready()
        val androidVoices = voices(t).filter { language=="all" || it.locale.language==language }
        val all=androidVoices.map(::metadata)+
            (if(language in listOf("pl","all")) BridgeChirp.voices.map(::cloudMetadata) else emptyList())
        val engines = JSONArray()
        t.engines.orEmpty().take(20).forEach { engines.put(JSONObject().put("package",it.name).put("label",it.label)) }
        return JSONObject().put("default_engine",t.defaultEngine).put("engines",engines)
            .put("voices",JSONArray(all.drop(offset).take(limit))).put("total",all.size).put("android_total",androidVoices.size)
            .put("scope","default_engine").put("state",state)
    }
    private fun cloudMetadata(name:String)=JSONObject().put("voice",name).put("locale","pl-PL")
        .put("quality",0).put("latency",0).put("network",true).put("missing_data",!chirp.configured())
        .put("preferred",prefs.getString("voice_pl",null)==name).put("provider","google_chirp3")
    private suspend fun choose(language: String, name: String?, rate: Int, pitch: Int, allowNetwork: Boolean): Voice {
        require(language in listOf("pl","en") && rate in 50..200 && pitch in 50..200)
        val t = ready()
        val requested = name ?: prefs.getString("voice_"+language,null)
        val v = voices(t).firstOrNull { it.name==requested && it.locale.language==language }
            ?: error("choose_voice_first")
        require(!missing(v)) { "voice_data_missing" }
        require(!v.isNetworkConnectionRequired || allowNetwork) { "network_voice_requires_opt_in" }
        check(t.setVoice(v)==TextToSpeech.SUCCESS && t.voice?.name==v.name) { "voice_selection_failed" }
        check(t.setSpeechRate(rate/100f)==TextToSpeech.SUCCESS && t.setPitch(pitch/100f)==TextToSpeech.SUCCESS) { "speech_settings_failed" }
        voiceName = v.name
        return v
    }
    data class Preferences(val voice: String?, val rate: Int, val pitch: Int, val network: Boolean)
    fun preferences(language: String): Preferences {
        require(language in listOf("pl", "en"))
        return Preferences(prefs.getString("voice_"+language,null),
            prefs.getInt("rate_"+language,100).coerceIn(50,200),
            prefs.getInt("pitch_"+language,100).coerceIn(50,200),
            prefs.getBoolean("network_"+language,false))
    }
    fun preferredLanguage(): String = prefs.getString("last_language","pl")?.takeIf { it in listOf("pl","en") } ?: "pl"
    fun readingMode(): String = prefs.getString("reading_mode","saved")?.takeIf { it in listOf("saved","auto","pl","en") } ?: "saved"
    fun setReadingMode(mode: String) {
        require(mode in listOf("saved","auto","pl","en"))
        check(prefs.edit().putString("reading_mode",mode).commit() && readingMode() == mode) { "voice_save_failed" }
    }
    fun localReadingLanguage(detected: String?): String = when(val mode = readingMode()) {
        "pl","en" -> mode
        "auto" -> detected?.takeIf { it in listOf("pl","en") } ?: preferredLanguage()
        else -> preferredLanguage()
    }
    fun reset(language: String): JSONObject {
        require(language in listOf("pl","en"))
        stop()
        check(prefs.edit().remove("voice_"+language).remove("rate_"+language).remove("pitch_"+language).remove("network_"+language).commit()) { "voice_save_failed" }
        return JSONObject().put("language",language).put("reset",true)
    }
    suspend fun select(language: String, name: String, rate: Int, pitch: Int, allowNetwork: Boolean): JSONObject {
        stop()
        val cloud=BridgeChirp.isVoice(name)
        require(language in listOf("pl","en") && rate in 50..200 && pitch in 50..200)
        val row=if(cloud){
            require(language=="pl" && chirp.configured()){ "chirp_not_configured" }
            require(allowNetwork){ "network_voice_requires_opt_in" }
            cloudMetadata(name)
        }else metadata(choose(language,name,rate,pitch,allowNetwork))
        val editor=prefs.edit().putString("voice_"+language,name).putInt("rate_"+language,rate)
            .putInt("pitch_"+language,if(cloud)100 else pitch).putBoolean("network_"+language,allowNetwork)
            .putString("last_language",language)
        if(!cloud && !row.optBoolean("network"))editor.putString("local_voice_"+language,name)
        check(editor.commit()) { "voice_save_failed" }
        val saved = preferences(language)
        check(saved == Preferences(name,rate,if(cloud)100 else pitch,allowNetwork) &&
            preferredLanguage()==language) { "voice_save_failed" }
        return row.put("preferred",true)
    }
    suspend fun audition(language: String, name: String, rate: Int, pitch: Int, allowNetwork: Boolean): JSONObject {
        val sample = if(language=="pl") "Kiedy wieczorem spoglądamy w niebo, trudno uwierzyć, jak daleko znajdują się gwiazdy. Czy jesteśmy sami we Wszechświecie? Światło niektórych gwiazd podróżowało przez tysiące lat, zanim dotarło do Ziemi."
            else "When we look up at the sky in the evening, it is hard to believe how far away the stars are. Are we alone in the universe? The light from some stars travelled for thousands of years before reaching Earth."
        return start(sample,language,name,rate,pitch,allowNetwork,false,null)
    }
    private fun split(text: String, locale: Locale): List<String> {
        val normalized = text.replace(Regex("\\s+")," ").trim()
        val result = mutableListOf<String>()
        val maximum = minOf(500,TextToSpeech.getMaxSpeechInputLength())
        val sentences = BreakIterator.getSentenceInstance(locale)
        sentences.setText(normalized)
        var start = sentences.first()
        var end = sentences.next()
        val buffer = StringBuilder()
        while(end != BreakIterator.DONE) {
            var sentence = normalized.substring(start,end).trim()
            while(sentence.length > maximum) {
                if(buffer.isNotEmpty()) { result.add(buffer.toString());buffer.clear() }
                var cut = sentence.lastIndexOf(' ',maximum).takeIf { it > maximum/2 } ?: maximum
                if(cut < sentence.length && Character.isHighSurrogate(sentence[cut-1]))cut--
                result.add(sentence.substring(0,cut).trim());sentence=sentence.substring(cut).trim()
            }
            if(buffer.length+sentence.length+1>maximum) { result.add(buffer.toString());buffer.clear() }
            if(sentence.isNotEmpty()) { if(buffer.isNotEmpty())buffer.append(' ');buffer.append(sentence) }
            start=end;end=sentences.next()
        }
        if(buffer.isNotEmpty())result.add(buffer.toString())
        return result
    }
    suspend fun start(text: String, language: String, name: String?, rate: Int, pitch: Int,
                      allowNetwork: Boolean, limited: Boolean, stillValid: (() -> Boolean)?,
                      onFailure: ((String) -> Unit)? = null): JSONObject {
        require(text.isNotBlank() && text.length <= 60000)
        stop()
        require(language in listOf("pl","en") && rate in 50..200 && pitch in 50..200)
        val requested=name?:prefs.getString("voice_"+language,null)
        activeLanguage=language;activeRate=rate
        cloudVoice=null;fallbackName=null;fallbackReason=null
        val locale=if(BridgeChirp.isVoice(requested)){
            require(language=="pl" && allowNetwork){ "network_voice_requires_opt_in" }
            require(chirp.configured()) { "chirp_not_configured" }
            // Google synthesis does not depend on the Android speech engine being available.
            // Discover a local fallback only if Google later fails.
            fallbackName=prefs.getString("local_voice_pl",null)
            cloudVoice=requested;cloudRate=rate;voiceName=requested
            Locale.forLanguageTag("pl-PL")
        } else choose(language,name,rate,pitch,allowNetwork).locale
        require(stillValid?.invoke()!=false) { "page_changed" }
        segments = split(text,locale)
        require(segments.isNotEmpty()) { "no_readable_text" }
        guard = stillValid; failureListener = onFailure; truncated=limited; index=0; error=null
        if(!requestFocus())fail("audio_focus_denied") else speakCurrent()
        return status()
    }
    private fun speakCurrent() {
        if(index !in segments.indices||guard?.invoke()==false) { fail("speech_unavailable");return }
        val id=UUID.randomUUID().toString()
        activeId=id;requestedAt=SystemClock.elapsedRealtime();startedAt=null;finishedAt=null;state="queued"
        val cloud=cloudVoice
        if(cloud!=null){speakCloud(id,cloud);return}
        val t=engine?:run{fail("speech_unavailable");return}
        val rc=t.speak(segments[index],TextToSpeech.QUEUE_FLUSH,Bundle(),id)
        if(rc!=TextToSpeech.SUCCESS) { fail("speak_rejected");return }
        handler.removeCallbacks(watchdog);handler.postDelayed(watchdog,500)
    }
    private fun speakCloud(id:String,name:String){
        val part=segments[index]
        handler.removeCallbacks(watchdog);handler.postDelayed(watchdog,500)
        cloudJob=cloudScope.launch {
            try{
                val bytes=chirp.synthesize(part,name,cloudRate)
                if(activeId!=id || guard?.invoke()==false){bytes.fill(0);return@launch}
                cloudBytes=bytes
                val player=MediaPlayer()
                cloudPlayer=player
                player.setDataSource(object:MediaDataSource(){
                    override fun getSize()=bytes.size.toLong()
                    override fun readAt(position:Long,buffer:ByteArray,offset:Int,size:Int):Int{
                        if(position<0||position>=bytes.size)return -1
                        val n=minOf(size,bytes.size-position.toInt())
                        bytes.copyInto(buffer,offset,position.toInt(),position.toInt()+n);return n
                    }
                    override fun close(){}
                })
                player.setAudioStreamType(AudioManager.STREAM_MUSIC)
                player.setOnPreparedListener{
                    if(activeId==id && guard?.invoke()!=false){
                        try{it.start();startedAt=SystemClock.elapsedRealtime();state="speaking"}
                        catch(_:Exception){fail("chirp_playback_failed")}
                    }else if(activeId==id)stop()
                }
                player.setOnCompletionListener{
                    if(activeId!=id)return@setOnCompletionListener
                    cloudPlayer?.release();cloudPlayer=null;cloudBytes?.fill(0);cloudBytes=null
                    activeId=null;handler.removeCallbacks(watchdog);finishedAt=SystemClock.elapsedRealtime()
                    if(guard?.invoke()==false){stop();return@setOnCompletionListener}
                    if(index+1<segments.size){index++;speakCurrent()}
                    else{state="done";releaseFocus();segments=emptyList();guard=null;failureListener=null}
                }
                player.setOnErrorListener{_,_,_->if(activeId==id)fail("chirp_playback_failed");true}
                player.prepareAsync()
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                if(activeId!=id)return@launch
                if(guard?.invoke()==false){stop();return@launch}
                fallbackReason=e.message?.takeIf{it.matches(Regex("chirp_[a-z_]+|chirp_http_[0-9]{3}"))}?:"chirp_unavailable"
                cloudPlayer?.release();cloudPlayer=null;cloudBytes?.fill(0);cloudBytes=null
                try{
                    val t=ready()
                    val candidates=voices(t).filter{it.locale.language=="pl" && !it.isNetworkConnectionRequired && !missing(it)}
                    val local=(candidates.firstOrNull{it.name==fallbackName}?:candidates.firstOrNull())?.name
                    if(activeId!=id)return@launch
                    if(local==null){fail("chirp_no_local_fallback");return@launch}
                    choose("pl",local,cloudRate,100,false)
                    if(activeId!=id)return@launch
                    if(guard?.invoke()==false){stop();return@launch}
                    cloudVoice=null;cloudJob=null;speakCurrent()
                }catch(e:CancellationException){throw e}
                catch(_:Exception){if(activeId==id)fail("chirp_no_local_fallback")}
            }
        }
    }
    fun pause(): JSONObject {
        if(activeId!=null) { invalidate();releaseFocus();state="paused" }
        return status()
    }
    fun resume(): JSONObject {
        if(state=="paused"&&segments.isNotEmpty()) {
            if(!requestFocus())fail("audio_focus_denied") else speakCurrent()
        }
        return status()
    }
    fun hasPlayback(): Boolean {
        if(guard?.invoke()==false) { stop(); return false }
        return segments.isNotEmpty() && state in listOf("queued","speaking","paused")
    }
    fun adjustRate(delta:Int):Int {
        require(delta in listOf(-10,10) && hasPlayback())
        val next=(activeRate+delta).coerceIn(50,200)
        if(cloudVoice==null){
            check(engine?.setSpeechRate(next/100f)==TextToSpeech.SUCCESS){"speech_settings_failed"}
        }else cloudRate=next
        activeRate=next
        // Persist the preference without restarting/rebilling the current segment.
        check(prefs.edit().putInt("rate_"+activeLanguage,next).commit()){"voice_save_failed"}
        return next
    }
    fun toggle(): JSONObject = if(state=="paused") resume() else pause()
    fun step(direction: String): JSONObject {
        require(direction in listOf("previous","next"))
        if(hasPlayback()) {
            val wasPaused=state=="paused"
            invalidate()
            index=(index + (if(direction=="next") 1 else -1)).coerceIn(0,segments.lastIndex)
            if(wasPaused)state="paused"
            else if(!requestFocus())fail("audio_focus_denied") else speakCurrent()
        }
        return status()
    }
    fun stop(): JSONObject {
        invalidate();releaseFocus();segments=emptyList();guard=null;failureListener=null;index=0;state="idle";error=null;truncated=false
        cloudVoice=null;fallbackName=null;fallbackReason=null
        requestedAt=0L;startedAt=null;finishedAt=null
        return status()
    }
    fun status(): JSONObject = JSONObject().put("state",state).put("voice",voiceName ?: JSONObject.NULL)
        .put("segment",if(segments.isEmpty()) 0 else index+1).put("segments",segments.size)
        .put("truncated",truncated).put("error",error ?: JSONObject.NULL)
        .put("provider",if(cloudVoice!=null)"google_chirp3" else "android")
        .put("fallback_reason",fallbackReason?:JSONObject.NULL).put("rate",activeRate)
        .put("start_ms",startedAt?.minus(requestedAt) ?: JSONObject.NULL)
        .put("done_ms",finishedAt?.minus(requestedAt) ?: JSONObject.NULL)
    fun close() { stop();engine?.shutdown();engine=null;init=null }
}
