package org.bibletranslationtools.bttrecorder2.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.bibletranslationtools.shared.ui.BusyLock
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LaunchHoldingTest {

    private val dispatcher = StandardTestDispatcher()
    private val lock = BusyLock()
    private class Host : ViewModel()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `held from the click until the work ends`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val job = Host().launchHolding(lock) { gate.await() }
        assertTrue(lock.isBusy, "held before the work has even started")

        testScheduler.runCurrent()
        assertTrue(lock.isBusy, "held while the work runs")

        gate.complete(Unit)
        job.join()
        assertFalse(lock.isBusy)
    }

    @Test
    fun `released when the work fails`() = runTest(dispatcher) {
        val job = Host().launchHolding(lock) { error("failed") }
        job.join()
        assertFalse(lock.isBusy)
    }

    @Test
    fun `released when the screen goes before the work starts`() = runTest(dispatcher) {
        val host = Host()
        host.launchHolding(lock) { error("must not run") }
        assertTrue(lock.isBusy)

        host.viewModelScope.cancel()
        testScheduler.runCurrent()
        assertFalse(lock.isBusy)
    }
}
