package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.view.ContextThemeWrapper
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.utils.themeColor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class BridgeNativeColorsTest {
    private val app = RuntimeEnvironment.getApplication()
    private val prefs = app.getSharedPreferences("bridge-native-color-test", Context.MODE_PRIVATE).also { it.edit().clear().commit() }

    @Test fun arbitraryArgbAndProfilesRoundTripWithoutChangingOtherRoles() {
        val store = BridgeColorProfiles(prefs)
        assertTrue(store.state().working.isEmpty())
        assertEquals(0x00123456, BridgeColorProfiles.parse("#00123456"))
        assertEquals(0xFF123456.toInt(), BridgeColorProfiles.parse("123456"))
        assertEquals("#00000000", BridgeColorProfiles.hex(0))
        assertNull(BridgeColorProfiles.parse("#12GG5678"))
        assertNull(BridgeColorProfiles.parse("12345"))
        val arbitrary = 0x0173B69C
        store.set(BridgeColorRole.ACCENT, arbitrary)
        store.set(BridgeColorRole.FOCUS_BORDER, 0xFF89ABCD.toInt())
        assertTrue(store.save("Mój motyw"))
        assertFalse(store.save("Mój motyw"))
        store.set(BridgeColorRole.ACCENT, 0)
        assertEquals(0, store.state().working[BridgeColorRole.ACCENT])
        assertEquals(arbitrary, store.state().profiles["Mój motyw"]!![BridgeColorRole.ACCENT])
        assertTrue(store.load("Mój motyw"))
        assertEquals(arbitrary, BridgeColorProfiles(prefs).state().working[BridgeColorRole.ACCENT])
        store.set(BridgeColorRole.FOCUS_BORDER, null)
        assertNull(store.state().working[BridgeColorRole.FOCUS_BORDER])
        assertTrue(store.delete("Mój motyw"))
        assertEquals(arbitrary, store.state().working[BridgeColorRole.ACCENT])
        assertNull(store.state().name)
        store.reset()
        assertTrue(store.state().working.isEmpty())
    }

    @Test fun profileSnapshotIsReusedAndRefreshesAfterAnExternalEdit() {
        val store = BridgeColorProfiles(prefs)
        val initial = store.state()
        repeat(100) { assertSame(initial, store.state()) }
        BridgeColorProfiles(prefs).set(BridgeColorRole.ACCENT, 0x12345678)
        val edited = store.state()
        assertNotSame(initial, edited)
        assertEquals(0x12345678, edited.working[BridgeColorRole.ACCENT])
        assertSame(edited, store.state())
        prefs.edit().putString("unrelated", "change").commit()
        assertSame(edited, store.state())
    }

    @Test fun invalidPreferencesAndNamesFallBackSafely() {
        prefs.edit().putString(BridgeColorProfiles.KEY, "{invalid").commit()
        assertTrue(BridgeColorProfiles(prefs).state().working.isEmpty())
        val store = BridgeColorProfiles(prefs)
        assertFalse(store.save(""))
        assertFalse(store.save("bad\nname"))
        prefs.edit().putString(BridgeColorProfiles.KEY, """{"version":1,"working":{"ACCENT":"#808899AA","FOCUS_FILL":"broken","UNKNOWN":"#FF000000"}}""").commit()
        assertEquals(mapOf(BridgeColorRole.ACCENT to 0x808899AA.toInt()), store.state().working)
    }

    @Test fun mappingHasUniqueNativeResourcesAndPreservesUnchangedRoleValues() {
        val context = ContextThemeWrapper(app, R.style.Theme_TVBro)
        val arbitrary = 0x01456789
        val map = BridgeNativeColors.mapping(context, mapOf(BridgeColorRole.ACCENT to arbitrary))
        val tokens = BridgeColorRole.entries.flatMap { it.tokens }
        assertEquals(tokens.size, tokens.map { it.color }.distinct().size)
        assertEquals(tokens.size, tokens.map { it.attr }.distinct().size)
        for (role in BridgeColorRole.entries) for (token in role.tokens) {
            assertEquals(if (role == BridgeColorRole.ACCENT) arbitrary else context.themeColor(token.attr), map[token.color])
        }
        assertTrue(map.size > tokens.size) // distinct dark-player defaults
        assertFalse(map.containsKey(R.color.ds_danger))
    }

    @Test fun addressFillRolesAndDimmedIconAreIndependent() {
        val context = ContextThemeWrapper(app, R.style.Theme_TVBro)
        val normal = 0xFFAABBCC.toInt()
        val focused = 0x12345678
        val map = BridgeNativeColors.mapping(context, mapOf(
            BridgeColorRole.ADDRESS_FIELD to normal, BridgeColorRole.ADDRESS_FOCUSED to focused))
        assertEquals(normal, map[R.color.bridge_address_field])
        assertEquals(focused, map[R.color.bridge_address_focused])
        assertEquals(context.themeColor(R.attr.tbColorDsControlFocused), map[R.color.bridgetb_color_ds_control_focused])
        assertEquals(0x66AABBCC, BridgeNativeColors.defaultDimmedIcon(normal))
        assertEquals(0x33AABBCC, BridgeNativeColors.defaultDimmedIcon(0x80AABBCC.toInt()))
        val store = BridgeColorProfiles(prefs)
        store.set(BridgeColorRole.DIMMED_ICON, 0x00112233)
        assertEquals(0x00112233, store.state().working[BridgeColorRole.DIMMED_ICON])
        assertNull(BridgeNativeColors.customDimmedIcon(context))
    }

    @Test fun tabStatesHaveIndependentDefaultsAndOverrides() {
        val context = ContextThemeWrapper(app, R.style.Theme_TVBro)
        val normal = 0xFFAA7722.toInt()
        val current = 0x22446688
        val focused = 0x55113366
        val defaults = BridgeNativeColors.mapping(context, emptyMap())
        assertEquals(context.themeColor(R.attr.tbColorDsSurface), defaults[R.color.bridge_tab_current])
        assertEquals(context.themeColor(R.attr.tbColorDsSurfaceFocused), defaults[R.color.bridge_tab_focused])
        val override = BridgeNativeColors.mapping(context, mapOf(
            BridgeColorRole.TAB to normal, BridgeColorRole.TAB_CURRENT to current, BridgeColorRole.TAB_FOCUSED to focused))
        assertEquals(normal, override[R.color.bridgetb_color_ds_tab])
        assertEquals(current, override[R.color.bridge_tab_current])
        assertEquals(focused, override[R.color.bridge_tab_focused])
        assertEquals(defaults[R.color.bridge_address_field], override[R.color.bridge_address_field])
        assertEquals(defaults[R.color.bridge_address_focused], override[R.color.bridge_address_focused])
        assertEquals(defaults[R.color.bridgetb_color_ds_surface], override[R.color.bridgetb_color_ds_surface])
        assertEquals(defaults[R.color.bridgetb_color_ds_control_focused], override[R.color.bridgetb_color_ds_control_focused])
    }

    @Test fun resourceTablePreservesFullArgbBitsIncludingAlpha() {
        val context = ContextThemeWrapper(app, R.style.Theme_TVBro)
        val argb = 0x12345678
        val data = com.phlox.tvwebbrowser.activity.main.colors.ColorResourcesTableCreator.create(
            context, mapOf(R.color.bridgetb_color_ds_accent to argb))
        val bytes = byteArrayOf(0x78, 0x56, 0x34, 0x12)
        assertTrue(data.asList().windowed(4).any { it == bytes.asList() })
    }

    @Test @Config(sdk = [29]) fun olderAndroidRetainsDefaultsWithoutInvokingLoader() {
        val context = ContextThemeWrapper(app, R.style.Theme_TVBro)
        val before = context.themeColor(R.attr.tbColorDsAccent)
        assertFalse(BridgeNativeColors.available())
        assertFalse(BridgeNativeColors.apply(context, mapOf(BridgeColorRole.ACCENT to 0x11345678)))
        assertEquals(before, context.themeColor(R.attr.tbColorDsAccent))
    }
    @Test fun guardedWorkingPatchKeepsNamedProfileAndAdaptivePreferenceUntouched() {
        val store = BridgeColorProfiles(prefs)
        store.set(BridgeColorRole.ACCENT, 0xFF123456.toInt())
        assertTrue(store.save("Original"))
        val original = store.state().profiles["Original"]
        val revision = store.revision(false)
        assertFalse(store.patchWorking(revision, mapOf(BridgeColorRole.FOCUS_FILL to 0xAA112233.toInt()), true))
        assertTrue(store.patchWorking(revision, mapOf(BridgeColorRole.FOCUS_FILL to 0xAA112233.toInt()), false))
        assertEquals(original, store.state().profiles["Original"])
        assertEquals("Original", store.state().name)
        assertEquals(0xAA112233.toInt(), store.state().working[BridgeColorRole.FOCUS_FILL])
        assertEquals(0xFF123456.toInt(), store.state().working[BridgeColorRole.ACCENT])
        assertFalse(store.patchWorking(revision, mapOf(BridgeColorRole.ICON to 0), false))
    }

}
