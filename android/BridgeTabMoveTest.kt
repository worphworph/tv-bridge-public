package com.phlox.tvwebbrowser.browser

import org.junit.Assert.*
import org.junit.Test

class BridgeTabMoveTest {
    private data class Tab(val name: String)

    @Test fun movesDirectlyWithoutWrapAndNeverMutatesInitialOrder() {
        val a=Tab("a"); val b=Tab("b"); val c=Tab("c")
        val actual=listOf(a,b,c)
        val move=BridgeTabMove(actual,b)
        assertEquals(BridgeTabMove.Step(1,0),move.step(-1))
        assertNull(move.step(-1))
        assertEquals(BridgeTabMove.Step(0,1),move.step(1))
        assertEquals(BridgeTabMove.Step(1,2),move.step(1))
        assertNull(move.step(1))
        assertEquals(listOf(a,c,b),move.order())
        assertTrue(move.isCurrent(actual))
        assertEquals(listOf(a,b,c),actual)
    }

    @Test fun externalCloseAddAndReplacementAbortPreview() {
        val a=Tab("a"); val b=Tab("b"); val c=Tab("c")
        val move=BridgeTabMove(listOf(a,b),a)
        move.step(1)
        assertFalse(move.isCurrent(listOf(a)))
        assertFalse(move.isCurrent(listOf(a,b,c)))
        assertFalse(move.isCurrent(listOf(Tab("a"),b))) // same text, different tab
        assertFalse(move.isCurrent(listOf(b,a))) // external reorder
    }

    @Test fun commitValidationRejectsMissingOrDuplicateIdentity() {
        val a=Tab("same"); val b=Tab("same")
        assertTrue(BridgeTabMove.sameMembers(listOf(a,b),listOf(b,a)))
        assertFalse(BridgeTabMove.sameMembers(listOf(a,b),listOf(a,a)))
        assertFalse(BridgeTabMove.sameMembers(listOf(a,b),listOf(a,Tab("same"))))
        assertFalse(BridgeTabMove.sameOrder(listOf(a,b),listOf(b,a)))
    }
}
