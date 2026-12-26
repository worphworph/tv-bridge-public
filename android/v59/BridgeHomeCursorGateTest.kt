package com.phlox.tvwebbrowser.activity.main
import org.junit.Assert.*
import org.junit.Test
class BridgeHomeCursorGateTest {
    @Test fun homeActivationOnly() {
        val gate=BridgeHomeCursorGate<Any>(); val home=Any(); val other=Any()
        var evaluated=0
        gate.observe(home,"home"){evaluated++;true}
        assertTrue(gate.waiting())
        val token=gate.take(home,"home")!!
        assertFalse(gate.waiting())
        gate.observe(home,"home"){evaluated++;true}
        assertEquals(1,evaluated)
        assertNull(gate.take(home,"home"))
        assertTrue(gate.current(home,"home",token))
        gate.observe(other,"site"){false}
        assertFalse(gate.current(home,"home",token))
        assertNull(gate.take(other,"site"))
        gate.observe(home,"home"){true}
        assertNotNull(gate.take(home,"home"))
        gate.rearmActiveHome()
        assertNotNull(gate.take(home,"home"))
    }
    @Test fun userInputAndNavigationInvalidateDelayedResult() {
        val gate=BridgeHomeCursorGate<Any>(); val tab=Any()
        gate.observe(tab,"home"){true}
        val t=gate.take(tab,"home")!!
        gate.cancel()
        assertFalse(gate.current(tab,"home",t))
        gate.observe(tab,"site"){false}
        gate.observe(tab,"home"){true}
        val t2=gate.take(tab,"home")!!
        gate.observe(tab,"new-home"){true}
        assertFalse(gate.current(tab,"home",t2))
        assertNotNull(gate.take(tab,"new-home"))
    }
}
