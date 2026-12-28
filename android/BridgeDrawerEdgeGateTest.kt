package com.phlox.tvwebbrowser.activity.main

import com.phlox.tvwebbrowser.widgets.cursor.bridgeDrawerDirectionApproach
import org.junit.Assert.*
import org.junit.Test

class BridgeDrawerEdgeGateTest {
    private val region = BridgeDrawerEdgeRegion(982f, 450f, 18f, 48f, 112f, 6f, 14f)

    @Test fun intentionalRightwardApproachTriggersBeforePhysicalOverlap() {
        val gate = BridgeDrawerEdgeGate()
        assertFalse(region.hit(890f, 474f))
        assertTrue(region.approach(890f, 474f))
        assertFalse(gate.observe(region, 840f, 474f, true))
        assertTrue(gate.observe(region, 890f, 474f, true))
        assertFalse(gate.observe(region, 990f, 474f, true))
    }

    @Test fun verticalScrollStationaryAndDragIntentDoNotTrigger() {
        val gate = BridgeDrawerEdgeGate()
        // Runtime supplies false for vertical, stationary, dragging or grab intent.
        for (y in listOf(200f, 444f, 474f, 502f, 800f))
            assertFalse(gate.observe(region, 997f, y, false))
        assertFalse(gate.observe(region, 997f, 200f, true))
        assertFalse(gate.observe(region, 997f, 800f, true))
        assertTrue(gate.observe(region, 930f, 475f, true))
    }

    @Test fun latchSurvivesClosingAndSmallBoundaryJitterUntilPointerLeaves() {
        val gate = BridgeDrawerEdgeGate()
        gate.latch() // explicit click, automatic offer or hover has opened the drawer
        assertFalse(gate.observe(region, 995f, 474f, true))
        assertFalse(gate.observe(region, 865f, 474f, true)) // release hysteresis
        assertFalse(gate.observe(region, 995f, 474f, true))
        assertFalse(gate.observe(region, 835f, 474f, false))
        assertFalse(gate.latched)
        assertTrue(gate.observe(region, 900f, 474f, true))
        gate.reset() // navigation resets the one-shot latch
        assertFalse(gate.latched)
    }

    @Test fun onlyUnpressedRightwardDominantIntentArmsHover() {
        assertTrue(bridgeDrawerDirectionApproach(1f, .1f, false, false, false))
        assertFalse(bridgeDrawerDirectionApproach(0f, 1f, false, false, false))
        assertFalse(bridgeDrawerDirectionApproach(1f, 1f, false, false, false))
        assertFalse(bridgeDrawerDirectionApproach(-1f, 0f, false, false, false))
        assertFalse(bridgeDrawerDirectionApproach(1f, 0f, true, false, false))
        assertFalse(bridgeDrawerDirectionApproach(1f, 0f, false, true, false))
        assertFalse(bridgeDrawerDirectionApproach(1f, 0f, false, false, true))
    }

    @Test fun clickableRegionIsOnlyThePhysicalTabAndSmallSlop() {
        assertFalse(region.hit(900f, 474f))
        assertTrue(region.hit(981f, 474f))
        assertTrue(region.hit(998f, 474f))
        assertFalse(region.hit(998f, 620f))
    }
}
