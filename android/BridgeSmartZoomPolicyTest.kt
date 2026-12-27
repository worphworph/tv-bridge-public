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
