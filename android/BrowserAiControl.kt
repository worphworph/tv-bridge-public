package com.phlox.tvwebbrowser.activity.main

import org.json.JSONArray
import org.json.JSONObject

/** Optional semantic interface over the real SettingsNavigator; no key injection or UI scraping. */
internal object BrowserAiControl {
    private val categories = setOf("SEARCH","SITES","APPEARANCE","COLORS","REMOTE","ADVANCED","ABOUT")
    private val choiceKeys = setOf("BRIDGE_NAVIGATION_TARGET","SEARCH_ENGINE","HOME_PAGE_LINKS",
        "VIDEO_PLAYER","SITE_VIEW","INTERFACE","THEME","CURSOR_POINTER","BAR_FOCUS",
        "BRIDGE_THUMB_RESOLUTION","BRIDGE_THUMB_DEPTH","BRIDGE_LOADED_TAB_LIMIT","REGIONAL_LIST")
    private val toggleKeys = setOf("SEARCH_SUGGESTIONS","AUTOPLAY","VIDEO_HINT","DARKENING","BRIDGE_ADAPTIVE_THEME",
        "BRIDGE_THUMB_LOSSLESS","KEEP_SCREEN_ON","MATCH_FRAME_RATE","JOYSTICK","MOUSE_RIGHT_BUTTON")
    private val sliderKeys = setOf("BRIDGE_THUMB_QUALITY","CURSOR_SPEED","CURSOR_ACCELERATION")
    val menuTargets = setOf("main","lower","site","settings","adblock","filters","bookmarks","downloads","history","site_data")
    fun category(name: String): SettingsNavigator.Category? =
        SettingsNavigator.Category.entries.firstOrNull { it.name == name && name in categories }
    fun rejection(error: String) = JSONObject().put("state","rejected").put("error",error)
    fun requested(target: String) = JSONObject().put("state","menu_requested").put("target",target)
    private fun keys(args: JSONObject) = args.keys().asSequence().toSet()
    private fun writable(row: SettingsNavigator.Row): Boolean = when(row) {
        is SettingsNavigator.Row.Choice -> row.key.name in choiceKeys
        is SettingsNavigator.Row.Toggle -> row.key.name in toggleKeys && row.item == null
        is SettingsNavigator.Row.Slider -> row.key.name in sliderKeys
        else -> false
    }
    private fun value(row: SettingsNavigator.Row): String? = when(row) {
        is SettingsNavigator.Row.Choice -> row.selected.toString()
        is SettingsNavigator.Row.Toggle -> row.checked.toString()
        is SettingsNavigator.Row.Slider -> row.value.toString()
        else -> null
    }
    private fun validValue(row: SettingsNavigator.Row, v: String) = writable(row) && when(row) {
        is SettingsNavigator.Row.Choice -> v.toIntOrNull()?.let { i ->
            i.toString() == v && i in row.options.indices &&
                !(row.key.name == "SEARCH_ENGINE" && i == SettingsNavigator.CUSTOM_SEARCH_ENGINE)
        } == true
        is SettingsNavigator.Row.Toggle -> v == "true" || v == "false"
        is SettingsNavigator.Row.Slider -> v.toIntOrNull()?.let { it.toString() == v && it in row.min..row.max } == true
        else -> false
    }
    private fun readRow(row: SettingsNavigator.Row): JSONObject {
        val out = JSONObject().put("key",row.key.name)
        // Names of fields, dialogs and sensitive actions are discoverable, never their contents.
        if (!writable(row)) return out.put("kind","local_only")
        out.put("value",value(row)).put("restart",row.restart)
        return when(row) {
            is SettingsNavigator.Row.Choice -> out.put("kind","choice")
                .put("options",JSONArray(row.options.map { it.take(120) }))
            is SettingsNavigator.Row.Toggle -> out.put("kind","toggle")
            is SettingsNavigator.Row.Slider -> out.put("kind","slider").put("min",row.min).put("max",row.max)
            else -> out.put("kind","local_only")
        }
    }
    private fun rows(navigator: SettingsNavigator, cat: SettingsNavigator.Category) =
        navigator.browserAiSections(cat).flatMap { it.rows }
    private fun find(navigator: SettingsNavigator, group: String, key: String): SettingsNavigator.Row? {
        val cat = category(group) ?: return null
        if (cat !in navigator.categories) return null
        return rows(navigator,cat).filter { it.key.name == key && writable(it) }.singleOrNull()
    }
    private data class Change(val group:String,val key:String,val expected:String,val desired:String)
    fun settings(navigator: SettingsNavigator, args: JSONObject): JSONObject {
        when(args.optString("mode")) {
            "read" -> {
                if(keys(args) != setOf("mode","group")) return rejection("invalid_args")
                val group = args.optString("group")
                if(group != "ALL" && category(group) == null) return rejection("invalid_group")
                val chosen = navigator.categories.filter { it.name in categories && (group == "ALL" || it.name == group) }
                val groups = JSONArray()
                for (cat in chosen) {
                    val serialized = JSONArray()
                    rows(navigator,cat).distinctBy { it.key }.forEach { serialized.put(readRow(it)) }
                    groups.put(JSONObject().put("group",cat.name).put("rows",serialized))
                }
                return JSONObject().put("state","completed").put("groups",groups)
            }
            "apply" -> {
                if(keys(args) != setOf("mode","changes")) return rejection("invalid_args")
                val changes = args.optJSONArray("changes") ?: return rejection("invalid_args")
                if(changes.length() !in 1..8) return rejection("invalid_args")
                val plan = ArrayList<Change>()
                val seen = HashSet<Pair<String,String>>()
                for(i in 0 until changes.length()) {
                    val c=changes.optJSONObject(i) ?: return rejection("invalid_args")
                    if(keys(c)!=setOf("group","key","expected","value") || keys(c).any { c.opt(it) !is String })
                        return rejection("invalid_args")
                    val change=Change(c.getString("group"),c.getString("key"),c.getString("expected"),c.getString("value"))
                    val row=find(navigator,change.group,change.key) ?: return rejection("setting_unavailable")
                    if(!seen.add(change.group to change.key)||!validValue(row,change.desired))return rejection("invalid_setting_value")
                    if(value(row)!=change.expected)return rejection("setting_changed")
                    plan+=change
                }
                val results=JSONArray()
                for(c in plan) {
                    val row=find(navigator,c.group,c.key)
                    if(row==null || value(row)!=c.expected || !validValue(row,c.desired))
                        return rejection("setting_changed").put("applied",results)
                    try {
                        if(c.desired!=c.expected) when(row) {
                            is SettingsNavigator.Row.Choice -> navigator.choose(row.key,c.desired.toInt())
                            is SettingsNavigator.Row.Toggle -> navigator.toggle(row)
                            is SettingsNavigator.Row.Slider -> navigator.setSlider(row.key,c.desired.toInt())
                            else -> return rejection("setting_unavailable").put("applied",results)
                        }
                    } catch (_: Exception) { return rejection("setting_write_unconfirmed").put("applied",results) }
                    val after=find(navigator,c.group,c.key)
                    if(after==null||value(after)!=c.desired)
                        return rejection("setting_write_unconfirmed").put("applied",results)
                    results.put(JSONObject().put("group",c.group).put("key",c.key)
                        .put("value",c.desired).put("restart",after.restart))
                }
                return JSONObject().put("state","completed").put("applied",results)
            }
            else -> return rejection("invalid_args")
        }
    }
}
