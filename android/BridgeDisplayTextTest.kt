package com.phlox.tvwebbrowser.activity.main

import org.junit.Assert.*
import org.junit.Test

class BridgeDisplayTextTest {
    private val dataUrl = "data:text/html;charset=utf-8;tvbridge=1;base64," +
        java.util.Base64.getEncoder().encodeToString(("<!doctype html><!--TVB-PREVIEW-->" +
            "x".repeat(740_000)).toByteArray())

    @Test fun largePrivatePageNeverReachesWidgets() {
        assertTrue(dataUrl.length > 900_000)
        assertTrue(BridgeDisplayText.isPrivateAddress(dataUrl))
        assertEquals("Local page", BridgeDisplayText.address(dataUrl))
        assertEquals("Local page", BridgeDisplayText.title("", dataUrl))
        assertEquals("Local page", BridgeDisplayText.label(dataUrl))
        assertEquals("", BridgeDisplayText.editableAddress(dataUrl))
        assertSame(dataUrl, BridgeDisplayText.restoreAddress(dataUrl, ""))
    }

    @Test fun onlySavedGeneratedHomeGetsHomePageAddressLabel() {
        val another = dataUrl + "AAAA"
        assertEquals("Home page", BridgeDisplayText.addressBar(dataUrl, dataUrl, "Home page"))
        assertEquals("Local page", BridgeDisplayText.addressBar(another, dataUrl, "Home page"))
        assertEquals("Local page", BridgeDisplayText.addressBar(dataUrl, null, "Home page"))
        assertEquals("https://example.org/", BridgeDisplayText.addressBar("https://example.org/", dataUrl, "Home page"))
        assertEquals("Strona startowa", BridgeDisplayText.addressBar(dataUrl, dataUrl, "Strona startowa"))
        assertEquals("", BridgeDisplayText.editableAddress(dataUrl))
        assertEquals("Local page", BridgeDisplayText.address(dataUrl))
    }

    @Test fun longOrdinaryAddressAndNamePreserveRawWhenUnchanged() {
        val raw = "https://example.org/" + "x".repeat(10_000)
        val title = "A".repeat(10_000)
        assertTrue(BridgeDisplayText.address(raw).length <= 512)
        assertTrue(BridgeDisplayText.label(title).length <= 256)
        val edit = BridgeDisplayText.editableAddress(raw)
        assertEquals(2048, edit.length)
        assertSame(raw, BridgeDisplayText.restoreAddress(raw, edit))
        assertSame(title, BridgeDisplayText.restoreLabel(title, BridgeDisplayText.label(title)))
        assertEquals("https://new.example/", BridgeDisplayText.restoreAddress(raw, "https://new.example/"))
        assertEquals("New title", BridgeDisplayText.restoreLabel(title, "New title"))
    }

    @Test fun unicodeBoundaryAndNormalValues() {
        val title = "x".repeat(254) + "😀" + "tail"
        assertEquals("x".repeat(254) + "…", BridgeDisplayText.label(title))
        assertEquals("https://example.org/", BridgeDisplayText.address("https://example.org/"))
        assertEquals("Page", BridgeDisplayText.title("Page", dataUrl))
        assertEquals("Local page", BridgeDisplayText.address("DATA:text/plain,abc"))
        assertEquals("Local page", BridgeDisplayText.label("<!DOCTYPE html>" + "x".repeat(1_000_000)))
        assertEquals("Local page", BridgeDisplayText.label("Caption: " + dataUrl))
        assertEquals("Local page", BridgeDisplayText.address("Caption: " + dataUrl))
        assertEquals("Local page", BridgeDisplayText.label("<!--TVB-PREVIEW-->"))
        assertEquals("Explaining <html> tags", BridgeDisplayText.label("Explaining <html> tags"))
    }
}
