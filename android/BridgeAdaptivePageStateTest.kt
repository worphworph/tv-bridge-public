package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.*
import org.junit.Test

class BridgeAdaptivePageStateTest {
    private fun read(value: BridgeAdaptivePageState.Decision<Any>) =
        (value as BridgeAdaptivePageState.Decision.Read<Any>).ticket

    @Test fun oneReadPerCommittedDocumentAndUnchangedStateIsFree() {
        val state = BridgeAdaptivePageState<Any>()
        val tab = Any()
        assertSame(BridgeAdaptivePageState.Decision.None,state.select(tab,-1))
        val ticket = read(state.select(tab,1))
        repeat(1000) { assertSame(BridgeAdaptivePageState.Decision.None,state.select(tab,1)) }
        assertTrue(state.finish(ticket,BridgeAdaptivePageState.Result(0x224466,"meta")))
        repeat(1000) { assertSame(BridgeAdaptivePageState.Decision.None,state.select(tab,1)) }
        assertSame(BridgeAdaptivePageState.Decision.None,state.select(tab,-1))
        assertNotEquals(ticket,read(state.select(tab,2)))
    }

    @Test fun switchingUsesCachedColorAndStaleResponsesNeverApply() {
        val state = BridgeAdaptivePageState<Any>()
        val a=Any(); val b=Any()
        val ticketA=read(state.select(a,1))
        assertSame(BridgeAdaptivePageState.Decision.None,state.select(b,-1))
        assertFalse(state.finish(ticketA,BridgeAdaptivePageState.Result(0x111111,"meta")))
        val ticketB=read(state.select(b,1))
        val value=BridgeAdaptivePageState.Result(0x33AA77,"favicon")
        assertTrue(state.finish(ticketB,value))
        val newA=read(state.select(a,1))
        assertNotEquals(ticketA,newA)
        assertEquals(BridgeAdaptivePageState.Decision.Use(value),state.select(b,1))
        assertFalse(state.finish(newA,BridgeAdaptivePageState.Result(null,"manual")))
    }

    @Test fun pauseCancelsReadAndManualDisableClearsCache() {
        val state=BridgeAdaptivePageState<Any>();val a=Any()
        val first=read(state.select(a,1))
        state.pause()
        assertFalse(state.isCurrent(first))
        val second=read(state.select(a,1))
        assertTrue(state.finish(second,BridgeAdaptivePageState.Result(0xABCDEF,"meta")))
        state.clear()
        assertNotEquals(second,read(state.select(a,1)))
    }
    @Test fun paletteDerivationAndPaintAreIdempotentAndManualRestoresOnce() {
        var derivations=0
        val painted=mutableListOf<String?>()
        val gate=BridgeAdaptivePaletteGate<String>({ derivations++; if(it<10) "same" else "other" },{ painted.add(it); Unit })
        assertFalse(gate.apply(null))
        assertTrue(gate.apply(3))
        repeat(1000) { assertFalse(gate.apply(3)) }
        assertEquals(1,derivations)
        assertFalse(gate.apply(4)) // different RGB, same semantic result
        assertEquals(2,derivations)
        assertTrue(gate.apply(20))
        assertTrue(gate.apply(null))
        assertFalse(gate.apply(null))
        assertEquals(listOf("same","other",null),painted)
    }
    @Test fun absentSourceIsCachedAsManualWithoutRepeatRead() {
        val state=BridgeAdaptivePageState<Any>();val a=Any();val b=Any()
        val first=read(state.select(a,1))
        val absent=BridgeAdaptivePageState.Result(null,"manual")
        assertTrue(state.finish(first,absent))
        repeat(100) { assertSame(BridgeAdaptivePageState.Decision.None,state.select(a,1)) }
        read(state.select(b,1))
        assertEquals(BridgeAdaptivePageState.Decision.Use(absent),state.select(a,1))
    }

    @Test fun backgroundPreviewReadsOnlyExistingExactEpochWithoutChangingActiveTicket() {
        val state = BridgeAdaptivePageState<Any>()
        val a=Any(); val b=Any()
        val old = read(state.select(b,1))
        val blue = BridgeAdaptivePageState.Result(0x2233aa,"body")
        assertTrue(state.finish(old,blue))
        val active=read(state.select(a,1))
        repeat(100) {
            assertEquals(blue,state.cached(b,1))
            assertNull(state.cached(b,2))
            assertNull(state.cached(b,-1))
            assertTrue(state.isCurrent(active))
        }
    }

    @Test fun previewAndActiveResultsRemainIndependentAndBackRestoresLatestActive() {
        val state=BridgeAdaptivePresentation<Any>()
        val b=Any(); val c=Any()
        val red=BridgeAdaptivePageState.Result(0xaa2233,"body")
        val blue=BridgeAdaptivePageState.Result(0x2233aa,"body")
        val green=BridgeAdaptivePageState.Result(0x2233aa,"header")
        assertEquals(red,state.active(red))
        assertEquals(blue,state.show(b,blue))
        assertEquals(blue,state.active(green))
        assertEquals(blue,state.refresh(c,red))
        assertEquals(green,state.clear())
        assertNull(state.show(c,null).rgb)
        assertNull(state.active(green).rgb)
        assertNull(state.refresh(b,blue).rgb)
        assertEquals(red,state.refresh(c,red))
        assertEquals(green,state.clear())
        assertNull(state.reset().rgb)
    }

    @Test fun pendingPreviewPaintsOnlyFinalTargetAndIgnoresActiveOrStaleIntermediateUpdates() {
        val state=BridgeAdaptivePresentation<Any>()
        val a=Any(); val b=Any(); val c=Any()
        val red=BridgeAdaptivePageState.Result(0xaa2233,"body")
        val blue=BridgeAdaptivePageState.Result(0x2233aa,"body")
        val green=BridgeAdaptivePageState.Result(0x22aa33,"snapshot")
        val painted=mutableListOf<Int?>()
        val gate=BridgeAdaptivePaletteGate<Int>({it},{painted.add(it); Unit})
        gate.apply(state.active(red).rgb)
        gate.apply(state.show(a,blue).rgb)
        assertEquals(blue,state.await(b))
        assertFalse(gate.apply(state.active(green).rgb))
        assertFalse(gate.apply(state.refresh(a,red).rgb))
        assertFalse(gate.apply(state.refresh(b,red).rgb))
        assertEquals(blue,state.await(c))
        assertFalse(gate.apply(state.active(red).rgb))
        assertTrue(gate.apply(state.show(c,green).rgb))
        assertFalse(gate.apply(state.show(c,green).rgb))
        assertEquals(listOf(red.rgb,blue.rgb,green.rgb),painted)
        assertEquals(green,state.await(b))
        assertEquals(red,state.clear()) // terminal missing image or Back
        assertNull(state.show(b,null).rgb) // private or unverified bitmap
    }

    @Test fun unvisitedAndFailedPreviewNeverBorrowActivePalette() {
        val state=BridgeAdaptivePresentation<Any>()
        val a=Any(); val blank=Any(); val c=Any()
        val red=BridgeAdaptivePageState.Result(0xaa2233,"body")
        val blue=BridgeAdaptivePageState.Result(0x2233aa,"body")
        assertEquals(red,state.active(red))
        assertNull(state.missing(blank).rgb)
        assertNull(state.active(blue).rgb)
        assertNull(state.effective().rgb)
        assertEquals(blue,state.clear())
        assertEquals(blue,state.await(a))
        assertNull(state.missing(a).rgb)
        assertNull(state.refresh(c,red).rgb)
        assertEquals(red,state.show(c,red))
        assertNull(state.missing(blank).rgb)
        assertEquals(blue,state.clear())
    }

    @Test fun staleSameTabRequestCannotOverwriteNewPreviewOrReopen() {
        val requests=BridgeThumbnailPreviewRequest<Any>()
        val a=Any(); val b=Any()
        val first=requests.begin(a)
        val second=requests.begin(b)
        val third=requests.begin(a)
        assertFalse(requests.isCurrent(first))
        assertFalse(requests.isCurrent(second))
        assertTrue(requests.isCurrent(third))
        assertTrue(requests.isShowing(a))
        requests.invalidate()
        assertFalse(requests.isCurrent(third))
        assertFalse(requests.isShowing(a))
        val reopened=requests.begin(a)
        assertFalse(requests.isCurrent(third))
        assertTrue(requests.isCurrent(reopened))
    }

    @Test fun durableSnapshotPaletteRequiresVerifiedRgbAndNeverReusesUnmatchedLiveEpoch() {
        val live=BridgeAdaptivePageState.Result(0x123456,"body")
        val persisted=BridgeAdaptivePageState.Result(0xabcdef,"snapshot")
        val absent=BridgeAdaptivePageState.Result(null,"manual")
        assertEquals(live,bridgePreviewSnapshotResult(true,live,0xabcdef))
        assertEquals(persisted,bridgePreviewSnapshotResult(true,absent,0xabcdef))
        assertEquals(absent,bridgePreviewSnapshotResult(true,absent,null))
        assertEquals(persisted,bridgePreviewSnapshotResult(false,live,0xabcdef))
        assertEquals(persisted,bridgePreviewSnapshotResult(true,null,0xabcdef))
        assertNull(bridgePreviewSnapshotResult(false,live,null))
        assertNull(bridgePreviewSnapshotResult(false,null,-1))
        assertNull(bridgePreviewSnapshotResult(false,null,0x1000000))
        assertEquals(BridgeAdaptivePageState.Result(0,"snapshot"),bridgePreviewSnapshotResult(false,null,0))
    }
}
