package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.security.KeyStore
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Device-local vault. No relay API for plaintext, no automatic clipboard use. */
internal class BridgeVault(context: Context) {
    companion object {
        private val lock = Any()
        private const val ALIAS = "tv_bridge_local_vault_aes_v1"
        private const val MAX_BYTES = 262144
        private const val MAX_ITEMS = 50
        private val AAD = "org.tvbridge.browser/vault/v1".toByteArray(Charsets.UTF_8)
        fun pageOrigin(input: String): String {
            val uri=URI(input)
            require(uri.userInfo==null && uri.scheme.equals("https",ignoreCase=true) && uri.host!=null)
            return origin(URI(uri.scheme,null,uri.host,uri.port,null,null,null).toString())
        }
        fun origin(input: String): String {
            val uri = URI(input.trim())
            require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() &&
                uri.userInfo == null && uri.query == null && uri.fragment == null &&
                (uri.path.isNullOrEmpty() || uri.path == "/") && (uri.port == -1 || uri.port in 1..65535)) { "invalid_origin" }
            val host = requireNotNull(uri.host).lowercase(Locale.ROOT)
            require(!host.endsWith(".") && host.length <= 253)
            return "https://" + host + (if (uri.port == -1 || uri.port == 443) "" else ":" + uri.port)
        }
    }
    private val file = AtomicFile(File(context.noBackupFilesDir, "tv-bridge-vault-v1.json"))
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(ALIAS, null)
        if (existing != null) return existing as SecretKey
        require(create) { "vault_key_missing" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build())
        }.generateKey()
    }
    private fun load(): JSONObject {
        val bytes = try { file.readFully() } catch (e: java.io.FileNotFoundException) {
            if (file.baseFile.exists() || File(file.baseFile.path+".bak").exists()) throw e
            return JSONObject()
        }
        require(bytes.size <= MAX_BYTES)
        val envelope = JSONObject(String(bytes,Charsets.UTF_8))
        require(envelope.getInt("version")==1)
        val iv = Base64.decode(envelope.getString("iv"),Base64.NO_WRAP)
        val ciphertext = Base64.decode(envelope.getString("ciphertext"),Base64.NO_WRAP)
        require(iv.size==12 && ciphertext.size>=16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,iv))
        cipher.updateAAD(AAD)
        val plaintext = cipher.doFinal(ciphertext)
        return try { JSONObject(String(plaintext,Charsets.UTF_8)) } finally { plaintext.fill(0) }
    }
    private fun store(data: JSONObject) {
        val plaintext=data.toString().toByteArray(Charsets.UTF_8)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        val ciphertext=try {
            require(plaintext.size<=MAX_BYTES/2) { "vault_size_limit" }
            cipher.init(Cipher.ENCRYPT_MODE,key(!file.baseFile.exists()))
            cipher.updateAAD(AAD)
            cipher.doFinal(plaintext)
        } finally { plaintext.fill(0) }
        require(cipher.iv.size==12)
        val envelope=JSONObject().put("version",1)
            .put("iv",Base64.encodeToString(cipher.iv,Base64.NO_WRAP))
            .put("ciphertext",Base64.encodeToString(ciphertext,Base64.NO_WRAP))
        val bytes=envelope.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size<=MAX_BYTES)
        val stream=file.startWrite()
        try { stream.write(bytes);file.finishWrite(stream) }
        catch(e:Exception){file.failWrite(stream);throw e}
    }
    private fun metadata(id:String,row:JSONObject)=JSONObject().put("id",id)
        .put("name",row.getString("name")).put("origin",row.getString("origin"))
        .put("kind",row.getString("kind")).put("revision",row.getInt("revision"))
        .put("username",row.optString("username")).put("allow_ai_fill",row.optBoolean("allow_ai_fill",false))
    private fun get(data:JSONObject,id:String,revision:Int):JSONObject {
        require(id.matches(Regex("[a-f0-9]{32}"))&&revision>0)
        val row=data.optJSONObject(id)?:error("vault_entry_missing")
        require(row.getInt("revision")==revision) { "vault_entry_changed" }
        return row
    }
    suspend fun list():JSONArray=withContext(Dispatchers.IO){
        synchronized(lock){
            val data=load()
            JSONArray(data.keys().asSequence().map{metadata(it,data.getJSONObject(it))}
                .sortedBy{it.getString("name").lowercase(Locale.ROOT)}.toList())
        }
    }
    // Local UI only. Never send this value through a BridgeActions receipt.
    suspend fun localReveal(id:String,revision:Int):String=withContext(Dispatchers.IO){
        synchronized(lock){get(load(),id,revision).getString("secret")}
    }
    data class Login(val username:String,val password:String)
    // Native-only use after local approval. Never include Login in a relay receipt.
    suspend fun localLogin(id:String,revision:Int,site:String,requireAuto:Boolean=false):Login=withContext(Dispatchers.IO){
        synchronized(lock){
            val row=get(load(),id,revision)
            require(row.getString("kind")=="password" && row.getString("origin")==origin(site)) { "vault_origin_mismatch" }
            require(!requireAuto||row.optBoolean("allow_ai_fill",false)){"vault_approval_required"}
            Login(row.optString("username"),row.getString("secret"))
        }
    }
    suspend fun save(name:String,site:String,kind:String,secret:String?,id:String?=null,revision:Int?=null,username:String?=null,allowAiFill:Boolean=false):JSONObject=withContext(Dispatchers.IO){
        require(name.isNotBlank()&&name==name.trim()&&name.length<=80&&name.none{it.code<32||it.code==127})
        require(kind in listOf("api_key","password"))
        require(username==null||username.length<=254&&username.none{it.code<32||it.code==127})
        val target=origin(site)
        require((id==null)==(revision==null))
        require(secret==null||secret.length in 1..2048&&secret.none{it.code<32||it.code==127})
        synchronized(lock){
            val data=load()
            val old=id?.let{get(data,it,requireNotNull(revision))}
            require(old!=null||data.length()<MAX_ITEMS)
            require(data.keys().asSequence().none{it!=id&&data.getJSONObject(it).getString("name").equals(name,ignoreCase=true)})
            // Moving an entry to a new site requires re-entering the value.
            require(secret!=null||old!=null&&old.getString("origin")==target&&old.getString("kind")==kind)
            val value=secret?:requireNotNull(old).getString("secret")
            val newId=id?:UUID.randomUUID().toString().replace("-","")
            val rev=(old?.getInt("revision")?:0)+1
            require(rev>0)
            val row=JSONObject().put("name",name).put("origin",target).put("kind",kind).put("secret",value).put("revision",rev)
                .put("username",if(kind=="password") username?:old?.optString("username").orEmpty() else "")
                .put("allow_ai_fill",allowAiFill)
            data.put(newId,row);store(data);metadata(newId,row)
        }
    }
    // The random password is generated and encrypted on-device. No plaintext receipt.
    suspend fun localApiKey(id:String,revision:Int,site:String,requireAuto:Boolean=false):String=withContext(Dispatchers.IO){
        synchronized(lock){
            val row=get(load(),id,revision)
            require(row.getString("kind")=="api_key"&&row.getString("origin")==origin(site)){"vault_origin_mismatch"}
            require(!requireAuto||row.optBoolean("allow_ai_fill",false)){"vault_approval_required"}
            row.getString("secret")
        }
    }
    suspend fun generate(name:String,site:String,username:String):JSONObject {
        val bytes=ByteArray(32)
        java.security.SecureRandom().nextBytes(bytes)
        val value=try { "Aa1!" + Base64.encodeToString(bytes,Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) }
            finally { bytes.fill(0) }
        return save(name,site,"password",value,username=username)
    }
    suspend fun rename(id:String,revision:Int,name:String):JSONObject=withContext(Dispatchers.IO){
        require(name.isNotBlank()&&name==name.trim()&&name.length<=80&&name.none{it.code<32||it.code==127})
        synchronized(lock){
            val data=load()
            val row=get(data,id,revision)
            require(data.keys().asSequence().none{it!=id&&data.getJSONObject(it).getString("name").equals(name,ignoreCase=true)})
            val next=revision+1
            require(next>0)
            row.put("name",name).put("revision",next)
            store(data)
            metadata(id,row)
        }
    }
    suspend fun delete(id:String,revision:Int):Unit=withContext(Dispatchers.IO){
        synchronized(lock){val data=load();get(data,id,revision);data.remove(id);store(data)}
    }
}
