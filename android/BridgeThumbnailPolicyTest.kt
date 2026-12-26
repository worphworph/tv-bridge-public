package com.phlox.tvwebbrowser.webengine
import org.junit.Assert.*
import org.junit.Test
class BridgeThumbnailPolicyTest {
    @Test fun previewsAreBoundedAndPreserveAspect() {
        assertEquals(BridgeThumbnailPolicy.Size(1280,720),BridgeThumbnailPolicy.size(3840,2160))
        assertEquals(BridgeThumbnailPolicy.Size(405,720),BridgeThumbnailPolicy.size(1080,1920))
        assertEquals(BridgeThumbnailPolicy.Size(100,50),BridgeThumbnailPolicy.size(100,50))
        assertNull(BridgeThumbnailPolicy.size(0,100))
    }
    @Test fun qualityBudgetAndResolutionGuard() {
        assertEquals(3686400, BridgeThumbnailPolicy.MAX_BITMAP_BYTES)
        assertEquals(7372800, BridgeThumbnailPolicy.MAX_BITMAP_BYTES * BridgeThumbnailPolicy.CLEAN_CACHE_COUNT)
        assertEquals(2, BridgeThumbnailPolicy.MAX_PENDING_WRITES)
        assertTrue(BridgeThumbnailPolicy.resolutionDoesNotRegress(960,540,1280,720))
        assertFalse(BridgeThumbnailPolicy.resolutionDoesNotRegress(1280,720,960,540))
    }
    @Test fun lruPrefersOldCleanEntriesAndNeverEvictsProtected() {
        val entries = listOf(3, 1, 4, 2, 5)
        assertEquals(listOf(2, 3), BridgeThumbnailPolicy.evictions(entries, 3, { it == 1 || it == 4 }, { it.toLong() }))
        assertEquals(listOf(2, 3, 5), BridgeThumbnailPolicy.evictions(entries, 1, { it == 1 || it == 4 }, { it.toLong() }))
    }
    @Test fun rejectsUniformNeutralAndTransparentRendererPlaceholders() {
        for (grey in listOf(0xff000000,0xff808080,0xfffefefe,0xff242424).map { it.toInt() })
            assertFalse(BridgeThumbnailPolicy.useful(IntArray(48) { grey }))
        assertFalse(BridgeThumbnailPolicy.useful(IntArray(48)))
        assertFalse(BridgeThumbnailPolicy.useful(IntArray(48){ if(it%2==0) 0xff303030.toInt() else 0xff333333.toInt() }))
    }
    @Test fun acceptsActualPageContrastAndColorWithoutInsertingHue() {
        assertTrue(BridgeThumbnailPolicy.useful(IntArray(48){ if(it%5==0) 0xffeeeeee.toInt() else 0xff121214.toInt() }))
        assertTrue(BridgeThumbnailPolicy.useful(IntArray(48){ 0xff203b4e.toInt() }))
    }
}
