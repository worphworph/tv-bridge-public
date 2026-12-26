package com.phlox.tvwebbrowser.activity.main

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.phlox.tvwebbrowser.BridgeHomeLogo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BridgeHomeLogoTest {
    @Test fun transparentPngIsSampledAndResetWithoutDamagingLastValidLogo() {
        val context = RuntimeEnvironment.getApplication()
        BridgeHomeLogo.reset(context)
        try {
            val image = Bitmap.createBitmap(2048, 512, Bitmap.Config.ARGB_8888)
            image.eraseColor(Color.TRANSPARENT)
            image.setPixel(100, 100, Color.WHITE)
            val bytes = ByteArrayOutputStream().use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                it.toByteArray()
            }
            image.recycle()
            assertTrue(BridgeHomeLogo.importPng(context, bytes.inputStream()))
            assertTrue(BridgeHomeLogo.hasCustom(context))
            val loaded = BridgeHomeLogo.open(context)!!.use { BitmapFactory.decodeStream(it) }
            assertEquals(1024, loaded.width)
            assertEquals(256, loaded.height)
            assertEquals(0, Color.alpha(loaded.getPixel(0, 0)))
            loaded.recycle()
            assertFalse(BridgeHomeLogo.importPng(context, "<svg/>".byteInputStream()))
            assertTrue(BridgeHomeLogo.hasCustom(context))
            assertTrue(BridgeHomeLogo.dataUri(context)!!.startsWith("data:image/png;base64,"))
            BridgeHomeLogo.reset(context)
            assertFalse(BridgeHomeLogo.hasCustom(context))
            assertNull(BridgeHomeLogo.open(context))
        } finally { BridgeHomeLogo.reset(context) }
    }
}
