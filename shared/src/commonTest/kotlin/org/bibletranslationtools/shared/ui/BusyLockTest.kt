package org.bibletranslationtools.shared.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BusyLockTest {

    @Test
    fun `busy only while something holds it`() = runTest {
        val lock = BusyLock()
        assertFalse(lock.isBusy)

        val result = lock.hold {
            assertTrue(lock.isBusy)
            42
        }

        assertEquals(42, result)
        assertFalse(lock.isBusy)
    }

    @Test
    fun `overlapping holds keep it busy until the last one ends`() = runTest {
        val lock = BusyLock()
        val firstGate = CompletableDeferred<Unit>()
        val secondGate = CompletableDeferred<Unit>()
        val first = async { lock.hold { firstGate.await() } }
        val second = async { lock.hold { secondGate.await() } }
        yield()
        assertTrue(lock.isBusy)

        firstGate.complete(Unit)
        first.await()
        assertTrue(lock.isBusy, "the second operation still runs")

        secondGate.complete(Unit)
        second.await()
        assertFalse(lock.isBusy)
    }

    @Test
    fun `a failing operation releases it`() = runTest {
        val lock = BusyLock()

        assertFailsWith<IllegalStateException> { lock.hold { error("failed") } }

        assertFalse(lock.isBusy)
    }

    @Test
    fun `an extra release does not go below zero`() {
        val lock = BusyLock()
        lock.release()
        lock.acquire()
        assertTrue(lock.isBusy)
        lock.release()
        assertFalse(lock.isBusy)
    }
}
