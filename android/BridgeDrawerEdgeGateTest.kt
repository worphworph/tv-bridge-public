package com.phlox.tvwebbrowser.activity.main

import com.phlox.tvwebbrowser.widgets.cursor.bridgeDrawerDirectionApproach
import org.junit.Assert.*
import org.junit.Test

class BridgeDrawerEdgeGateTest {
    private val region = BridgeDrawerEdgeRegion(982f, 450f, 18f, 48f, 26f, 16f, 6f, 14f)

    @Test fun rightwardApproachOnlyOpensCloseToHandle() {
        val gate = BridgeDrawerEdgeGate()
        assertFalse(region.approach(890f, 474f))
        assertFalse(gate.observe(region, 890f, 474f, true))
        assertFalse(gate.observe(region, 950f, 474f, true))
        assertFalse(region.hit(960f, 474f))
        assertTrue(gate.observe(region, 960f, 474f, true))
        assertFalse(gate.observe(region, 990f, 474f, true))
    }

    @Test fun downwardAndUpwardApproachesOpenAtHandleColumn() {
        val down = BridgeDrawerEdgeGate()
        assertFalse(down.observe(region, 990f, 400f, true))
        assertFalse(down.observe(region, 990f, 430f, true))
        assertTrue(down.observe(region, 990f, 438f, true))
        val up = BridgeDrawerEdgeGate()
        assertFalse(up.observe(region, 990f, 550f, true))
        assertFalse(up.observe(region, 990f, 520f, true))
        assertTrue(up.observe(region, 990f, 510f, true))
    }

    @Test fun fastSweptStepsCannotSkipUnderOrPastTab() {
        val horizontal = BridgeDrawerEdgeGate()
        assertFalse(horizontal.observe(region, 900f, 474f, true))
        assertTrue(horizontal.observe(region, 998f, 474f, true))
        val vertical = BridgeDrawerEdgeGate()
        assertFalse(vertical.observe(region, 990f, 400f, true))
        assertTrue(vertical.observe(region, 990f, 540f, true)) // crosses despite endpoint outside
        val diagonal = BridgeDrawerEdgeGate()
        assertFalse(diagonal.observe(region, 900f, 400f, true))
        assertTrue(diagonal.observe(region, 998f, 474f, true))
    }

    @Test fun unrelatedVerticalScrollStationaryAndDragDoNotTrigger() {
        val gate = BridgeDrawerEdgeGate()
        assertFalse(gate.observe(region, 960f, 400f, true))
        assertFalse(gate.observe(region, 960f, 550f, true))
        assertFalse(gate.observe(region, 990f, 400f, false))
        assertFalse(gate.observe(region, 990f, 474f, false))
        assertFalse(gate.observe(region, 990f, 474f, true))
        assertFalse(gate.observe(region, 990f, 510f, true)) // moving away
    }

    @Test fun latchSurvivesCloseAndJitterUntilPointerLeaves() {
        val gate = BridgeDrawerEdgeGate()
        gate.latch()
        assertFalse(gate.observe(region, 995f, 474f, true))
        assertFalse(gate.observe(region, 945f, 474f, true))
        assertFalse(gate.observe(region, 995f, 474f, true))
        assertFalse(gate.observe(region, 900f, 474f, false))
        assertFalse(gate.latched)
        assertTrue(gate.observe(region, 965f, 474f, true))
        gate.reset()
        assertFalse(gate.latched)
    }

    @Test fun blockedPositionIsNotReusedForSweep() {
        val gate = BridgeDrawerEdgeGate()
        assertFalse(gate.observe(region, 900f, 474f, true))
        gate.forgetPosition()
        assertFalse(gate.observe(region, 998f, 474f, true))
    }

    @Test fun onlyUnpressedMovementArmsHover() {
        assertTrue(bridgeDrawerDirectionApproach(1f, .1f, false, false, false))
        assertTrue(bridgeDrawerDirectionApproach(0f, 1f, false, false, false))
        assertTrue(bridgeDrawerDirectionApproach(0f, -1f, false, false, false))
        assertTrue(bridgeDrawerDirectionApproach(1f, 1f, false, false, false))
        assertFalse(bridgeDrawerDirectionApproach(0f, 0f, false, false, false))
        assertFalse(bridgeDrawerDirectionApproach(1f, 0f, true, false, false))
        assertFalse(bridgeDrawerDirectionApproach(1f, 0f, false, true, false))
        assertFalse(bridgeDrawerDirectionApproach(1f, 0f, false, false, true))
    }

    @Test fun clickableRegionRemainsOnlyPhysicalTabAndSmallSlop() {
        assertFalse(region.hit(960f, 474f))
        assertTrue(region.hit(981f, 474f))
        assertTrue(region.hit(998f, 474f))
        assertFalse(region.hit(998f, 620f))
    }
}
