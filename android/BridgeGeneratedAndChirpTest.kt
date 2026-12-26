package com.phlox.tvwebbrowser.activity.main

import android.util.Base64
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class BridgeGeneratedAndChirpTest {
    private fun decode(url:String)=String(Base64.decode(url.removePrefix(BridgeGeneratedPage.PREFIX),Base64.DEFAULT),Charsets.UTF_8)
    @Test fun engineChoiceFailsClosedAndDefaultsToGecko(){
        assertEquals(BridgeEngineSelection.GECKO, BridgeEngineSelection.resolve(null, true))
        assertEquals(BridgeEngineSelection.GECKO, BridgeEngineSelection.resolve("invalid", true))
        assertEquals(BridgeEngineSelection.GECKO, BridgeEngineSelection.resolve(BridgeEngineSelection.CHROMIUM, false))
        assertEquals(BridgeEngineSelection.CHROMIUM, BridgeEngineSelection.resolve(BridgeEngineSelection.CHROMIUM, true))
        assertEquals(BridgeEngineSelection.GECKO, BridgeEngineSelection.resolve(BridgeEngineSelection.GECKO, true))
    }
    @Test fun generatedMarkupIsClosedAndOpaque(){
        val url=BridgeGeneratedPage.render("Tytuł <test>","<h1>Zażółć gęślą jaźń</h1><p>A &amp; B</p>")
        val text=decode(url)
        assertTrue(text.contains("Tytuł &lt;test&gt;"))
        assertTrue(text.contains("Zażółć gęślą jaźń"))
        assertTrue(text.contains("A &amp; B"))
        assertTrue(text.contains("default-src 'none'"))
        assertTrue(BridgeGeneratedPage.publicUrl(url).startsWith("about:blank#tvbridge-"))
        assertFalse(BridgeGeneratedPage.publicUrl(url).contains("base64"))
    }
    @Test fun generatedPageTextIsLocallyReadableWithoutScript(){
        val url=BridgeGeneratedPage.render("Test","<h1>Wszechświat</h1><p>Zażółć gęślą jaźń &amp; gwiazdy.</p>")
        val speech=BridgeGeneratedPage.localReaderText(url)
        assertTrue(speech.contains("Wszechświat"))
        assertTrue(speech.contains("Zażółć gęślą jaźń & gwiazdy."))
        assertFalse(speech.contains("querySelectorAll"))
        assertTrue(runCatching{BridgeGeneratedPage.localReaderText("https://example.com")}.isFailure)
    }
    @Test fun generatedMarkupRejectsActiveAndForeignContent(){
        for(fragment in listOf("<script>alert(1)</script>","<p onclick=\"x\">x</p>","<iframe/>",
            "<!DOCTYPE x><p>x</p>","<audio src=\"https://example.com/x.wav\"/>",
            "<img src=\"https://example.com/x\"/>","<a href=\"https://example.com/\">x</a>",
            "<p>unclosed","<p>"+"ą".repeat(5000)+"</p>")){
            assertTrue("Rejected unsafe fragment",runCatching{BridgeGeneratedPage.render("Test",fragment)}.isFailure)
        }
        val sample="https://docs.cloud.google.com/static/text-to-speech/docs/audio/pl-PL-Chirp3-HD-Aoede.wav"
        val text=decode(BridgeGeneratedPage.render("Voice","<audio src=\""+sample+"\"/>"))
        assertTrue(text.contains(sample));assertTrue(text.contains("preload=\"none\""))
    }
    @Test fun readerLanguageModeSurvivesNewInstance(){
        val context=RuntimeEnvironment.getApplication()
        val prefs=context.getSharedPreferences("tv_bridge_tts_v1",android.content.Context.MODE_PRIVATE)
        val previous=prefs.all
        val speech=BridgeTts(context)
        try {
            assertTrue(prefs.edit().clear().putString("last_language","pl")
                .putString("voice_pl","pl-PL-Chirp3-HD-Leda").putInt("rate_pl",110)
                .putBoolean("network_pl",true).commit())
            assertEquals("saved",speech.readingMode())
            assertEquals("pl",speech.localReadingLanguage("en"))
            assertEquals(BridgeTts.Preferences("pl-PL-Chirp3-HD-Leda",110,100,true),speech.preferences("pl"))
            speech.setReadingMode("auto")
            val reopened=BridgeTts(context)
            try {
                assertEquals("auto",reopened.readingMode())
                assertEquals("en",reopened.localReadingLanguage("en"))
                assertEquals("pl",reopened.localReadingLanguage(null))
                reopened.setReadingMode("en")
                assertEquals("en",speech.localReadingLanguage("pl"))
                reopened.setReadingMode("pl")
                assertEquals("pl",speech.localReadingLanguage("en"))
                assertTrue(runCatching{reopened.setReadingMode("invalid")}.isFailure)
            } finally { reopened.close() }
        } finally {
            speech.close()
            val editor=prefs.edit().clear()
            for((key,value) in previous) when(value){
                is String -> editor.putString(key,value)
                is Int -> editor.putInt(key,value)
                is Boolean -> editor.putBoolean(key,value)
                is Long -> editor.putLong(key,value)
                is Float -> editor.putFloat(key,value)
            }
            editor.commit()
        }
    }
    @Test fun chirpVoicesAndMonthBoundary(){
        assertEquals(30,BridgeChirp.voices.toSet().size)
        assertEquals(14,BridgeChirp.female.size)
        assertEquals(16,BridgeChirp.male.size)
        assertEquals("2026-12",BridgeChirp.month(Instant.parse("2027-01-01T07:59:59Z").toEpochMilli()))
        assertEquals("2027-01",BridgeChirp.month(Instant.parse("2027-01-01T08:00:00Z").toEpochMilli()))
    }
    @Test fun budgetIsPersistentAndRefusesOverspendOrCorruption(){
        val context=RuntimeEnvironment.getApplication()
        val file=File(context.noBackupFilesDir,"tv-bridge-chirp-budget-v1.json")
        val backup=File(file.path+".bak")
        val previous=if(file.exists())file.readBytes() else null
        try{
            backup.delete()
            val month=BridgeChirp.month(System.currentTimeMillis())
            file.writeText("""{"version":1,"month":"$month","used":899999}""")
            val c=BridgeChirp(context)
            c.reserve(1)
            assertEquals(900000,BridgeChirp(context).usage().used)
            assertTrue(runCatching{c.reserve(1)}.isFailure)
            file.writeText("corrupt")
            assertTrue(runCatching{c.reserve(1)}.isFailure)
        }finally{
            file.delete();backup.delete()
            previous?.let{file.writeBytes(it)}
        }
    }
}


class BridgeDrawerAutoGateTest {
    @Test fun pendingOfferIsUniqueAndConsumedOnce() {
        val gate = BridgeDrawerAutoGate()
        assertFalse(gate.schedule(null))
        assertTrue(gate.schedule("tab1|page"))
        assertFalse(gate.schedule("tab1|page"))
        assertFalse(gate.schedule("tab2|page"))
        assertTrue(gate.consume("tab1|page", true))
        assertFalse(gate.consume("tab1|page", true))
    }
    @Test fun changedDocumentAndBlockedStateRejectPendingOffer() {
        val gate = BridgeDrawerAutoGate()
        assertTrue(gate.schedule("tab1|page"))
        assertFalse(gate.consume("tab2|page", true))
        assertTrue(gate.schedule("tab2|page"))
        assertFalse(gate.consume("tab2|page", false))
        assertTrue(gate.schedule("tab2|page"))
        assertTrue(gate.cancel())
        assertFalse(gate.cancel())
        assertFalse(gate.consume("tab2|page", true))
        assertTrue(gate.schedule("tab2|page"))
        assertTrue(gate.consume("tab2|page", true))
    }
}


class BridgeOrderedTransferTest {
    @Test fun deniedCancelledAndIntegrityFailuresNeverRetry() = kotlinx.coroutines.runBlocking {
        for (status in listOf(400, 401, 403, 404, 409, 410, 413)) {
            var calls = 0
            val failure = runCatching {
                bridgeTransferRetry { calls++; throw bridgeTransferHttpError(status) }
            }.exceptionOrNull()
            assertEquals(1, calls)
            assertEquals("http_" + status, (failure as BridgeTransferFailure).code)
        }
        assertFalse(bridgeTransferRetryable(BridgeTransferFailure("oversize_chunk")))
        assertFalse(bridgeTransferRetryable(javax.net.ssl.SSLHandshakeException("test")))
        assertFalse(bridgeTransferRetryable(kotlinx.coroutines.CancellationException("test")))
    }

    @Test fun transientFailuresBoundedAndCounted() = kotlinx.coroutines.runBlocking {
        var calls = 0
        var retries = 0
        val result = bridgeTransferRetry(onRetry = { retries++ }) {
            calls++
            if (calls < 3) throw bridgeTransferHttpError(503)
            "ok"
        }
        assertEquals("ok", result)
        assertEquals(3, calls)
        assertEquals(2, retries)
    }

    @Test fun progressDenialStopsBeforeNextWindow() {
        val started = java.util.concurrent.ConcurrentLinkedQueue<Int>()
        val saved = mutableListOf<Int>()
        val outcome = runCatching {
            kotlinx.coroutines.runBlocking {
                bridgeReceiveOrderedChunks(9, 3, fetch = { i -> started.add(i); byteArrayOf(i.toByte()) },
                    consume = { i, _ ->
                        if (i == 2) throw bridgeTransferHttpError(409)
                        saved.add(i + 1)
                    })
            }
        }
        assertTrue(outcome.isFailure)
        assertEquals(listOf(1, 2), saved)
        assertTrue(started.none { it >= 3 })
    }

    @Test fun threeRequestsOverlapButBytesAreConsumedInOrder() = kotlinx.coroutines.runBlocking {
        val started = java.util.concurrent.atomic.AtomicInteger()
        val firstWindow = kotlinx.coroutines.CompletableDeferred<Unit>()
        val consumed = mutableListOf<Int>()
        kotlinx.coroutines.withTimeout(5000) {
            bridgeReceiveOrderedChunks(8, 3, fetch = { index ->
                if (started.incrementAndGet() == 3) firstWindow.complete(Unit)
                if (index < 3) firstWindow.await()
                byteArrayOf(index.toByte())
            }, consume = { index, bytes ->
                assertEquals(index, bytes.single().toInt())
                consumed.add(index)
                assertTrue(started.get() <= ((index / 3 + 1) * 3))
            })
        }
        assertEquals((0..7).toList(), consumed)
        assertEquals(8, started.get())
    }

    @Test fun failedWindowDoesNotStartSubsequentRequests() {
        val started = java.util.concurrent.ConcurrentLinkedQueue<Int>()
        val result = runCatching {
            kotlinx.coroutines.runBlocking {
                bridgeReceiveOrderedChunks(9, 3, fetch = { index ->
                    started.add(index)
                    if (index == 3) error("test fetch failure")
                    byteArrayOf(index.toByte())
                }, consume = { _, _ -> })
            }
        }
        assertTrue(result.isFailure)
        assertTrue(started.containsAll(listOf(0, 1, 2, 3)))
        assertTrue(started.none { it >= 6 })
    }
}


// The original TV Bro player was deliberately restored in update 48.
// Verify the stock remote contract instead of requiring removed custom Sofa UI fields.
@RunWith(RobolectricTestRunner::class)
class BridgeStockPlayerContractTest {
    private val calls = mutableListOf<String>()
    private var shown: VideoModeController.Osd? = null
    private val mode = VideoModeController(object : VideoModeController.Host {
        override fun hideCursor() { calls.add("hideCursor") }
        override fun showCursor() { calls.add("showCursor") }
        override fun togglePlayback() { calls.add("toggle") }
        override fun seekTo(position: Double) { calls.add("seek:$position") }
        override fun seekBy(delta: Double) { calls.add("seekBy:$delta") }
        override fun renderOsd(osd: VideoModeController.Osd?) { shown = osd }
    })

    private fun enter(playing: Boolean = true) {
        mode.setFullscreen(true)
        mode.setMedia(com.phlox.tvwebbrowser.webengine.MediaState(
            playing, 100.0, 1000.0, true, at = android.os.SystemClock.elapsedRealtime()))
    }
    private fun press(code: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        assertTrue(mode.dispatchKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, code, 0)))
        assertTrue(mode.dispatchKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, code, 0)))
    }
    private fun idle(ms: Long) = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        .idleFor(java.time.Duration.ofMillis(ms))

    @Test fun firstOkAfterBarHidesImmediatelyTogglesAndRestoresOsd() {
        enter()
        assertTrue(shown != null)
        idle(3500)
        assertNull(shown)
        press(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("toggle", calls.last())
        assertTrue(shown != null)
    }

    @Test fun rightSeeksAndCursorBackRestoresStockFullscreenControls() {
        enter(playing = false)
        press(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("seek:110.0", calls.last())
        assertEquals(110.0, shown?.seekTarget)
        press(android.view.KeyEvent.KEYCODE_DPAD_UP)
        assertFalse(mode.isActive)
        assertTrue(mode.backCallback.isEnabled)
        assertNull(shown)
        mode.backCallback.handleOnBackPressed()
        assertTrue(mode.isActive)
        assertFalse(mode.backCallback.isEnabled)
        assertEquals("hideCursor", calls.last())
    }
}
