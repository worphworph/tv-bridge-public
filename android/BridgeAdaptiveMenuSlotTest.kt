package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.*
import org.junit.Test

class BridgeAdaptiveMenuSlotTest {
    @Test fun unchangedRevisionAndObservedValueDoNothing() {
        val slot = BridgeAdaptiveMenuSlot("manual")
        assertEquals(BridgeAdaptiveMenuSlot.Decision.UPDATE, slot.decide("manual", 1, true))
        slot.commit("adaptive", 1)
        repeat(30) { assertEquals(BridgeAdaptiveMenuSlot.Decision.NONE, slot.decide("adaptive", 1, true)) }
        assertEquals("manual", slot.original)
        assertEquals(BridgeAdaptiveMenuSlot.Decision.UPDATE, slot.decide("adaptive", 2, true))
    }

    @Test fun recycledRendererValueBecomesOriginalEvenInSameRevision() {
        val slot = BridgeAdaptiveMenuSlot("firstManual")
        slot.commit("adaptive", 1)
        assertEquals(BridgeAdaptiveMenuSlot.Decision.UPDATE, slot.decide("nextManual", 1, true))
        assertEquals("nextManual", slot.original)
        assertFalse(slot.hasApplied)
        slot.commit("nextAdaptive", 1)
        assertEquals(BridgeAdaptiveMenuSlot.Decision.RESTORE, slot.decide("nextAdaptive", 2, false))
        assertEquals("nextManual", slot.original)
        slot.restored(2)
        assertEquals(BridgeAdaptiveMenuSlot.Decision.NONE, slot.decide("nextManual", 2, false))
    }

    @Test fun externalOverwriteWhileOffIsNotRestoredOverRenderer() {
        val slot = BridgeAdaptiveMenuSlot("manual")
        slot.commit("adaptive", 4)
        assertEquals(BridgeAdaptiveMenuSlot.Decision.NONE, slot.decide("favicon", 5, false))
        assertEquals("favicon", slot.original)
        assertFalse(slot.hasApplied)
    }

    @Test fun busyLabelSuppressesPaletteAndRestorationUntilRendererResumes() {
        val slot = BridgeAdaptiveMenuSlot("manual")
        slot.commit("adaptive", 1)
        slot.setSuppressed(true)
        assertEquals(BridgeAdaptiveMenuSlot.Decision.NONE, slot.decide("transparent", 2, false))
        assertEquals("manual", slot.original)
        slot.setSuppressed(false)
        assertEquals(BridgeAdaptiveMenuSlot.Decision.UPDATE, slot.decide("manual", 3, true))
        slot.commit("adaptive2", 3)
        assertEquals(BridgeAdaptiveMenuSlot.Decision.RESTORE, slot.decide("adaptive2", 4, false))
    }

    @Test fun evaluatedUnsupportedValueDoesNotRepeatUntilRendererWrites() {
        val slot = BridgeAdaptiveMenuSlot(null)
        assertEquals(BridgeAdaptiveMenuSlot.Decision.UPDATE, slot.decide(null, 1, true))
        slot.evaluated(1)
        assertEquals(BridgeAdaptiveMenuSlot.Decision.NONE, slot.decide(null, 1, true))
        assertEquals(BridgeAdaptiveMenuSlot.Decision.UPDATE, slot.decide("new", 1, true))
    }
}
