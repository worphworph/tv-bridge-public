package com.phlox.tvwebbrowser.activity.main

import android.os.SystemClock
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.model.BrowserTab
import java.util.WeakHashMap

/** Explicit local permission, exact tab and HTTPS origin, never persisted. */
internal object BridgeSiteLeases {
    private data class Lease(val origin:String,val expires:Long)
    private val entries=WeakHashMap<BrowserTab,MutableMap<String,Lease>>()
    @Synchronized fun grant(tab:BrowserTab,origin:String,policy:String,seconds:Int) {
        require(!AppContext.kidsProfile&&!tab.incognito&&BridgeVault.pageOrigin(tab.url)==origin)
        require(policy in listOf("adblock","popups","dialogs")&&seconds in 30..900)
        entries.getOrPut(tab){mutableMapOf()}[policy]=Lease(origin,SystemClock.elapsedRealtime()+seconds*1000L)
    }
    @Synchronized fun clear(tab:BrowserTab,policy:String) {
        entries[tab]?.remove(policy)
        if(entries[tab]?.isEmpty()==true)entries.remove(tab)
    }
    @Synchronized fun remaining(tab:BrowserTab,policy:String):Int {
        val lease=entries[tab]?.get(policy)?:return 0
        val current=runCatching{BridgeVault.pageOrigin(tab.url)}.getOrNull()
        val millis=lease.expires-SystemClock.elapsedRealtime()
        if(AppContext.kidsProfile||tab.incognito||current!=lease.origin||millis<=0){clear(tab,policy);return 0}
        return ((millis+999)/1000).toInt()
    }
}
