package com.phlox.tvwebbrowser.activity.main

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** An explicitly local, display-only progress event. Never executes commands or opens files. */
internal object BridgeTermuxProgressPolicy {
    private val idPattern=Regex("^[a-f0-9-]{36}$")
    private const val maxBytes=1099511627776L
    fun accept(old: BridgeTransferProgress.Snapshot?, id: String, name: String, written: Long, total: Long):
        BridgeTransferProgress.Snapshot? {
        if (!idPattern.matches(id) || name.isBlank() || name.length>180 ||
            name.any { it.isISOControl() || it=='/' || it=='\\' } ||
            written !in 0L..maxBytes || total !in 0L..maxBytes || total>0 && written>total) return null
        val key="termux:$id"
        if(old!=null && old.id==key && (old.name!=name || old.written>written ||
            old.total>0 && old.total!=total))return null
        return BridgeTransferProgress.Snapshot(key,name,total,written,BridgeTransferProgress.Stage.DOWNLOADING)
    }
}

/** Registered only while the browser is resumed. A lost sender clears the indicator
 * after one timeout; there is no polling, background service, or transport mutation. */
internal class BridgeTermuxDownloadUi(private val context: Context) {
    companion object { const val ACTION="org.tvbridge.browser.TERMUX_DOWNLOAD_PROGRESS" }
    private val main=Handler(Looper.getMainLooper())
    private val mutable=MutableStateFlow<BridgeTransferProgress.Snapshot?>(null)
    val state=mutable.asStateFlow()
    private var registered=false
    private val expire=Runnable { mutable.value=null }
    private val receiver=object: BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if(intent.action!=ACTION || !registered)return
            try {
                val id=intent.getStringExtra("id") ?: return
                val stage=intent.getStringExtra("state") ?: return
                if(stage=="finished" || stage=="failed"){
                    if(mutable.value?.id=="termux:$id"){main.removeCallbacks(expire);mutable.value=null}
                    return
                }
                if(stage!="progress")return
                val next=BridgeTermuxProgressPolicy.accept(mutable.value,id,intent.getStringExtra("name") ?: return,
                    intent.getLongExtra("written",-1),intent.getLongExtra("total",-1)) ?: return
                mutable.value=next
                main.removeCallbacks(expire)
                main.postDelayed(expire,30_000L)
            }catch(_: RuntimeException){ /* Malformed external progress never affects downloads. */ }
        }
    }
    fun start(){
        if(registered)return
        try{
            ContextCompat.registerReceiver(context,receiver,IntentFilter(ACTION),ContextCompat.RECEIVER_EXPORTED)
            registered=true
        }catch(_: RuntimeException){registered=false}
    }
    fun stop(){
        if(registered)runCatching{context.unregisterReceiver(receiver)}
        registered=false
        main.removeCallbacks(expire)
        mutable.value=null
    }
}
