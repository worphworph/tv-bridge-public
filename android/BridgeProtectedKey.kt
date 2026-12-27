package com.phlox.tvwebbrowser.activity.main

import android.os.SystemClock

/** Process-local one-use reference, not a secret. */
internal object BridgeProtectedKey {
    data class Item(val entryId:String,val revision:Int,val field:String)
    data class Plan(val url:String,val origin:String,val items:List<Item>,val autoApproved:Boolean,val expires:Long)
    private var pending:Plan?=null
    @Synchronized fun offer(url:String,origin:String,items:List<Item>,autoApproved:Boolean){
        require(items.size in 1..8)
        pending=Plan(url,origin,items.toList(),autoApproved,SystemClock.elapsedRealtime()+60000L)
    }
    @Synchronized fun take():Plan?{
        val p=pending
        pending=null
        return p?.takeIf{SystemClock.elapsedRealtime()<it.expires}
    }
}
