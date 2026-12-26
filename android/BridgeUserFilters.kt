package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.net.Uri
import com.phlox.tvwebbrowser.AppContext
import org.json.JSONArray
import org.json.JSONObject

/** Local page-scoped cosmetic rules, never arbitrary CSS. */
internal object BridgeUserFilters {
    private val grammar = Regex("body(?: > [a-z][a-z0-9-]{0,31}:nth-of-type\\([1-9][0-9]{0,3}\\)){1,12}")
    private data class Rule(val origin:String,val path:String,val selector:String)
    @Volatile private var rules = emptyList<Rule>()
    private var prefs: android.content.SharedPreferences? = null
    private fun allowed() = !AppContext.kidsProfile && !AppContext.provideConfig().incognitoMode
    private fun scope(url:String):Pair<String,String>? = runCatching {
        val origin=BridgeVault.pageOrigin(url)
        val path=Uri.parse(url).encodedPath.orEmpty().ifEmpty{"/"}
        require(path.length<=1024)
        origin to path
    }.getOrNull()
    @Synchronized fun initialize(context:Context){
        if(prefs!=null)return
        val storage=context.applicationContext.getSharedPreferences("tvbridge_user_filters_v1",Context.MODE_PRIVATE)
        prefs=storage
        val rows=runCatching{JSONArray(storage.getString("rules","[]") ?: "[]")}.getOrDefault(JSONArray())
        rules=(0 until minOf(rows.length(),128)).mapNotNull { i ->
            val row=rows.optJSONObject(i) ?: return@mapNotNull null
            val origin=row.optString("origin");val path=row.optString("path");val selector=row.optString("selector")
            if(runCatching{BridgeVault.origin(origin)==origin}.getOrDefault(false) && path.startsWith("/") &&
                path.length<=1024 && selector.length<=512 && grammar.matches(selector)) Rule(origin,path,selector) else null
        }.distinct()
    }
    private fun save(next:List<Rule>):Boolean{
        val rows=JSONArray()
        next.forEach{rows.put(JSONObject().put("origin",it.origin).put("path",it.path).put("selector",it.selector))}
        if(prefs?.edit()?.putString("rules",rows.toString())?.commit()!=true)return false
        rules=next
        return true
    }
    @Synchronized fun add(url:String,selector:String):Boolean{
        val key=scope(url) ?: return false
        if(!allowed()||selector.length>512||!grammar.matches(selector))return false
        val r=Rule(key.first,key.second,selector)
        if(r in rules)return true
        if(rules.size>=128||rules.count{it.origin==key.first&&it.path==key.second}>=32)return false
        return save(rules+r)
    }
    fun selectors(url:String):List<String>{
        if(!allowed())return emptyList()
        val key=scope(url) ?: return emptyList()
        return rules.filter{it.origin==key.first&&it.path==key.second}.map{it.selector}
    }
    @Synchronized fun remove(url:String,selector:String?):Boolean{
        val key=scope(url) ?: return false
        if(!allowed())return false
        return save(rules.filterNot{it.origin==key.first&&it.path==key.second&&(selector==null||it.selector==selector)})
    }
    fun css(url:String):String=selectors(url).joinToString(""){"$it { display: none !important; }\n"}
}
