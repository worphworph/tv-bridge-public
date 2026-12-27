package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.*
import org.junit.Test

class BridgeSmartZoomPolicyTest {
    @Test fun measuredShieldFormUsesActualVisualViewportAndFitsWholeRegion() {
        // User's measured generated form: 904 CSS px block, content union from
        // actual heading/label text ranges and controls is 523 x 288.
        val rect=BridgeSmartZoomPolicy.Rect(28.0,28.0,551.0,316.0)
        val initial=BridgeSmartZoomPolicy.Viewport(96.0,54.0,768.0,432.0,1.25,960.0,960.0,540.0)
        assertFalse(BridgeSmartZoomPolicy.fullyVisible(rect,initial))
        val factor=BridgeSmartZoomPolicy.factor(rect,initial)!!
        assertEquals(768.0/523*0.92,factor,0.0001)
        val after=initial.copy(width=initial.width/factor,height=initial.height/factor,scale=initial.scale*factor)
        val center=BridgeSmartZoomPolicy.center(rect,after)!!
        assertTrue(center.x>=0&&center.y>=0)
        val result=after.copy(x=center.x,y=center.y)
        assertTrue(BridgeSmartZoomPolicy.fullyVisible(rect,result))
        assertTrue(BridgeSmartZoomPolicy.centered(rect,result))
        assertEquals(125,BridgeSmartZoomPolicy.visualZoomPercent(initial))
        // Use observed WebView dimensions and current native scroll, not
        // 3840x2160 HDMI output or CSS layout 960x540.
        val native=BridgeSmartZoomPolicy.scrollTarget(rect,after,1920,1080,400,300)!!
        assertTrue(native.first<400&&native.second<300)
    }
    @Test fun tinyValidTargetUsesMaximumRatherThanRejectingAndPreservesBounds() {
        val v=BridgeSmartZoomPolicy.Viewport(0.0,0.0,1848.0,1040.0,1.0,1848.0,1848.0,12000.0)
        val imdb=BridgeSmartZoomPolicy.Rect(100.0,100.0,336.0,203.0)
        assertTrue(BridgeSmartZoomPolicy.desiredFactor(imdb,v)!!>3.5)
        assertEquals(3.5,BridgeSmartZoomPolicy.factor(imdb,v)!!,0.000001)
        val offscreen=BridgeSmartZoomPolicy.Rect(430.0,10210.0,750.0,10420.0)
        val dest=BridgeSmartZoomPolicy.center(offscreen,v)!!
        assertTrue(dest.y>9500)
        val centered=v.copy(x=dest.x,y=dest.y)
        assertTrue(BridgeSmartZoomPolicy.fullyVisible(offscreen,centered))
        assertNull(BridgeSmartZoomPolicy.factor(BridgeSmartZoomPolicy.Rect(0.0,0.0,1848.0,12000.0),v))
    }
    @Test fun anchoredSidePanelMayOnlyPinchWithinVisibleGeometry() {
        val v=BridgeSmartZoomPolicy.Viewport(0.0,0.0,960.0,540.0,1.0,960.0,960.0,2000.0)
        val panel=BridgeSmartZoomPolicy.Rect(650.0,24.0,846.0,458.0)
        val safe=BridgeSmartZoomPolicy.anchoredFactor(panel,v)!!
        assertTrue(safe>=1.0&&safe<=BridgeSmartZoomPolicy.factor(panel,v)!!)
        assertNull(BridgeSmartZoomPolicy.anchoredFactor(panel.copy(right=1100.0),v))
        assertEquals(3.5,BridgeSmartZoomPolicy.factor(BridgeSmartZoomPolicy.Rect(300.0,50.0,350.0,70.0),v)!!,0.000001)
    }
    @Test fun boundsClampOnlyWhenNeededAndDoNotClaimCenteredWhenNotPossible() {
        val v=BridgeSmartZoomPolicy.Viewport(0.0,0.0,600.0,300.0,1.6,960.0,960.0,540.0)
        val edge=BridgeSmartZoomPolicy.Rect(0.0,0.0,200.0,100.0)
        assertEquals(BridgeSmartZoomPolicy.Origin(0.0,0.0),BridgeSmartZoomPolicy.center(edge,v))
        assertTrue(BridgeSmartZoomPolicy.fullyVisible(edge,v))
        assertFalse(BridgeSmartZoomPolicy.centered(edge,v))
        assertNull(BridgeSmartZoomPolicy.factor(edge.copy(left=-30.0),v))
        assertNull(BridgeSmartZoomPolicy.scrollTarget(edge,v,1920,400,0,0))
        val larger=BridgeSmartZoomPolicy.Rect(28.0,28.0,930.0,510.0)
        assertFalse(BridgeSmartZoomPolicy.fullyVisible(larger,v))
    }
}
