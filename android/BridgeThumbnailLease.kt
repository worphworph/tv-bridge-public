package com.phlox.tvwebbrowser.webengine

import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger

/** One raw renderer. Async native callbacks retain their lease even after coroutine timeout. */
object BridgeThumbnailLease {
    private val owner = AtomicReference<Token?>(null)
    class Token internal constructor() {
        private val holds = AtomicInteger(1)
        fun tryRetain(): Boolean {
            while (true) {
                val n = holds.get()
                if (n <= 0) return false
                if (holds.compareAndSet(n,n+1)) return true
            }
        }
        fun retain() { check(tryRetain()) }
        fun release() {
            val count = holds.decrementAndGet()
            check(count >= 0)
            if (count == 0) owner.compareAndSet(this, null)
        }
    }
    fun tryAcquire(): Token? = Token().let { if (owner.compareAndSet(null,it)) it else null }
}
