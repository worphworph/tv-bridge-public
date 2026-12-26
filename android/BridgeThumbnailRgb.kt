package com.phlox.tvwebbrowser.browser

import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest

/** Tiny private sidecar; only RGB plus exact source/image digests, never a URL or page text. */
internal object BridgeThumbnailRgb {
    const val SIZE = 73
    private const val MAGIC = 0x54564252
    private const val VERSION: Byte = 1
    private const val MAX_IMAGE_BYTES = 4L * 1024L * 1024L // shared encoded thumbnail ceiling

    fun sourceDigest(source: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(source.toByteArray(Charsets.UTF_8))

    fun imageDigest(file: File): ByteArray? = runCatching {
        if (!file.isFile || file.length() !in 1..MAX_IMAGE_BYTES) return null
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        var total = 0L
        file.inputStream().use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_IMAGE_BYTES) return null
                digest.update(buffer, 0, count)
            }
        }
        if (total == 0L) null else digest.digest()
    }.getOrNull()

    fun encode(rgb: Int, sourceHash: ByteArray, imageHash: ByteArray): ByteArray? {
        if (rgb !in 0..0xffffff || sourceHash.size != 32 || imageHash.size != 32) return null
        return ByteBuffer.allocate(SIZE).putInt(MAGIC).put(VERSION).putInt(rgb)
            .put(sourceHash).put(imageHash).array()
    }

    fun decode(bytes: ByteArray, sourceHash: ByteArray, imageHash: ByteArray): Int? {
        if (bytes.size != SIZE || sourceHash.size != 32 || imageHash.size != 32) return null
        val buffer = ByteBuffer.wrap(bytes)
        if (buffer.int != MAGIC || buffer.get() != VERSION) return null
        val rgb = buffer.int
        if (rgb !in 0..0xffffff) return null
        val actualSource = ByteArray(32).also { buffer.get(it) }
        val actualImage = ByteArray(32).also { buffer.get(it) }
        return rgb.takeIf { MessageDigest.isEqual(sourceHash, actualSource) &&
            MessageDigest.isEqual(imageHash, actualImage) }
    }
}
