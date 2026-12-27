package com.phlox.tvwebbrowser.activity.main
import org.junit.Test
import org.junit.Assert.*
class BridgeTermuxProgressPolicyTest {
    private val id="123e4567-e89b-12d3-a456-426614174000"
    @Test fun monotoneProgressAndUntrustedDisplayOnlyEvents() {
        val first=BridgeTermuxProgressPolicy.accept(null,id,"test.apk",100,1000)!!
        assertEquals(10,first.percent)
        assertEquals("termux:$id",first.id)
        assertNull(BridgeTermuxProgressPolicy.accept(first,id,"test.apk",99,1000))
        assertNull(BridgeTermuxProgressPolicy.accept(first,id,"test.apk",1001,1000))
        assertNull(BridgeTermuxProgressPolicy.accept(first,id,"../test.apk",100,1000))
        assertNull(BridgeTermuxProgressPolicy.accept(first,"invalid","test.apk",100,1000))
        assertEquals(50,BridgeTermuxProgressPolicy.accept(first,id,"test.apk",500,1000)!!.percent)
        assertTrue(BridgeTermuxProgressPolicy.accept(null,id,"test.apk",50,0)!!.indeterminate)
    }
}
