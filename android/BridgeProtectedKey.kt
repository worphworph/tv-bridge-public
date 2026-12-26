package com.phlox.tvwebbrowser.activity.main

import android.os.SystemClock

/** Process-local one-use reference, not a secret. */
internal object BridgeProtectedKey {
    data class Plan(val url:String,val origin:String,val entryId:String,val revision:Int,val field:String,val expires:Long)
    private var pending:Plan?=null
    @Synchronized fun offer(url:String,origin:String,id:String,revision:Int,field:String){
        pending=Plan(url,origin,id,revision,field,SystemClock.elapsedRealtime()+60000L)
    }
    @Synchronized fun take():Plan?{
        val p=pending
        pending=null
        return p?.takeIf{SystemClock.elapsedRealtime()<it.expires}
    }
}
