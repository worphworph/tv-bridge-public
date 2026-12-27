package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.*
import org.junit.Test

class BridgeBrowserDownloadPresentationTest {
    private val a=BridgeBrowserDownloadPresentation.Row(1,10,"one.zip",100,40)
    private val b=BridgeBrowserDownloadPresentation.Row(2,20,"two.zip",0,12)
    @Test fun oldestFirstAndHonestUnknown() {
        val first=BridgeBrowserDownloadPresentation.select(null,listOf(b,a))!!
        assertEquals("one.zip", first.name)
        assertEquals(40, first.percent)
        assertEquals(1,first.additional)
        val second=BridgeBrowserDownloadPresentation.select(null,listOf(b))!!
        assertEquals(0,second.percent)
        assertTrue(second.indeterminate)
        assertEquals(12L,second.written)
        assertEquals(0,second.additional)
        assertNull(BridgeBrowserDownloadPresentation.select(null,emptyList()))
    }
    @Test fun realIncomingHasPriorityAndBrowserReturnsAfterward() {
        val p=BridgeTransferProgress()
        p.begin("incoming","receiver.apk",100)
        p.written("incoming",25)
        val incoming=BridgeBrowserDownloadPresentation.select(p.state.value,listOf(a,b))!!
        assertEquals("incoming",incoming.id)
        assertEquals(25,incoming.percent)
        assertEquals(2,incoming.additional)
        p.finish("incoming")
        assertEquals("one.zip",BridgeBrowserDownloadPresentation.select(p.state.value,listOf(a,b))!!.name)
    }
    @Test fun byteOverflowAndRegistryCleanup() {
        val large=BridgeBrowserDownloadPresentation.select(null,listOf(
            BridgeBrowserDownloadPresentation.Row(3,30,"big",Long.MAX_VALUE,Long.MAX_VALUE/2)))!!
        assertEquals(50,large.percent)
        BridgeBrowserDownloadUi.register(991)
        assertTrue(991L in BridgeBrowserDownloadUi.known.value)
        BridgeBrowserDownloadUi.forgetTerminal(sequenceOf(991L))
        assertFalse(991L in BridgeBrowserDownloadUi.known.value)
    }
    @Test fun termuxIsThirdSeparateSourceNotReplacementForOrdinaryDownloads() {
        val external=BridgeTransferProgress.Snapshot("termux:test","external.apk",100,20,
            BridgeTransferProgress.Stage.DOWNLOADING)
        assertEquals(external,BridgeBrowserDownloadPresentation.select(null,emptyList(),external))
        val browser=BridgeBrowserDownloadPresentation.select(null,listOf(a),external)!!
        assertEquals("one.zip",browser.name)
        assertEquals(1,browser.additional)
        val incoming=BridgeTransferProgress().apply { begin("receive","first.apk",100) }
        assertEquals(2,BridgeBrowserDownloadPresentation.select(incoming.state.value,listOf(a),external)!!.additional)
        assertNull(BridgeBrowserDownloadPresentation.select(null,emptyList(),null))
    }
}
