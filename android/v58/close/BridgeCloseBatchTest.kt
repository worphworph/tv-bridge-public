package com.phlox.tvwebbrowser.activity.main
import org.junit.Assert.*
import org.junit.Test

class BridgeCloseBatchTest {
    private class Tab(var url:String, var pinned:Boolean=false, var hidden:Boolean=false)
    private fun plan(tabs:List<Tab>, selected:Tab?) =
        BridgeCloseBatch(tabs,selected,{it.url},{it.url.take(20)},{it.pinned},{it.hidden})
    private fun guard(index:Int,tab:Tab)=BridgeCloseBatch.Guard(index,tab.url.take(20))
    @Test fun duplicateUrlsAreDistinctByReferenceAndOriginalIndex() {
        val a=Tab("same");val b=Tab("same");val c=Tab("third");val d=Tab("fourth")
        val tabs=listOf(a,b,c,d);val p=plan(tabs,b)
        assertNull(p.plan(listOf(guard(1,b),guard(3,d),guard(0,a))))
        val order=p.ordered()
        assertSame(d,order[0].tab);assertSame(a,order[1].tab);assertSame(b,order[2].tab)
        assertTrue(p.matches(tabs,b))
        assertTrue(p.closed(order[0],listOf(a,b,c),b))
        assertTrue(p.closed(order[1],listOf(b,c),b))
        assertTrue(p.closed(order[2],listOf(c),c))
    }
    @Test fun everyGuardMustPassBeforeMutation() {
        val a=Tab("a");val b=Tab("b",pinned=true);val c=Tab("c")
        val tabs=listOf(a,b,c)
        assertEquals("tab_pinned_unpin_first",plan(tabs,a).plan(listOf(guard(0,a),guard(1,b)))?.code)
        assertEquals("duplicate_tab_index",plan(tabs,a).plan(listOf(guard(0,a),guard(0,a)))?.code)
        assertEquals("tab_changed",plan(tabs,a).plan(listOf(guard(0,a),BridgeCloseBatch.Guard(2,"wrong")))?.code)
        assertEquals("tab_not_found",plan(tabs,a).plan(listOf(guard(0,a),BridgeCloseBatch.Guard(9,"wrong")))?.code)
        c.hidden=true
        assertEquals("profile_unavailable",plan(tabs,a).plan(listOf(guard(0,a),guard(2,c)))?.code)
    }
    @Test fun changedOrderIdentityRawUrlOrPinAreRejected() {
        val a=Tab("01234567890123456789old");val b=Tab("b");val c=Tab("c")
        val tabs=listOf(a,b,c);val p=plan(tabs,a)
        assertNull(p.plan(listOf(guard(0,a),guard(2,c))))
        assertFalse(p.matches(listOf(c,b,a),a))
        assertFalse(p.matches(listOf(Tab(a.url),b,c),a))
        a.url="01234567890123456789new"
        assertFalse(p.matches(tabs,a));assertFalse(p.targetUnchanged(p.ordered().last()))
        a.url="01234567890123456789old";c.pinned=true
        assertFalse(p.matches(tabs,a))
        c.pinned=false
        assertFalse(p.matches(tabs,b))
        assertTrue(p.matches(tabs,a))
    }
    @Test fun allTabsCloseCreatesExactlyOneNewHome() {
        val a=Tab("a");val b=Tab("b");val home=Tab("home");val unexpected=Tab("extra")
        val p=plan(listOf(a,b),a)
        assertNull(p.plan(listOf(guard(0,a),guard(1,b))))
        val ordered=p.ordered()
        assertTrue(p.closed(ordered[0],listOf(a),a))
        assertTrue(p.isLast(ordered[1]))
        assertFalse(p.closed(ordered[1],listOf(home,unexpected),home,home))
        assertFalse(p.closed(ordered[1],listOf(home),home,b))
        assertTrue(p.closed(ordered[1],listOf(home),home,home))
    }
    @Test fun unexpectedExtraRemovalNeverVerifies() {
        val a=Tab("a");val b=Tab("b");val c=Tab("c");val p=plan(listOf(a,b,c),a)
        assertNull(p.plan(listOf(guard(1,b),guard(2,c))))
        assertFalse(p.closed(p.ordered()[0],listOf(a),a))
    }
}
