package com.phlox.tvwebbrowser.webengine

/** Count requests on their owning document, across WebView I/O threads.
 * The scheduler is called under this object's lock; it must only enqueue/cancel
 * the one owner-thread runnable, never invoke the delivery callback itself. */
class BridgeBlockedRequests(
    private val schedule: () -> Unit,
    private val cancel: () -> Unit,
) {
    data class Batch(val count: Int, val hosts: Map<String, Int>, val other: Int)
    private var epoch = 0L
    private var enabled = false
    private var retired = false
    private var scheduled = false
    private var count = 0
    private var other = 0
    // Retain only the first 24 hosts across flushes, as in the original
    // per-document diagnostics. Never retain a request URL.
    private val hosts = linkedMapOf<String, Int>()

    @Synchronized fun ticket(): Long? = if (enabled && !retired) epoch else null

    @Synchronized fun attach(knownHosts: Set<String> = emptySet()) {
        if (!retired && !enabled) {
            // A newly restored engine can see an already accumulated page;
            // seed its host slots from the owning tab's current diagnostics.
            for (host in knownHosts) {
                if (hosts.size >= 24) break
                if (host.length <= 253) hosts.putIfAbsent(host,0)
            }
            epoch++; enabled = true
        }
    }

    @Synchronized fun record(ticket: Long?, host: String?) {
        if (ticket == null || ticket != epoch || !enabled || retired) return
        count++
        if (host != null && host.length <= 253) {
            if (host in hosts || hosts.size < 24) hosts[host] = (hosts[host] ?: 0) + 1
            else other++
        }
        if (!scheduled) { scheduled = true; schedule() }
    }

    @Synchronized fun drain(): Batch? {
        if (scheduled) { scheduled = false; cancel() }
        if (count == 0) return null
        val result = Batch(count, hosts.filterValues { it > 0 }, other)
        count = 0; other = 0
        hosts.replaceAll { _, _ -> 0 }
        return result
    }

    @Synchronized fun newDocument(): Batch? {
        epoch++
        val previous = drain()
        hosts.clear()
        return previous
    }

    @Synchronized fun detach(): Batch? {
        enabled = false; epoch++
        return drain()
    }

    @Synchronized fun retire(): Batch? {
        retired = true; enabled = false; epoch++
        return drain().also { hosts.clear() }
    }
}
