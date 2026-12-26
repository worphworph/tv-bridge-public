package com.phlox.tvwebbrowser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import android.util.Base64
import java.io.File
import java.io.InputStream

/** App-private, canonical PNG artwork for the built-in home page only. */
object BridgeHomeLogo {
    private const val MAX_INPUT = 10L * 1024 * 1024
    private const val MAX_SOURCE_EDGE = 4096
    private const val MAX_EDGE = 1024
    private const val MAX_OUTPUT = 5L * 1024 * 1024
    private val pngSignature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
    private fun file(context: Context) = AtomicFile(File(context.filesDir, "bridge_home_logo.png"))

    fun hasCustom(context: Context): Boolean = file(context).baseFile.isFile
    @Synchronized fun reset(context: Context) = file(context).delete()

    /** Call on IO. Never retain the SAF grant or alter the selected source file. */
    @Synchronized fun importPng(context: Context, source: InputStream): Boolean {
        val temp = runCatching { File.createTempFile("bridge-home-logo-", ".png", context.cacheDir) }.getOrNull() ?: return false
        try {
            var total = 0L
            temp.outputStream().use { output ->
                val buffer = ByteArray(32768)
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    total += count
                    if (total > MAX_INPUT) return false
                    output.write(buffer, 0, count)
                }
            }
            val signature = ByteArray(8)
            if (temp.inputStream().use { it.read(signature) } != signature.size || !signature.contentEquals(pngSignature)) return false
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.absolutePath, bounds)
            if (bounds.outMimeType != "image/png" || bounds.outWidth !in 1..MAX_SOURCE_EDGE ||
                bounds.outHeight !in 1..MAX_SOURCE_EDGE) return false
            var sample = 1
            while ((maxOf(bounds.outWidth, bounds.outHeight) + sample - 1) / sample > MAX_EDGE) sample *= 2
            val bitmap = BitmapFactory.decodeFile(temp.absolutePath, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }) ?: return false
            try {
                if (bitmap.width !in 1..MAX_EDGE || bitmap.height !in 1..MAX_EDGE) return false
                val target = file(context)
                val out = target.startWrite()
                try {
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) || out.channel.size() > MAX_OUTPUT) {
                        target.failWrite(out)
                        return false
                    }
                    target.finishWrite(out)
                } catch (e: Exception) {
                    target.failWrite(out)
                    return false
                }
                return true
            } finally { bitmap.recycle() }
        } catch (e: Exception) {
            return false
        } finally { temp.delete() }
    }

    @Synchronized fun open(context: Context): InputStream? = runCatching {
        val target = file(context)
        target.openRead().let { input ->
            if (input.channel.size() in 1..MAX_OUTPUT) input else { input.close(); null }
        }
    }.getOrNull()

    /** Only canonical PNG bytes; never a user-supplied URL or script. */
    fun dataUri(context: Context): String? = open(context)?.use {
        "data:image/png;base64," + Base64.encodeToString(it.readBytes(), Base64.NO_WRAP)
    }
}
