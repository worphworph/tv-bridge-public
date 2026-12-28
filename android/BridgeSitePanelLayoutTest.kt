package com.phlox.tvwebbrowser.webengine.webview

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView
import com.phlox.tvwebbrowser.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BridgeSitePanelLayoutTest {
    @Test fun compactPanelKeepsNaturalRowsAndCanScrollToLastRowInShortViewport() {
        val ctx=ContextThemeWrapper(RuntimeEnvironment.getApplication(),R.style.AppTheme)
        val root=FrameLayout(ctx)
        LayoutInflater.from(ctx).inflate(R.layout.view_site_panel,root,true)
        val scroll=root.findViewById<ScrollView>(R.id.svSiteSettings)
        val body=scroll.findViewById<View>(R.id.vSiteSettings)
        val last=body.findViewById<View>(R.id.llClearData)
        val rows=listOf(R.id.llAdBlock,R.id.llPopups,R.id.llSiteView,R.id.llPlayer,
            R.id.llThirdPartyCookies,R.id.llClearData).map { body.findViewById<View>(it) }
        val width=ctx.resources.getDimensionPixelSize(R.dimen.ds_site_panel_width)
        val height=(270*ctx.resources.displayMetrics.density+.5f).toInt()
        scroll.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.AT_MOST))
        scroll.layout(0,0,scroll.measuredWidth,scroll.measuredHeight)
        val normal=ctx.resources.getDimensionPixelSize(R.dimen.ds_panel_row_height)
        assertEquals(body.findViewById<View>(R.id.vSiteViewSeparator).layoutParams.height,
            body.findViewById<View>(R.id.vClearDataSeparator).layoutParams.height)
        assertTrue(rows.all { it.measuredHeight>=normal })
        assertTrue(body.measuredHeight>scroll.measuredHeight)
        assertTrue(last.bottom<body.measuredHeight)
        scroll.scrollTo(0,body.measuredHeight)
        assertTrue(scroll.scrollY>0)
        assertTrue(last.bottom-scroll.scrollY<=scroll.height)
    }
}
