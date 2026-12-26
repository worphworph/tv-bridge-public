package com.phlox.tvwebbrowser.webengine

import org.junit.Assert.*
import org.junit.Test
import kotlin.concurrent.thread

class BridgeBlockedRequestsTest {
    @Test fun burstHasOnePendingCallbackAndExactCounts() {
        var scheduled = 0
        var cancelled = 0
        val q = BridgeBlockedRequests({ scheduled++ }, { cancelled++ })
        q.attach()
        val token = q.ticket()
        val workers = List(8) { thread { repeat(1000) { q.record(token,"ads.example") } } }
        workers.forEach { it.join() }
        assertEquals(1, scheduled)
        val b = q.drain()!!
        assertEquals(8000,b.count)
        assertEquals(mapOf("ads.example" to 8000),b.hosts)
        assertEquals(1,cancelled)
        assertNull(q.drain())
        q.record(token,"ads.example")
        assertEquals(2,scheduled)
        assertEquals(1,q.drain()!!.count)
    }

    @Test fun hostLimitRemainsExactAcrossBatchesAndNoHostStillCounts() {
        val q = BridgeBlockedRequests({}, {})
        q.attach()
        val token = q.ticket()
        repeat(24) { q.record(token,"host$it.example") }
        assertEquals(24,q.drain()!!.hosts.size)
        repeat(500) { q.record(token,"overflow$it.example") }
        q.record(token,null)
        q.record(token,"host0.example")
        val b = q.drain()!!
        assertEquals(502,b.count)
        assertEquals(500,b.other)
        assertEquals(mapOf("host0.example" to 1),b.hosts)
    }

    @Test fun restoredOwnerKeepsPreviouslyAdmittedHostSlots() {
        val q = BridgeBlockedRequests({}, {})
        q.attach((0 until 24).map { "old$it.example" }.toSet())
        val token = q.ticket()
        repeat(30) { q.record(token,"new$it.example") }
        q.record(token,"old23.example")
        val b = q.drain()!!
        assertEquals(31,b.count)
        assertEquals(30,b.other)
        assertEquals(mapOf("old23.example" to 1),b.hosts)
        q.newDocument()
        q.record(q.ticket(),"new.example")
        assertEquals(mapOf("new.example" to 1),q.drain()!!.hosts)
    }

    @Test fun navigationDetachAndRetirementRejectStaleTokens() {
        val q = BridgeBlockedRequests({}, {})
        q.attach()
        val first = q.ticket()
        q.record(first,"old.example")
        assertEquals(1,q.newDocument()!!.count)
        val second = q.ticket()
        q.record(first,"old.example")
        q.record(second,"new.example")
        assertEquals(mapOf("new.example" to 1),q.detach()!!.hosts)
        q.record(second,"new.example")
        assertNull(q.ticket())
        q.attach()
        val third = q.ticket()
        q.record(second,"old.example")
        q.record(third,"new.example")
        assertEquals(1,q.retire()!!.count)
        q.attach()
        q.record(third,"new.example")
        assertNull(q.ticket())
        assertNull(q.drain())
    }
}
