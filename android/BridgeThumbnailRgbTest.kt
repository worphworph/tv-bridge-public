package com.phlox.tvwebbrowser.browser

import org.junit.Assert.*
import org.junit.Test

class BridgeThumbnailRgbTest {
    @Test fun exactSourceAndImageAreRequiredAndNeutralBlackIsValid() {
        val source = BridgeThumbnailRgb.sourceDigest("https://example.org/")
        val image = ByteArray(32) { 3 }
        val bytes = BridgeThumbnailRgb.encode(0, source, image)!!
        assertEquals(73, bytes.size)
        assertEquals(0, BridgeThumbnailRgb.decode(bytes, source, image))
        assertNull(BridgeThumbnailRgb.decode(bytes, BridgeThumbnailRgb.sourceDigest("https://other.org/"), image))
        assertNull(BridgeThumbnailRgb.decode(bytes, source, ByteArray(32) { 4 }))
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("https://"))
    }

    @Test fun malformedMetadataAndInvalidColorsAreRejected() {
        val h = ByteArray(32)
        assertNull(BridgeThumbnailRgb.encode(-1, h, h))
        assertNull(BridgeThumbnailRgb.encode(0x1000000, h, h))
        val bytes = BridgeThumbnailRgb.encode(0xabcdef, h, h)!!
        assertNull(BridgeThumbnailRgb.decode(bytes + 0.toByte(), h, h))
        assertNull(BridgeThumbnailRgb.decode(bytes.copyOf(72), h, h))
        bytes[4] = 2
        assertNull(BridgeThumbnailRgb.decode(bytes, h, h))
    }
}
