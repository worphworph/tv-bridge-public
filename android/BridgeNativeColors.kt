package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.utils.themeColor
import com.phlox.tvwebbrowser.activity.main.colors.ColorResourcesLoaderCreator
import org.json.JSONObject

/** Stable role IDs and the native theme attributes they control (not web or status colors). */
internal enum class BridgeColorRole(val label: Int, val group: Group, val tokens: List<Token>) {
    ACCENT(R.string.bridge_role_accent, Group.CONTROLS, listOf(Token(R.attr.tbColorDsAccent, R.color.bridgetb_color_ds_accent), Token(R.attr.tbColorAccent, R.color.bridgetb_color_accent))),
    FOCUS_FILL(R.string.bridge_role_focus_fill, Group.CONTROLS, listOf(Token(R.attr.tbColorDsControlFocused, R.color.bridgetb_color_ds_control_focused), Token(R.attr.tbColorDsSurfaceFocused, R.color.bridgetb_color_ds_surface_focused), Token(R.attr.tbColorSurfaceFocused, R.color.bridgetb_color_surface_focused), Token(R.attr.tbColorButtonFocused, R.color.bridgetb_color_button_focused))),
    FOCUS_BORDER(R.string.bridge_role_focus_border, Group.CONTROLS, listOf(Token(R.attr.tbColorDsFocus, R.color.bridgetb_color_ds_focus), Token(R.attr.tbColorButtonStrokeFocused, R.color.bridgetb_color_button_stroke_focused))),
    BUTTON(R.string.bridge_role_button, Group.CONTROLS, listOf(Token(R.attr.tbColorDsControl, R.color.bridgetb_color_ds_control), Token(R.attr.tbColorButton, R.color.bridgetb_color_button))),
    SELECTED(R.string.bridge_role_selected, Group.CONTROLS, listOf(Token(R.attr.tbColorDsControlSelected, R.color.bridgetb_color_ds_control_selected))),
    PRESSED(R.string.bridge_role_pressed, Group.CONTROLS, listOf(Token(R.attr.tbColorButtonPressed, R.color.bridgetb_color_button_pressed))),
    SELECTION_MARK(R.string.bridge_role_selection_mark, Group.CONTROLS, listOf(Token(R.attr.tbColorDsSelected, R.color.bridgetb_color_ds_selected))),
    MENU(R.string.bridge_role_menu, Group.SURFACES, listOf(Token(R.attr.tbColorDsMenu, R.color.bridgetb_color_ds_menu))),
    PANEL(R.string.bridge_role_panel, Group.SURFACES, listOf(Token(R.attr.tbColorDsSurface, R.color.bridgetb_color_ds_surface), Token(R.attr.tbColorSurface, R.color.bridgetb_color_surface))),
    ADDRESS_FIELD(R.string.bridge_role_address_field, Group.SURFACES, listOf(Token(R.attr.bridgeAddressField, R.color.bridge_address_field))),
    ADDRESS_FOCUSED(R.string.bridge_role_address_focused, Group.SURFACES, listOf(Token(R.attr.bridgeAddressFocused, R.color.bridge_address_focused))),
    TOOLBAR(R.string.bridge_role_toolbar, Group.SURFACES, listOf(Token(R.attr.tbColorDsBgChrome, R.color.bridgetb_color_ds_bg_chrome), Token(R.attr.tbColorSurfaceBar, R.color.bridgetb_color_surface_bar))),
    TAB(R.string.bridge_role_tab, Group.SURFACES, listOf(Token(R.attr.tbColorDsTab, R.color.bridgetb_color_ds_tab), Token(R.attr.tbColorSurfaceTab, R.color.bridgetb_color_surface_tab))),
    TAB_CURRENT(R.string.bridge_role_tab_current, Group.SURFACES, listOf(Token(R.attr.bridgeTabCurrent, R.color.bridge_tab_current))),
    TAB_FOCUSED(R.string.bridge_role_tab_focused, Group.SURFACES, listOf(Token(R.attr.bridgeTabFocused, R.color.bridge_tab_focused))),
    PAGE(R.string.bridge_role_page, Group.SURFACES, listOf(Token(R.attr.tbColorDsBgPage, R.color.bridgetb_color_ds_bg_page))),
    HEADER(R.string.bridge_role_header, Group.SURFACES, listOf(Token(R.attr.tbColorSurfaceHeader, R.color.bridgetb_color_surface_header))),
    TEXT(R.string.bridge_role_text, Group.TEXT_ICONS, listOf(Token(R.attr.tbColorDsInk, R.color.bridgetb_color_ds_ink), Token(R.attr.tbColorOnSurface, R.color.bridgetb_color_on_surface))),
    SECONDARY_TEXT(R.string.bridge_role_secondary_text, Group.TEXT_ICONS, listOf(Token(R.attr.tbColorDsInkFaint, R.color.bridgetb_color_ds_ink_faint), Token(R.attr.tbColorOnSurfaceVariant, R.color.bridgetb_color_on_surface_variant))),
    ICON(R.string.bridge_role_icon, Group.TEXT_ICONS, listOf(Token(R.attr.tbColorDsIcon, R.color.bridgetb_color_ds_icon), Token(R.attr.tbColorIcon, R.color.bridgetb_color_icon))),
    DIMMED_ICON(R.string.bridge_role_dimmed_icon, Group.TEXT_ICONS, emptyList()),
    DISABLED_ICON(R.string.bridge_role_disabled_icon, Group.TEXT_ICONS, listOf(Token(R.attr.tbColorIconDisabled, R.color.bridgetb_color_icon_disabled), Token(R.attr.tbColorIconSubtle, R.color.bridgetb_color_icon_subtle), Token(R.attr.tbColorIconPlaceholder, R.color.bridgetb_color_icon_placeholder))),
    LINES(R.string.bridge_role_lines, Group.TEXT_ICONS, listOf(Token(R.attr.tbColorDsLine, R.color.bridgetb_color_ds_line), Token(R.attr.tbColorDsLineStrong, R.color.bridgetb_color_ds_line_strong), Token(R.attr.tbColorDsDivider, R.color.bridgetb_color_ds_divider), Token(R.attr.tbColorDivider, R.color.bridgetb_color_divider), Token(R.attr.tbColorDividerStrong, R.color.bridgetb_color_divider_strong), Token(R.attr.tbColorButtonStroke, R.color.bridgetb_color_button_stroke)));
    enum class Group(val label: Int) {
        CONTROLS(R.string.bridge_colors_controls), SURFACES(R.string.bridge_colors_surfaces), TEXT_ICONS(R.string.bridge_colors_text_icons)
    }
    data class Token(val attr: Int, val color: Int)
}

/** A bounded, versioned local store. Missing roles always inherit the base theme. */
internal class BridgeColorProfiles(private val prefs: SharedPreferences) {
    data class State(val working: Map<BridgeColorRole, Int>, val name: String?, val profiles: Map<String, Map<BridgeColorRole, Int>>) {
        val fingerprint: String by lazy(LazyThreadSafetyMode.PUBLICATION) { working.entries.sortedBy { it.key.name }.joinToString("|") { "${it.key.name}:${BridgeColorProfiles.hex(it.value)}" } }
    }
    // One immutable decoded state, reused while the underlying preference is unchanged.
    private val snapshot = BridgeSettingsMemo(::decodeState)
    fun state(): State = snapshot.get(prefs.getString(KEY, "{}") ?: "{}")

    private fun decodeState(raw: String): State = runCatching {
        val root = JSONObject(raw)
        if (root.optInt("version", 0) != 1) return@runCatching State(emptyMap(), null, emptyMap())
        val profiles = linkedMapOf<String, Map<BridgeColorRole, Int>>()
        val saved = root.optJSONObject("profiles") ?: JSONObject()
        for (name in saved.keys().asSequence().take(MAX_PROFILES)) {
            if (validName(name)) profiles[name] = decode(saved.optJSONObject(name))
        }
        val name = root.optString("name", "").takeIf { it in profiles }
        State(decode(root.optJSONObject("working")), name, java.util.Collections.unmodifiableMap(profiles))
    }.getOrElse { State(emptyMap(), null, emptyMap()) }

    private fun decode(json: JSONObject?): Map<BridgeColorRole, Int> = java.util.Collections.unmodifiableMap(
        BridgeColorRole.entries.mapNotNull { role ->
            parse(json?.optString(role.name, "") ?: "")?.let { role to it }
        }.toMap()
    )
    private fun encode(map: Map<BridgeColorRole, Int>) = JSONObject().apply {
        map.entries.forEach { (role, value) -> put(role.name, hex(value)) }
    }
    private fun write(state: State): Boolean {
        val saved = JSONObject()
        state.profiles.forEach { (name, values) -> saved.put(name, encode(values)) }
        val root = JSONObject().put("version", 1).put("working", encode(state.working))
            .put("name", state.name ?: "").put("profiles", saved)
        return prefs.edit().putString(KEY, root.toString()).commit()
    }

    /** Remote-color proposals use the same working store, never a saved profile or the adaptive engine. */
    fun revision(adaptiveEnabled: Boolean): String {
        val old = state()
        val value = JSONObject().put("working", old.fingerprint).put("name", old.name ?: "")
            .put("adaptive", adaptiveEnabled).toString()
        return java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    fun patchWorking(expectedRevision: String, changes: Map<BridgeColorRole, Int>,
                     adaptiveEnabled: Boolean): Boolean {
        if (!expectedRevision.matches(Regex("[a-f0-9]{64}")) || changes.isEmpty() ||
            changes.size > BridgeColorRole.entries.size || revision(adaptiveEnabled) != expectedRevision) return false
        val old = state()
        val next = old.working + changes
        return next == old.working || write(old.copy(working = next))
    }
    fun set(role: BridgeColorRole, value: Int?) {
        val old = state()
        val map = old.working.toMutableMap()
        if (value == null) map.remove(role) else map[role] = value
        write(old.copy(working = map))
    }
    fun reset() { val old = state(); write(old.copy(working = emptyMap(), name = null)) }
    fun save(name: String, overwrite: Boolean = false): Boolean {
        val old = state()
        if (!validName(name) || (!overwrite && name in old.profiles) ||
            (name !in old.profiles && old.profiles.size >= MAX_PROFILES)) return false
        write(old.copy(name = name, profiles = old.profiles + (name to old.working.toMap())))
        return true
    }
    fun load(name: String): Boolean {
        val old = state()
        val selected = old.profiles[name] ?: return false
        write(old.copy(working = selected.toMap(), name = name))
        return true
    }
    fun delete(name: String): Boolean {
        val old = state()
        if (name !in old.profiles) return false
        write(old.copy(name = old.name.takeUnless { it == name }, profiles = old.profiles - name))
        return true
    }
    companion object {
        internal const val KEY = "bridge_native_color_profiles_v1"
        private const val MAX_PROFILES = 24
        fun validName(name: String) = name.isNotBlank() && name == name.trim() && name.length <= 48 && name.none { it.isISOControl() }
        fun hex(value: Int): String = String.format(java.util.Locale.ROOT, "#%08X", value)
        fun parse(text: String): Int? {
            val clean = text.trim().removePrefix("#")
            if (clean.length !in listOf(6, 8) || clean.any { it !in "0123456789abcdefABCDEF" }) return null
            return runCatching { (if (clean.length == 6) "FF$clean" else clean).toLong(16).toInt() }.getOrNull()
        }
    }
}

/** One ARGB overlay table adapted from the Apache-licensed Material color loader.
 * API 30+ only, applied once per activity before native views inflate.
 */
internal object BridgeNativeColors {
    fun available(sdk: Int = Build.VERSION.SDK_INT) = sdk >= 30
    fun apply(context: Context, colors: Map<BridgeColorRole, Int>): Boolean =
        if (!available()) false else Api30.apply(context, colors)

    private val baseValues = java.util.WeakHashMap<android.content.res.Resources, Map<Int, Int>>()
    private val appliedDimmedIcons = java.util.WeakHashMap<android.content.res.Resources, Int>()
    fun customDimmedIcon(context: Context): Int? = appliedDimmedIcons[context.resources]
    fun defaultDimmedIcon(normal: Int): Int = (normal and 0x00FFFFFF) or (((normal ushr 24) * 102 / 255) shl 24)
    fun defaultColor(context: Context, role: BridgeColorRole): Int {
        if (role == BridgeColorRole.DIMMED_ICON) return defaultDimmedIcon(context.themeColor(R.attr.tbColorIcon))
        return baseValues[context.resources]?.get(role.tokens.first().attr) ?: context.themeColor(role.tokens.first().attr)
    }

    private data class VideoToken(val attr: Int, val bridgeAttr: Int, val placeholder: Int, val defaultColor: Int)
    private val videoTokens = listOf(
        VideoToken(R.attr.tbColorDsBgPage, R.attr.bridgeVideoColorDsBgPage, R.color.bridge_videotb_color_ds_bg_page, R.color.ds_dark_bg_page),
        VideoToken(R.attr.tbColorDsBgChrome, R.attr.bridgeVideoColorDsBgChrome, R.color.bridge_videotb_color_ds_bg_chrome, R.color.ds_dark_bg_chrome),
        VideoToken(R.attr.tbColorDsSurface, R.attr.bridgeVideoColorDsSurface, R.color.bridge_videotb_color_ds_surface, R.color.ds_dark_surface),
        VideoToken(R.attr.tbColorDsSurfaceFocused, R.attr.bridgeVideoColorDsSurfaceFocused, R.color.bridge_videotb_color_ds_surface_focused, R.color.ds_dark_surface_focused),
        VideoToken(R.attr.tbColorDsTab, R.attr.bridgeVideoColorDsTab, R.color.bridge_videotb_color_ds_tab, R.color.ds_dark_tab),
        VideoToken(R.attr.tbColorDsMenu, R.attr.bridgeVideoColorDsMenu, R.color.bridge_videotb_color_ds_menu, R.color.ds_dark_menu),
        VideoToken(R.attr.tbColorDsControl, R.attr.bridgeVideoColorDsControl, R.color.bridge_videotb_color_ds_control, R.color.ds_dark_control),
        VideoToken(R.attr.tbColorDsControlFocused, R.attr.bridgeVideoColorDsControlFocused, R.color.bridge_videotb_color_ds_control_focused, R.color.ds_dark_control_focused),
        VideoToken(R.attr.tbColorDsControlSelected, R.attr.bridgeVideoColorDsControlSelected, R.color.bridge_videotb_color_ds_control_selected, R.color.ds_dark_control_selected),
        VideoToken(R.attr.tbColorDsLine, R.attr.bridgeVideoColorDsLine, R.color.bridge_videotb_color_ds_line, R.color.ds_dark_line),
        VideoToken(R.attr.tbColorDsLineStrong, R.attr.bridgeVideoColorDsLineStrong, R.color.bridge_videotb_color_ds_line_strong, R.color.ds_dark_line_strong),
        VideoToken(R.attr.tbColorDsDivider, R.attr.bridgeVideoColorDsDivider, R.color.bridge_videotb_color_ds_divider, R.color.ds_dark_divider),
        VideoToken(R.attr.tbColorDsInk, R.attr.bridgeVideoColorDsInk, R.color.bridge_videotb_color_ds_ink, R.color.ds_dark_ink),
        VideoToken(R.attr.tbColorDsInkFaint, R.attr.bridgeVideoColorDsInkFaint, R.color.bridge_videotb_color_ds_ink_faint, R.color.ds_dark_ink_faint),
        VideoToken(R.attr.tbColorDsIcon, R.attr.bridgeVideoColorDsIcon, R.color.bridge_videotb_color_ds_icon, R.color.ds_dark_icon)
    )
    fun mapping(context: Context, colors: Map<BridgeColorRole, Int>): Map<Int, Int> = linkedMapOf<Int, Int>().apply {
        BridgeColorRole.entries.forEach { role ->
            role.tokens.forEach { token ->
                put(token.color, colors[role] ?: context.themeColor(token.attr))
            }
        }
        videoTokens.forEach { token ->
            val role = BridgeColorRole.entries.first { role -> role.tokens.any { it.attr == token.attr } }
            put(token.placeholder, colors[role] ?: ContextCompat.getColor(context, token.defaultColor))
        }
    }

    @RequiresApi(30)
    private object Api30 {
        private val loaders = java.util.WeakHashMap<android.content.res.Resources, android.content.res.loader.ResourcesLoader>()
        fun apply(context: Context, colors: Map<BridgeColorRole, Int>): Boolean {
            val resources = context.resources
            appliedDimmedIcons.remove(resources)
            loaders.remove(resources)?.let { runCatching { resources.removeLoaders(it) } }
            if (colors.isEmpty()) {
                baseValues.remove(resources)
                return true
            }
            var added: android.content.res.loader.ResourcesLoader? = null
            return try {
                baseValues[resources] = BridgeColorRole.entries.flatMap { it.tokens }.associate { token -> token.attr to context.themeColor(token.attr) }
                val map = mapping(context, colors)
                val loader = ColorResourcesLoaderCreator.create(context, map) ?: return false
                resources.addLoaders(loader)
                added = loader
                // Verify actual values before changing any theme attributes.
                if (map.any { (id, color) -> ContextCompat.getColor(context, id) != color }) {
                    resources.removeLoaders(loader)
                    return false
                }
                context.theme.applyStyle(R.style.BridgeNativeColorTheme, true)
                loaders[resources] = loader
                colors[BridgeColorRole.DIMMED_ICON]?.let { appliedDimmedIcons[resources] = it }
                true
            } catch (_: Exception) {
                added?.let { runCatching { resources.removeLoaders(it) } }
                false
            }
        }
    }
}
