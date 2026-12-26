package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.assertEquals
import org.junit.Test

class BridgeTabPreviewStatusTest {
    @Test fun actualVisibleContentWinsOverLazyEngineState() {
        assertEquals(BridgeTabPreviewStatus.LIVE, BridgeTabPreviewStatus.of(true,false,false,true))
        assertEquals(BridgeTabPreviewStatus.LOADING, BridgeTabPreviewStatus.of(true,true,true,true))
        assertEquals(BridgeTabPreviewStatus.PREVIEW, BridgeTabPreviewStatus.of(false,false,true,false))
        assertEquals(BridgeTabPreviewStatus.PREVIEW, BridgeTabPreviewStatus.of(false,true,true,true))
        assertEquals(BridgeTabPreviewStatus.NOT_LOADED, BridgeTabPreviewStatus.of(false,false,false,false))
        assertEquals(BridgeTabPreviewStatus.UNAVAILABLE, BridgeTabPreviewStatus.of(false,false,false,true))
        assertEquals(BridgeTabPreviewStatus.LOADING, BridgeTabPreviewStatus.of(false,true,false,true))
    }
}
