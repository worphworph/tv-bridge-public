package com.phlox.tvwebbrowser.activity.main

import java.net.URI
import java.util.Locale

/** Pure exact draft and observed URL guards. No page scripting or input replay. */
internal object BridgeNativeAddressPolicy {
    const val LIMIT = 2048
    private fun safe(text:String) = text.length <= LIMIT && text.none { it.isISOControl() }
    private fun boundary(text:String,index:Int) =
        index <= 0 || index >= text.length || !(text[index-1].isHighSurrogate() && text[index].isLowSurrogate())
    fun draft(before:String,expected:String,operation:String,text:String?=null,start:Int?=null,end:Int?=null):String? {
        if(before!=expected || !safe(before))return null
        val value=when(operation){
            "go" -> if(text==null&&start==null&&end==null)before else return null
            "set" -> if(text!=null&&start==null&&end==null)text else return null
            "replace" -> {
                if(text==null||start==null||end==null||start !in 0..end||end>before.length||
                    !boundary(before,start)||!boundary(before,end))return null
                before.replaceRange(start,end,text)
            }
            else -> return null
        }
        return value.takeIf { safe(it)&&it.isNotBlank() }
    }
    private data class HttpIdentity(val scheme:String,val host:String,val port:Int,val path:String,val query:String?,val fragment:String?)
    private fun identity(url:String):HttpIdentity? = runCatching {
        val u=URI(url).normalize()
        val scheme=u.scheme?.lowercase(Locale.ROOT) ?: return null
        if(scheme !in setOf("http","https")||u.userInfo!=null||u.host.isNullOrEmpty())return null
        HttpIdentity(scheme,u.host.lowercase(Locale.ROOT),if(u.port>=0)u.port else if(scheme=="https")443 else 80,
            u.rawPath?.takeIf { it.isNotEmpty() } ?: "/",u.rawQuery,u.rawFragment)
    }.getOrNull()
    /** URL alternative protects the actual selected document, never an
     * unobserved editor draft or a truncated public display string. */
    fun currentGuard(expected:String,actual:String,generatedAlias:String?):Boolean {
        if(!safe(expected))return false
        if(expected==actual&&(identity(expected)!=null||expected=="about:blank"))return true
        return generatedAlias!=null&&expected==generatedAlias&&Regex("about:blank#tvbridge-[a-f0-9]{24}").matches(expected)
    }
    fun sameUrl(expected:String,actual:String?):Boolean {
        val a=identity(expected) ?: return false
        return actual!=null&&a==identity(actual)
    }
}
