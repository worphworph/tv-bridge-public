package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BridgeSafeObservationTest {
    @Test fun rejectsPrivateAndOpaqueLocations() {
        assertTrue(BridgeSafeObservation.publicUrl("https://example.org/news", true))
        assertFalse(BridgeSafeObservation.publicUrl("https://example.org/news?search=test", true))
        assertTrue(BridgeSafeObservation.publicUrl("https://example.org/news?search=test", false))
        assertFalse(BridgeSafeObservation.publicUrl("https://accounts.example.org/login", false))
        assertFalse(BridgeSafeObservation.publicUrl("https://example.org/article?access_token=secret", false))
        assertFalse(BridgeSafeObservation.publicUrl("https://user:pass@example.org/article", true))
        assertFalse(BridgeSafeObservation.publicUrl("file:///data/private.html", false))
        assertFalse(BridgeSafeObservation.publicUrl("https://example.org/article#secret", true))
    }
}
