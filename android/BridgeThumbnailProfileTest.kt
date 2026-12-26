package com.phlox.tvwebbrowser.webengine

import org.junit.Assert.*
import org.junit.Test

class BridgeThumbnailProfileTest {
    @Test fun defaultsAndExactManagedBufferSizes() {
        val p=BridgeThumbnailProfile.DEFAULT
        assertEquals(1920,p.width)
        assertEquals(1080,p.height)
        assertEquals(8294400L,p.decodedBytes)
        assertEquals(24883200L,p.offscreenBytes)
        assertTrue(p.lossless)
        assertEquals(4147200L,p.copy(depth=BridgeThumbnailDepth.RGB16).decodedBytes)
        assertEquals(1,p.pendingCount)
        assertEquals(1,p.cacheCount)
        assertTrue(p.maxEncodedBytes<=10*1024*1024L)
    }
    @Test fun exactSafeNamesAndProfileChanges() {
        for(r in BridgeThumbnailResolution.entries) for(d in BridgeThumbnailDepth.entries)
            for(lossless in listOf(true,false)) {
                val p=BridgeThumbnailProfile(r,d,lossless,85)
                assertEquals(p,BridgeThumbnailProfile.parse(p.tag))
                assertEquals(p,BridgeThumbnailProfile.fromFileName("any-prefix-${p.tag}.webp"))
            }
        assertNull(BridgeThumbnailProfile.fromFileName("legacy.png"))
        assertNull(BridgeThumbnailProfile.parse("p999d32l"))
        assertNull(BridgeThumbnailProfile.parse("p1080d32q1"))
    }
    @Test fun asyncNativeOwnerIsNotReleasedUntilCallbackCompletes() {
        val token=BridgeThumbnailLease.tryAcquire()!!
        token.retain()
        token.release()
        assertNull(BridgeThumbnailLease.tryAcquire())
        token.release()
        BridgeThumbnailLease.tryAcquire()!!.release()
    }
}
