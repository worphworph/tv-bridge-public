package com.phlox.tvwebbrowser.browser.adblock

import java.net.URI

/** A removeparam result must be a strict ordered subset of the original raw query.
 * No origin, path, fragment, encoding or surviving parameter changes. */
internal object BridgeQueryRewrite {
    fun validate(original:String, candidate:String):String? {
        if(original==candidate || original.length>16384 || candidate.length>16384 ||
            candidate.length>=original.length) return null
        return try {
            val a=URI(original); val b=URI(candidate)
            if(a.scheme !in setOf("http","https")||a.host==null||a.rawUserInfo!=null||
                a.scheme!=b.scheme||a.rawAuthority!=b.rawAuthority||
                a.rawPath!=b.rawPath||a.rawFragment!=b.rawFragment) return null
            val before=a.rawQuery?.split('&') ?: return null
            val after=b.rawQuery?.split('&') ?: emptyList()
            if(before.size>256||after.size>=before.size)return null
            var i=0
            for(part in after){
                while(i<before.size&&before[i]!=part)i++
                if(i==before.size)return null
                i++
            }
            candidate
        }catch(_:Exception){null}
    }
}
