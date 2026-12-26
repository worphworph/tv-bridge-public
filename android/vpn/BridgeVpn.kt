package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import com.wireguard.config.Interface
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One optional, user-consented, app-only tunnel. No vendor service credentials. */
internal object BridgeVpn {
    const val MAX_PROFILE_BYTES = 32768
    private const val MAX_PROFILES = 8
    private const val ALIAS = "tv_bridge_vpn_aes_v1"
    private val aad = "org.tvbridge.browser/vpn/v1".toByteArray()
    private var backend: GoBackend? = null
    private var selected: String? = null
    private val tunnel = object : Tunnel {
        override fun getName() = "tvbridge"
        override fun onStateChange(newState: Tunnel.State) {}
    }
    fun allowed() = !com.phlox.tvwebbrowser.AppContext.kidsProfile &&
        !com.phlox.tvwebbrowser.AppContext.provideConfig().incognitoMode

    // Only the browser's actual application ID is included. Discard any imported app policy.
    // Require a full dual-stack route, one peer, a server endpoint and explicit DNS.
    internal fun scopedConfig(text: String, packageName: String): Config {
        require(text.toByteArray(Charsets.UTF_8).size in 1..MAX_PROFILE_BYTES)
        val parsed = Config.parse(text.byteInputStream())
        val src = parsed.getInterface()
        val peer = parsed.peers.single()
        val routes=peer.allowedIps.filter { it.mask==0 }.map { it.address.address.size }.toSet()
        require(4 in routes && 16 in routes)
        require(peer.endpoint.isPresent && src.addresses.isNotEmpty() && src.dnsServers.isNotEmpty())
        val builder = Interface.Builder().setKeyPair(src.keyPair).addAddresses(src.addresses)
            .addDnsServers(src.dnsServers).addDnsSearchDomains(src.dnsSearchDomains)
            .includeApplication(packageName)
        src.listenPort.ifPresent { builder.setListenPort(it) }
        src.mtu.ifPresent { builder.setMtu(it) }
        return Config.Builder().setInterface(builder.build()).addPeer(peer).build()
    }

    private fun file(c: Context) = AtomicFile(File(c.noBackupFilesDir, "tv-bridge-vpn-v1.json"))
    private fun key(create: Boolean): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS,null) as? SecretKey)?.let { return it }
        require(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }
    private fun load(c: Context): JSONObject {
        val f = file(c)
        val bytes = try { f.readFully() } catch (e: java.io.FileNotFoundException) {
            if (f.baseFile.exists() || File(f.baseFile.path+".bak").exists()) throw e
            return JSONObject()
        }
        require(bytes.size <= 512*1024)
        val box = JSONObject(String(bytes,Charsets.UTF_8))
        require(box.getInt("v")==1)
        val iv=Base64.decode(box.getString("iv"),Base64.NO_WRAP)
        require(iv.size==12)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,iv))
        cipher.updateAAD(aad)
        val plain=cipher.doFinal(Base64.decode(box.getString("data"),Base64.NO_WRAP))
        return try { JSONObject(String(plain,Charsets.UTF_8)) } finally { plain.fill(0) }
    }
    private fun save(c:Context,data:JSONObject) {
        val f=file(c)
        val plain=data.toString().toByteArray(Charsets.UTF_8)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        val encrypted=try {
            require(plain.size<=350*1024)
            cipher.init(Cipher.ENCRYPT_MODE,key(!f.baseFile.exists()))
            cipher.updateAAD(aad)
            cipher.doFinal(plain)
        } finally { plain.fill(0) }
        val bytes=JSONObject().put("v",1).put("iv",Base64.encodeToString(cipher.iv,Base64.NO_WRAP))
            .put("data",Base64.encodeToString(encrypted,Base64.NO_WRAP)).toString().toByteArray()
        require(bytes.size<=512*1024)
        val stream=f.startWrite()
        try { stream.write(bytes); f.finishWrite(stream) } catch(e:Exception){f.failWrite(stream);throw e}
    }
    @Synchronized fun profiles(c:Context):List<String> = load(c).keys().asSequence().toList().sorted()
    @Synchronized fun add(c:Context,name:String,text:String) {
        require(allowed())
        require(name.length in 1..60 && name.none { it.isISOControl() })
        val rows=load(c)
        require(rows.length()<MAX_PROFILES && !rows.has(name))
        val scoped=scopedConfig(text,c.packageName)
        rows.put(name,scoped.toWgQuickString())
        save(c,rows)
    }
    @Synchronized fun remove(c:Context,name:String){
        require(allowed())
        require(selected!=name || backend?.getState(tunnel)!=Tunnel.State.UP)
        val rows=load(c);rows.remove(name);save(c,rows)
    }
    @Synchronized fun forgetAll(c:Context){
        require(allowed())
        disconnect()
        file(c).delete()
        KeyStore.getInstance("AndroidKeyStore").apply {load(null);deleteEntry(ALIAS)}
    }
    fun otherVpnVisible(c:Context):Boolean {
        val cm=c.getSystemService(ConnectivityManager::class.java)
        return cm?.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)==true
    }
    @Synchronized fun connect(c:Context,name:String){
        require(allowed())
        require(VpnService.prepare(c)==null)
        val existing=backend
        require(existing?.getState(tunnel)!=Tunnel.State.UP)
        require(!otherVpnVisible(c))
        val config=scopedConfig(load(c).getString(name),c.packageName)
        val instance=existing ?: GoBackend(c.applicationContext).also {backend=it}
        try {
            check(instance.setState(tunnel,Tunnel.State.UP,config)==Tunnel.State.UP)
            selected=name
        } catch(e:Exception){
            runCatching {instance.setState(tunnel,Tunnel.State.DOWN,null)}
            selected=null
            throw e
        }
    }
    @Synchronized fun disconnect(){
        backend?.let {
            check(it.setState(tunnel,Tunnel.State.DOWN,null)==Tunnel.State.DOWN)
        }
        selected=null
    }
    data class Status(val up:Boolean,val name:String?,val handshake:Long,val rx:Long,val tx:Long)
    @Synchronized fun status():Status {
        val b=backend ?: return Status(false,null,0,0,0)
        if (b.getState(tunnel)!=Tunnel.State.UP) return Status(false,null,0,0,0)
        val stats=b.getStatistics(tunnel)
        val handshake=stats.peers().mapNotNull { stats.peer(it)?.latestHandshakeEpochMillis() }.maxOrNull() ?: 0
        return Status(true,selected,handshake,stats.totalRx(),stats.totalTx())
    }
}
