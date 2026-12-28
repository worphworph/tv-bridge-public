package com.phlox.tvwebbrowser.webengine.webview

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.activity.main.view.BridgeCookieChoiceDialog
import com.phlox.tvwebbrowser.activity.main.view.SiteSettingsView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class BridgeCookieChoiceUiTest {
    private val cookies=BridgeThirdPartyCookies

    @Test fun actualDialogClickPersistsModeAndChangesVisibleRowBeforeAnyReload() {
        val activity=Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setTheme(R.style.AppTheme)
        val panel=SiteSettingsView(activity)
        activity.setContentView(panel)
        val prefs=activity.getSharedPreferences("cookie-ui-fixture",Context.MODE_PRIVATE)
        val host="fixture.example"
        val value=panel.findViewById<TextView>(R.id.tvThirdPartyCookiesValue)
        val caption=panel.findViewById<TextView>(R.id.tvThirdPartyCookiesCaption)
        val row=panel.findViewById<View>(R.id.llThirdPartyCookies)
        val choices=listOf(BridgeThirdPartyCookies.Choice.INHERIT,BridgeThirdPartyCookies.Choice.ALLOW,BridgeThirdPartyCookies.Choice.BLOCK)
        val labels=listOf(R.string.bridge_cookies_global_value,R.string.bridge_cookies_allow,R.string.bridge_cookies_block)
        lateinit var dialog:AlertDialog
        var applied=0
        fun render()=panel.renderCookieMode(host,true,false,prefs.getBoolean("global",false),cookies.readChoice(prefs,host))
        panel.callback=object:SiteSettingsView.Callback{
            override fun toggleAdBlock(){}
            override fun choosePopupBlockLevel(){}
            override fun chooseSiteView(){}
            override fun clearSiteData(){}
            override fun chooseThirdPartyCookies(target: String, onSaved: (BridgeThirdPartyCookies.Choice, Boolean) -> Unit){
                assertEquals(host,target)
                dialog=BridgeCookieChoiceDialog.show(activity,cookies.readChoice(prefs,target)){selected ->
                    assertTrue(cookies.writeChoice(prefs,target,selected))
                    applied++
                    // This is the same originating-view callback as production,
                    // not an artificial call to render() on a separately held panel.
                    onSaved(cookies.readChoice(prefs,target),prefs.getBoolean("global",false))
                }
            }
        }
        for(global in listOf(false,true)){
            prefs.edit().clear().putBoolean("global",global).apply()
            render()
            // Explicit Allow -> Block -> Inherit, and repeat each option.
            for(index in listOf(1,2,0,1,0,2,2)){
                val before=applied
                assertTrue(row.performClick())
                val list=dialog.listView!!
                assertTrue(dialog.isShowing)
                assertTrue(list.performItemClick(list.getChildAt(index),index,list.adapter.getItemId(index)))
                shadowOf(Looper.getMainLooper()).idle()
                assertFalse(dialog.isShowing)
                assertEquals(before+1,applied)
                assertEquals(choices[index],cookies.readChoice(prefs,host))
                assertEquals(activity.getString(labels[index]),value.text.toString())
                assertEquals(global,prefs.getBoolean("global",!global))
                if(index==0){
                    val expected=activity.getString(if(global)R.string.bridge_cookies_allow else R.string.bridge_cookies_block)
                    assertEquals(activity.getString(R.string.bridge_cookies_inherited_effect,expected),caption.text.toString())
                    assertFalse(prefs.contains("site:"+host))
                }
            }
            val before=applied
            row.performClick();dialog.dismiss();shadowOf(Looper.getMainLooper()).idle()
            assertEquals(before,applied)
        }
    }

    @Test fun delayedSaveCannotOverwriteAViewAlreadyReboundToAnotherHost() {
        val activity=Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setTheme(R.style.AppTheme)
        val panel=SiteSettingsView(activity)
        activity.setContentView(panel)
        val row=panel.findViewById<View>(R.id.llThirdPartyCookies)
        val value=panel.findViewById<TextView>(R.id.tvThirdPartyCookiesValue)
        lateinit var saved:(BridgeThirdPartyCookies.Choice,Boolean)->Unit
        panel.callback=object:SiteSettingsView.Callback{
            override fun toggleAdBlock(){}
            override fun choosePopupBlockLevel(){}
            override fun chooseSiteView(){}
            override fun clearSiteData(){}
            override fun chooseThirdPartyCookies(host:String,onSaved:(BridgeThirdPartyCookies.Choice,Boolean)->Unit){
                assertEquals("first.example",host);saved=onSaved
            }
        }
        panel.renderCookieMode("first.example",true,false,false,BridgeThirdPartyCookies.Choice.INHERIT)
        assertTrue(row.performClick())
        panel.renderCookieMode("other.example",true,false,false,BridgeThirdPartyCookies.Choice.BLOCK)
        saved(BridgeThirdPartyCookies.Choice.ALLOW,false)
        assertEquals(activity.getString(R.string.bridge_cookies_block),value.text.toString())
    }

    @Test fun differentSitesKeepIndependentVisibleChoicesWhenGlobalChanges() {
        val activity=Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setTheme(R.style.AppTheme)
        val panel=SiteSettingsView(activity)
        activity.setContentView(panel)
        val prefs=activity.getSharedPreferences("cookie-ui-two-sites",Context.MODE_PRIVATE)
        prefs.edit().clear().putBoolean("global",false).apply()
        val row=panel.findViewById<View>(R.id.llThirdPartyCookies)
        val value=panel.findViewById<TextView>(R.id.tvThirdPartyCookiesValue)
        val caption=panel.findViewById<TextView>(R.id.tvThirdPartyCookiesCaption)
        lateinit var dialog:AlertDialog
        fun render(host:String) = panel.renderCookieMode(host,true,false,prefs.getBoolean("global",false),cookies.readChoice(prefs,host))
        panel.callback=object:SiteSettingsView.Callback{
            override fun toggleAdBlock(){}
            override fun choosePopupBlockLevel(){}
            override fun chooseSiteView(){}
            override fun clearSiteData(){}
            override fun chooseThirdPartyCookies(host:String,onSaved:(BridgeThirdPartyCookies.Choice,Boolean)->Unit) {
                dialog=BridgeCookieChoiceDialog.show(activity,cookies.readChoice(prefs,host)){selected ->
                    assertTrue(cookies.writeChoice(prefs,host,selected))
                    onSaved(cookies.readChoice(prefs,host),prefs.getBoolean("global",false))
                }
            }
        }
        fun click(index:Int){
            assertTrue(row.performClick())
            val list=dialog.listView!!
            assertTrue(list.performItemClick(list.getChildAt(index),index,list.adapter.getItemId(index)))
            shadowOf(Looper.getMainLooper()).idle()
        }
        render("first.example");click(1)
        assertEquals(activity.getString(R.string.bridge_cookies_allow),value.text.toString())
        render("second.example");click(2)
        assertEquals(activity.getString(R.string.bridge_cookies_block),value.text.toString())
        render("first.example")
        assertEquals(activity.getString(R.string.bridge_cookies_allow),value.text.toString())
        click(0)
        assertEquals(activity.getString(R.string.bridge_cookies_global_value),value.text.toString())
        prefs.edit().putBoolean("global",true).apply()
        render("first.example")
        assertEquals(activity.getString(R.string.bridge_cookies_global_value),value.text.toString())
        assertEquals(activity.getString(R.string.bridge_cookies_inherited_effect,activity.getString(R.string.bridge_cookies_allow)),caption.text.toString())
        render("second.example")
        assertEquals(activity.getString(R.string.bridge_cookies_block),value.text.toString())
        assertEquals(BridgeThirdPartyCookies.Choice.INHERIT,cookies.readChoice(prefs,"first.example"))
        assertEquals(BridgeThirdPartyCookies.Choice.BLOCK,cookies.readChoice(prefs,"second.example"))
    }
}
