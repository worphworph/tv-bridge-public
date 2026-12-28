package com.phlox.tvwebbrowser.webengine.webview
import org.junit.Assert.*
import org.junit.Test

class BridgeThirdPartyCookiesTest {
    private val c = BridgeThirdPartyCookies
    @Test fun defaultBlockedAndOverridesIndependentOfGlobal() {
        assertFalse(c.effective(false,BridgeThirdPartyCookies.Choice.INHERIT,false,true))
        assertTrue(c.effective(true,BridgeThirdPartyCookies.Choice.INHERIT,false,true))
        assertTrue(c.effective(false,BridgeThirdPartyCookies.Choice.ALLOW,false,true))
        assertFalse(c.effective(true,BridgeThirdPartyCookies.Choice.BLOCK,false,true))
    }
    @Test fun navigationResolvesExactHostAndNeverCarriesPreviousAllowance() {
        val choices = mapOf("first.example" to BridgeThirdPartyCookies.Choice.ALLOW,"second.example" to BridgeThirdPartyCookies.Choice.BLOCK)
        fun allowed(url:String) = c.urlHost(url).let { c.effective(false,choices[it] ?: BridgeThirdPartyCookies.Choice.INHERIT,false,it!=null) }
        assertTrue(allowed("https://FIRST.example/a"))
        assertFalse(allowed("https://second.example/redirect"))
        assertFalse(allowed("https://sub.first.example/"))
        assertFalse(allowed("about:blank"))
        assertTrue(allowed("https://first.example/back"))
    }
    @Test fun isolatedOrUnknownOriginsAlwaysBlock() {
        for(choice in BridgeThirdPartyCookies.Choice.entries) {
            assertFalse(c.effective(true,choice,true,true))
            assertFalse(c.effective(true,choice,false,false))
        }
        assertNull(c.urlHost("file:///sdcard/example.html"))
    }
}

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], application = android.app.Application::class)
class BridgeThirdPartyCookiePersistenceTest {
    private val c = BridgeThirdPartyCookies
    private val prefs = org.robolectric.RuntimeEnvironment.getApplication()
        .getSharedPreferences("cookie-choice-test", android.content.Context.MODE_PRIVATE)

    @Test fun allTransitionsStoreSelectedChoiceAndInheritRemovesOnlyOverride() {
        val all = BridgeThirdPartyCookies.Choice.entries
        val host = "example.test"
        for (global in listOf(false,true)) {
            prefs.edit().clear().putBoolean("global",global).apply()
            for (from in all) for (to in all) {
                assertTrue(c.writeChoice(prefs,host,from))
                assertTrue(c.writeChoice(prefs,host,to))
                assertEquals(to,c.readChoice(prefs,host))
                assertEquals(global,prefs.getBoolean("global",!global))
                assertEquals(to != BridgeThirdPartyCookies.Choice.INHERIT,prefs.contains("site:"+host))
                val expected = when(to) {
                    BridgeThirdPartyCookies.Choice.INHERIT -> global
                    BridgeThirdPartyCookies.Choice.ALLOW -> true
                    BridgeThirdPartyCookies.Choice.BLOCK -> false
                }
                assertEquals(expected,c.effective(global,c.readChoice(prefs,host),false,true))
            }
        }
    }
    @Test fun inheritOnOneHostDoesNotAffectAnother() {
        assertTrue(c.writeChoice(prefs,"one.example",BridgeThirdPartyCookies.Choice.ALLOW))
        assertTrue(c.writeChoice(prefs,"two.example",BridgeThirdPartyCookies.Choice.BLOCK))
        assertTrue(c.writeChoice(prefs,"ONE.example",BridgeThirdPartyCookies.Choice.INHERIT))
        assertEquals(BridgeThirdPartyCookies.Choice.INHERIT,c.readChoice(prefs,"one.example"))
        assertEquals(BridgeThirdPartyCookies.Choice.BLOCK,c.readChoice(prefs,"two.example"))
    }
}
