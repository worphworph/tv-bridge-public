package com.phlox.tvwebbrowser.activity.main.view

import android.content.Context
import android.util.Log
import androidx.appcompat.app.AlertDialog
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.webengine.webview.BridgeThirdPartyCookies.Choice

/** Explicit native list click, then commit once after dismissal. Back never saves. */
object BridgeCookieChoiceDialog {
    private val modes=listOf(Choice.INHERIT,Choice.ALLOW,Choice.BLOCK)
    fun modeAt(index:Int):Choice?=modes.getOrNull(index)
    fun show(context:Context,initial:Choice,onChoice:(Choice)->Unit):AlertDialog {
        val labels=intArrayOf(R.string.bridge_cookies_inherit,R.string.bridge_cookies_allow,R.string.bridge_cookies_block)
            .map{context.getString(it)}.toTypedArray()
        val dialog=AlertDialog.Builder(context).setTitle(R.string.bridge_third_party_cookies)
            .setSingleChoiceItems(labels,modes.indexOf(initial),null).create()
        var chosen:Choice?=null
        var delivered=false
        dialog.setOnDismissListener {
            if(!delivered){delivered=true;chosen?.let(onChoice)}
        }
        dialog.show()
        dialog.listView?.apply {
            setOnItemClickListener { _,_,index,_ ->
                val choice=modeAt(index)?:return@setOnItemClickListener
                if(chosen==null){
                    chosen=choice
                    runCatching{Log.i("BridgeCookieMode","stage=click requested=$choice")}
                    dialog.dismiss()
                }
            }
            setSelection(modes.indexOf(initial))
            requestFocus()
        }
        return dialog
    }
    fun recordRender(expected:Choice,matches:Boolean,attached:Boolean,shown:Boolean) {
        runCatching{Log.i("BridgeCookieMode","stage=render expected=$expected labelMatches=$matches attached=$attached shown=$shown")}
    }
    fun record(before:Choice,requested:Choice,persisted:Choice,saved:Boolean,active:Boolean) {
        // Fixed enums and booleans only: no hosts, URLs, cookie values or contents.
        runCatching{Log.i("BridgeCookieMode","stage=commit before=$before requested=$requested persisted=$persisted saved=$saved active=$active")}
    }
}
