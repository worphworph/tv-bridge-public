package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.*
import org.junit.Test

class BridgeTransferProgressTest {
    @Test fun bytesAreMonotonicAndStagesAreTruthful() {
        val p = BridgeTransferProgress()
        p.begin("one", "x.apk", 104)
        assertEquals(0, p.state.value!!.percent)
        p.stage("one", BridgeTransferProgress.Stage.VERIFYING)
        assertEquals(BridgeTransferProgress.Stage.RECEIVING, p.state.value!!.stage)
        p.written("one", 52); assertEquals(50, p.state.value!!.percent)
        p.written("one", 1); assertEquals(52L, p.state.value!!.written)
        p.written("one", 105); assertEquals(52L, p.state.value!!.written)
        p.written("one", 104); assertEquals(100, p.state.value!!.percent)
        p.stage("one", BridgeTransferProgress.Stage.VERIFYING)
        assertEquals(BridgeTransferProgress.Stage.VERIFYING, p.state.value!!.stage)
        p.stage("one", BridgeTransferProgress.Stage.SAVING)
        assertEquals(BridgeTransferProgress.Stage.SAVING, p.state.value!!.stage)
        p.finish("one"); assertNull(p.state.value)
    }
    @Test fun staleUpdatesAndCleanupCannotReplaceCurrentTransfer() {
        val p = BridgeTransferProgress()
        p.begin("old", "a", 1)
        p.begin("new", "b", 0)
        p.written("old", 1); p.finish("old")
        assertEquals("new", p.state.value!!.id)
        assertEquals(0, p.state.value!!.percent)
        p.stage("new", BridgeTransferProgress.Stage.VERIFYING)
        assertEquals(100, p.state.value!!.percent)
        p.finish("new"); assertNull(p.state.value)
    }
}
