package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.util.AtomicFile
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.ByteArrayOutputStream
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.HttpsURLConnection

/** Native, opt-in Google synthesis. Credentials and article text never enter the relay. */
internal class BridgeChirp(context: Context) {
    companion object {
        const val ORIGIN = "https://texttospeech.googleapis.com"
        const val LIMIT = 900000
        private const val PREFIX = "pl-PL-Chirp3-HD-"
        private val lock = Any()
        val female = listOf("Achernar","Aoede","Autonoe","Callirrhoe","Despina","Erinome","Gacrux","Kore","Laomedeia","Leda","Pulcherrima","Sulafat","Vindemiatrix","Zephyr")
        val male = listOf("Achird","Algenib","Algieba","Alnilam","Charon","Enceladus","Fenrir","Iapetus","Orus","Puck","Rasalgethi","Sadachbia","Sadaltager","Schedar","Umbriel","Zubenelgenubi")
        val voices = (female + male).sorted().map { PREFIX + it }
        fun isVoice(name: String?) = name != null && name in voices
        fun month(now: Long): String {
            // Pacific calendar boundary is no earlier than UTC.
            return SimpleDateFormat("yyyy-MM",Locale.ROOT).apply {
                timeZone=TimeZone.getTimeZone("America/Los_Angeles")
            }.format(Date(now))
        }
    }
    private val app = context.applicationContext
    private val binding = app.getSharedPreferences("tv_bridge_chirp_binding_v1",Context.MODE_PRIVATE)
    private val ledger = AtomicFile(File(app.noBackupFilesDir,"tv-bridge-chirp-budget-v1.json"))
    data class Budget(val month: String,val used: Int)
    private fun readBudget(): Budget? {
        val bytes=try { ledger.readFully() } catch(e:java.io.FileNotFoundException) {
            if(ledger.baseFile.exists() || File(ledger.baseFile.path+".bak").exists()) throw e
            return null
        }
        require(bytes.size in 1..512) { "chirp_budget_unavailable" }
        val row=JSONObject(String(bytes,Charsets.UTF_8))
        require(row.getInt("version")==1)
        val period=row.getString("month")
        val used=row.getInt("used")
        require(period.matches(Regex("[0-9]{4}-(0[1-9]|1[0-2])")) && used in 0..LIMIT)
        return Budget(period,used)
    }
    private fun currentBudget(): Budget {
        val now=month(System.currentTimeMillis())
        val old=readBudget()
        require(old==null || old.month<=now) { "chirp_clock_rollback" }
        return if(old?.month==now) old else Budget(now,0)
    }
    fun usage(): Budget = synchronized(lock) { currentBudget() }
    internal fun reserve(bytes:Int) = synchronized(lock) {
        require(bytes in 1..5000)
        val old=currentBudget()
        require(bytes<=LIMIT-old.used) { "chirp_monthly_limit" }
        val payload=JSONObject().put("version",1).put("month",old.month).put("used",old.used+bytes)
            .toString().toByteArray(Charsets.UTF_8)
        val stream=ledger.startWrite()
        try { stream.write(payload);ledger.finishWrite(stream) }
        catch(e:Exception){ledger.failWrite(stream);throw e}
    }
    fun configured() = binding.contains("entry_id") && binding.getInt("revision",0)>0
    // Only called from local UI, never from a remote action.
    suspend fun bind(id:String,revision:Int) {
        val key=BridgeVault(app).localApiKey(id,revision,ORIGIN)
        require(key.matches(Regex("AIza[0-9A-Za-z_-]{35}"))) { "chirp_key_format" }
        check(binding.edit().putString("entry_id",id).putInt("revision",revision).commit())
    }
    fun unbind() { check(binding.edit().clear().commit()) }
    suspend fun synthesize(text:String,voice:String,rate:Int):ByteArray=withContext(Dispatchers.IO) {
        require(isVoice(voice) && rate in 50..200 && text.isNotBlank())
        val count=text.toByteArray(Charsets.UTF_8).size
        require(count in 1..5000)
        val id=binding.getString("entry_id",null) ?: error("chirp_not_configured")
        val revision=binding.getInt("revision",0)
        val key=try { BridgeVault(app).localApiKey(id,revision,ORIGIN) }
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){error("chirp_key_unavailable")}
        require(key.matches(Regex("AIza[0-9A-Za-z_-]{35}"))) { "chirp_key_format" }
        ensureActive()
        // UTF-8 bytes conservatively upper-bound billable Unicode characters.
        // Reserve before the first network write, never refund ambiguous failures or retry automatically.
        reserve(count)
        ensureActive()
        val request=JSONObject()
            .put("input",JSONObject().put("text",text))
            .put("voice",JSONObject().put("languageCode","pl-PL").put("name",voice))
            .put("audioConfig",JSONObject().put("audioEncoding","MP3").put("speakingRate",rate/100.0))
            .toString().toByteArray(Charsets.UTF_8)
        val connection=URL(ORIGIN+"/v1/text:synthesize").openConnection() as HttpsURLConnection
        try {
            connection.requestMethod="POST";connection.instanceFollowRedirects=false
            connection.connectTimeout=5000;connection.readTimeout=15000
            connection.useCaches=false;connection.doOutput=true
            connection.setRequestProperty("Content-Type","application/json; charset=utf-8")
            connection.setRequestProperty("X-Goog-Api-Key",key)
            connection.setFixedLengthStreamingMode(request.size)
            connection.outputStream.use{it.write(request)}
            val code=connection.responseCode
            if(code!=200) error(when(code){
                400->"chirp_invalid_request";401,403->"chirp_auth_rejected";429->"chirp_provider_quota"
                else->"chirp_http_"+code
            })
            val out=ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer=ByteArray(8192)
                while(true){ensureActive();val n=input.read(buffer);if(n<0)break
                    require(out.size()+n<=2097152){"chirp_response_too_large"};out.write(buffer,0,n)}
            }
            val response=JSONObject(String(out.toByteArray(),Charsets.UTF_8))
            val audio=Base64.decode(response.getString("audioContent"),Base64.DEFAULT)
            require(audio.size in 1..1572864) { "chirp_audio_invalid" }
            ensureActive()
            audio
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){
            val safe=e.message?.takeIf{it.matches(Regex("chirp_[a-z_]+|chirp_http_[0-9]{3}"))}
            error(safe?:"chirp_transport_failed")
        } finally {connection.disconnect();request.fill(0)}
    }
}
