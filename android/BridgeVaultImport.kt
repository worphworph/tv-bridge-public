package com.phlox.tvwebbrowser.activity.main

import android.os.SystemClock
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/** One-use ephemeral RSA-OAEP/AES-GCM import. Only ciphertext passes the relay. */
internal object BridgeVaultImport {
    private data class Plan(val id:String,val key:KeyPair,val expires:Long,val name:String,
        val origin:String,val kind:String,val username:String,val entryId:String?,val revision:Int?,var approved:Boolean=false)
    private var plan:Plan?=null
    private const val PREFIX="tvbridge:vault-import:v1:"
    private fun b64(bytes:ByteArray)=Base64.encodeToString(bytes,Base64.NO_WRAP)
    private fun decode(s:String)=Base64.decode(s,Base64.NO_WRAP)
    @Synchronized private fun install(p:Plan){plan=p}
    @Synchronized fun approve(id:String):Boolean {
        val p=plan?:return false
        if(p.id!=id||SystemClock.elapsedRealtime()>=p.expires)return false
        p.approved=true
        return true
    }
    @Synchronized fun cancel(id:String){if(plan?.id==id)plan=null}
    @Synchronized private fun consume(id:String):Plan {
        val p=plan?:error("import_unavailable")
        require(p.id==id&&p.approved&&SystemClock.elapsedRealtime()<p.expires){"import_not_approved_or_expired"}
        plan=null
        return p
    }
    suspend fun prepare(vault:BridgeVault,a:JSONObject):JSONObject=withContext(Dispatchers.IO){
        val name=a.getString("name")
        val origin=BridgeVault.origin(a.getString("origin"))
        val kind=a.getString("kind")
        val username=a.optString("username")
        require(name.isNotBlank()&&name==name.trim()&&name.length<=80&&name.none{it.code<32||it.code==127})
        require(kind in listOf("password","api_key")&&username.length<=254&&username.none{it.code<32||it.code==127})
        require(kind=="password"||username.isEmpty())
        require(a.has("entry_id")==a.has("revision"))
        val entryId=if(a.has("entry_id"))a.getString("entry_id") else null
        val revision=if(a.has("revision"))a.getInt("revision") else null
        if(entryId!=null){
            val rows=vault.list()
            require((0 until rows.length()).any{i->val row=rows.getJSONObject(i)
                row.getString("id")==entryId&&row.getInt("revision")==revision&&row.getString("origin")==origin&&row.getString("kind")==kind})
        }
        val pair=KeyPairGenerator.getInstance("RSA").apply{initialize(2048,SecureRandom())}.generateKeyPair()
        val id=UUID.randomUUID().toString().replace("-","")
        val pub=pair.public.encoded
        val fingerprint=MessageDigest.getInstance("SHA-256").digest(pub).take(8).joinToString(""){"%02x".format(it.toInt() and 255)}
        val p=Plan(id,pair,SystemClock.elapsedRealtime()+300000L,name,origin,kind,username,entryId,revision)
        install(p)
        JSONObject().put("import_id",id).put("public_key",b64(pub)).put("fingerprint",fingerprint)
            .put("name",name).put("origin",origin).put("kind",kind).put("expires_in_seconds",300)
    }
    suspend fun complete(vault:BridgeVault,a:JSONObject):JSONObject=withContext(Dispatchers.IO){
        val p=consume(a.getString("import_id"))
        val wrapped=decode(a.getString("wrapped_key"))
        val iv=decode(a.getString("iv"))
        val encrypted=decode(a.getString("ciphertext"))
        require(wrapped.size==256&&iv.size==12&&encrypted.size in 17..8208)
        val rsa=Cipher.getInstance("RSA/ECB/OAEPPadding")
        rsa.init(Cipher.DECRYPT_MODE,p.key.private,OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA256,PSource.PSpecified.DEFAULT))
        val key=rsa.doFinal(wrapped)
        var raw:ByteArray?=null
        try{
            require(key.size==32)
            val aes=Cipher.getInstance("AES/GCM/NoPadding")
            aes.init(Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,iv))
            aes.updateAAD((PREFIX+p.id).toByteArray(Charsets.UTF_8))
            val decoded=aes.doFinal(encrypted)
            raw=decoded
            val secret=Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(decoded)).toString()
            require(secret.length in 1..2048)
            vault.save(p.name,p.origin,p.kind,secret,p.entryId,p.revision,p.username)
        }finally{key.fill(0);raw?.fill(0)}
    }
}
