package org.bibletranslationtools.bttrecorder2.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.backhandler.LocalCompatNavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInput
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import org.bibletranslationtools.shared.ui.BusyLock
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/** While the [BusyLock] is held, the screen beneath [BusyGuard] gets no clicks and no back. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
@Suppress("DEPRECATION")
class BusyGuardTest {

    private val lock = BusyLock()

    /** Sends back the way Android's back gesture and desktop's Escape do: through the dispatcher. */
    private class Back : NavigationEventInput() {
        fun press() = dispatchOnBackCompleted()
    }
    private val back = Back()

    @BeforeTest
    fun setUp() {
        startKoin { modules(module { single { lock } }) }
    }

    @AfterTest
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `while busy, clicks and back don't reach the screen beneath`() = runComposeUiTest(testTimeout = 30.seconds) {
        var clicks = 0
        var backs = 0
        setContent {
            val owner = LocalCompatNavigationEventDispatcherOwner.current!!
            androidx.compose.runtime.DisposableEffect(owner) {
                owner.navigationEventDispatcher.addInput(back)
                onDispose { owner.navigationEventDispatcher.removeInput(back) }
            }
            Box {
                BackHandler(enabled = true) { backs++ }
                Button(onClick = { clicks++ }) { Text("beneath") }
                BusyGuard()
            }
        }

        onNodeWithText("beneath").performClick()
        runOnIdle { back.press() }
        waitForIdle()
        assertEquals(1, clicks, "not busy: the click goes through")
        assertEquals(1, backs, "not busy: back goes to the screen")

        lock.acquire()
        waitForIdle()
        onNodeWithText("beneath").performClick()
        runOnIdle { back.press() }
        waitForIdle()
        assertEquals(1, clicks, "busy: the click is taken")
        assertEquals(1, backs, "busy: back does nothing")

        lock.release()
        waitForIdle()
        onNodeWithText("beneath").performClick()
        waitForIdle()
        assertEquals(2, clicks, "free again once the operation ends")
    }
}
