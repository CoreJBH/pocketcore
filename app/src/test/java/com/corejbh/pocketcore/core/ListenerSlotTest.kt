package com.corejbh.pocketcore.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * Ownership of a listener when two state emissions meet.
 *
 * The race this covers is the one both local servers have: the node's state and
 * the settings both say "the server should be listening", the bind is a port
 * search rather than an instant assignment, and a second start that runs while
 * the first is still inside it used to bind a second socket - leaving the first
 * one listening with nothing holding it, so the port stayed taken and a stop
 * closed the wrong listener.
 *
 * The first test holds the first caller inside its bind with a latch, so the
 * second is certain to arrive while it is there: that is the shape of the bug,
 * and it is the reason the second caller is not allowed to run a bind of its own.
 */
class ListenerSlotTest {

    private class FakeListener(val id: Int) {
        @Volatile var stopped = false
    }

    @Test
    fun `a start that arrives mid-bind is handed the listener being opened`() = runBlocking(Dispatchers.Default) {
        val slot = ListenerSlot<FakeListener> { it.stopped = true }
        val opened = AtomicInteger(0)
        val insideBind = CompletableDeferred<Unit>()
        val finishBind = CompletableDeferred<Unit>()

        val first = async(Dispatchers.Default) {
            slot.open {
                opened.incrementAndGet()
                // The port search, held open until the test says so.
                insideBind.complete(Unit)
                finishBind.await()
                FakeListener(1)
            }
        }
        insideBind.await()

        // The second start arrives while the first is still inside its bind.
        val second = async(Dispatchers.Default) {
            slot.open {
                opened.incrementAndGet()
                FakeListener(2)
            }
        }
        delay(50)
        assertEquals("the second start opened a listener of its own", 1, opened.get())

        finishBind.complete(Unit)
        val one = first.await()
        val other = second.await()
        assertEquals(1, opened.get())
        assertNotNull(one)
        assertSame(one, other)
        assertSame(one, slot.current)
    }

    @Test
    fun `an already open listener is handed back, not replaced`() = runBlocking {
        val slot = ListenerSlot<FakeListener> { it.stopped = true }
        val opened = AtomicInteger(0)
        val one = slot.open { FakeListener(opened.incrementAndGet()) }
        val again = slot.open { FakeListener(opened.incrementAndGet()) }
        assertEquals(1, opened.get())
        assertSame(one, again)
    }

    @Test
    fun `a start that could not open leaves the slot empty for the next one`() = runBlocking {
        val slot = ListenerSlot<FakeListener> { it.stopped = true }
        assertNull(slot.open { null })
        assertNull("a failed start is not recorded as a listener", slot.current)

        val listener = slot.open { FakeListener(1) }
        assertNotNull(listener)
        assertSame(listener, slot.current)
    }

    @Test
    fun `a close frees the slot and closes what it held once`() = runBlocking {
        val slot = ListenerSlot<FakeListener> { it.stopped = true }
        val one = slot.open { FakeListener(1) }!!
        slot.close()
        assertTrue(one.stopped)
        assertNull(slot.current)

        // The next start is a new listener, never the one that was closed.
        val two = slot.open { FakeListener(2) }!!
        assertNotSame(one, two)
        assertEquals(2, two.id)
    }

    @Test
    fun `a close that throws still frees the slot`() = runBlocking {
        val slot = ListenerSlot<FakeListener> { throw IllegalStateException("the socket was already gone") }
        slot.open { FakeListener(1) }
        slot.close()
        assertNull(slot.current)
        assertNotNull(slot.open { FakeListener(2) })
    }
}
