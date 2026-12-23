package org.bibletranslationtools.bttrecorder2.e2e

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import org.bibletranslationtools.bttrecorder2.ui.screens.recorderBackAction
import org.bibletranslationtools.bttrecorder2.ui.viewmodels.RecorderViewModel.RecordingUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/**
 * Back on the recorder page. Leaving deletes the audio recorded so far, and Back used to leave at
 * once, recording or not. The page's Back is shown here on its own, without the page: the page
 * needs a microphone and redraws every frame.
 */
@OptIn(ExperimentalTestApi::class)
class RecorderBackConfirmTest {

    private var left = 0
    private var paused = 0

    private fun ComposeUiTest.pressBackWhile(state: RecordingUiState) {
        setContent {
            val onBack = recorderBackAction(state, onAsk = { paused++ }, onLeave = { left++ })
            Button(onClick = onBack) { Text("Back") }
        }
        onNodeWithText("Back").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.asks() = onAllNodesWithText("Discard recording?").fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `back leaves at once when nothing is being recorded`() = runComposeUiTest(testTimeout = 60.seconds) {
        pressBackWhile(RecordingUiState.Idle)

        assertEquals(false, asks())
        assertEquals(1, left)
    }

    @Test
    fun `back while recording pauses and asks, and Cancel stays on the page`() = runComposeUiTest(testTimeout = 60.seconds) {
        pressBackWhile(RecordingUiState.Recording)
        assertEquals(true, asks())
        assertEquals(1, paused)
        assertEquals(0, left)

        onNodeWithText("Cancel").performClick()
        waitForIdle()

        assertEquals(false, asks())
        assertEquals(0, left)
    }

    @Test
    fun `back while paused asks, and Discard leaves`() = runComposeUiTest(testTimeout = 60.seconds) {
        pressBackWhile(RecordingUiState.Paused)
        assertEquals(true, asks())
        assertEquals(0, left)

        onNodeWithText("Discard").performClick()
        waitForIdle()

        assertEquals(1, left)
    }

    @Test
    fun `back waits while a stopped recording is being saved`() = runComposeUiTest(testTimeout = 60.seconds) {
        pressBackWhile(RecordingUiState.Review)

        assertEquals(false, asks())
        assertEquals(0, left)
    }
}
