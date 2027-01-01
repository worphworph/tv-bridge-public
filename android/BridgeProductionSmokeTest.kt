package com.phlox.tvwebbrowser.releasecheck

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class BridgeProductionSmokeTest {
    @Test fun inPlaceUpgradeRetainsV85DataAndStartsBrowser() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        assertEquals("org.tvbridge.browser.gecko.dev", ctx.packageName)
        assertEquals(0, ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE)
        assertEquals(162L, ctx.packageManager.getPackageInfo(ctx.packageName,0).longVersionCode)
        assertEquals("3.2.0-tvbridge.65", ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName)
        assertEquals("preserved_v85", ctx.getSharedPreferences("tvbridge_release_smoke",0).getString("marker",null))
        assertTrue(ctx.getSharedPreferences("tv_bridge_audio_v1",0).getBoolean("muted",false))
        assertEquals( "v85-user-data", File(ctx.filesDir, "release_smoke_marker").readText())
        val prefs = ctx.getSharedPreferences("tv_bridge_engine_v1",0)
        val expected = InstrumentationRegistry.getArguments().getString("expectedEngine","gecko")
        assertEquals(expected, prefs.getString("engine", "gecko"))
        // Both classes must survive optimized shrinking under their original literal names.
        assertNotNull(Class.forName("com.phlox.tvwebbrowser.webengine.gecko.GeckoWebEngine"))
        assertNotNull(Class.forName("com.phlox.tvwebbrowser.webengine.webview.WebViewWebEngine"))
        assertNotNull(Class.forName("com.phlox.tvwebbrowser.browser.adblock.BridgeRustNative"))
        val launch=ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        assertNotNull(launch)
        val activity = inst.startActivitySync(launch!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val deadline=SystemClock.elapsedRealtime()+15000
        while(SystemClock.elapsedRealtime()<deadline && !activity.hasWindowFocus()) Thread.sleep(100)
        assertFalse(activity.isFinishing)
        assertNotNull(activity.window.decorView)
        assertTrue("activity startup window not visible",activity.window.decorView.isShown)
        inst.runOnMainSync { activity.finish() }
        inst.waitForIdleSync()
        // Set the other engine for a second independent application process startup.
        val next = if(expected=="gecko") "chromium" else "gecko"
        assertTrue(prefs.edit().putString("engine",next).commit())
    }
}
