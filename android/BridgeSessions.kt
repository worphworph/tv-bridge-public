package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Named, local tab groups. Never store engine state, cookies, or incognito tabs here. */
internal class BridgeSessions(context: Context) {
    private val prefs = context.getSharedPreferences("tv_bridge_sessions_v1", Context.MODE_PRIVATE)
    private fun read() = JSONObject(prefs.getString("groups", "{}") ?: "{}")
    private fun write(groups: JSONObject) {
        check(prefs.edit().putString("groups", groups.toString()).commit()) { "session_write_failed" }
    }
    private fun checkName(name: String) {
        require(name.isNotBlank() && name == name.trim() && name.length <= 80 &&
            name.none { it.code < 32 || it.code == 127 }) { "invalid_name" }
    }
    suspend fun save(name: String, tabs: JSONArray): JSONObject = withContext(Dispatchers.IO) {
        checkName(name)
        require(tabs.length() in 1..30) { "session_tab_limit" }
        val groups=read()
        require(!groups.has(name) && groups.length()<10) { "session_exists_or_limit" }
        val item=JSONObject().put("created",System.currentTimeMillis()).put("tabs",tabs)
        groups.put(name,item);write(groups)
        JSONObject().put("name",name).put("count",tabs.length()).put("created",item.getLong("created"))
    }
    suspend fun list(): JSONArray = withContext(Dispatchers.IO) {
        val groups=read()
        val result=JSONArray()
        for(name in groups.keys()) {
            val item=groups.getJSONObject(name)
            result.put(JSONObject().put("name",name).put("created",item.getLong("created"))
                .put("count",item.getJSONArray("tabs").length()))
        }
        result
    }
    suspend fun get(name: String): JSONArray = withContext(Dispatchers.IO) {
        checkName(name);read().optJSONObject(name)?.getJSONArray("tabs") ?: error("session_not_found")
    }
    suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        checkName(name);val groups=read()
        require(groups.has(name)) { "session_not_found" }
        groups.remove(name);write(groups)
    }
}
