package org.bibletranslationtools.otter.common.domain.narration.teleprompter

import org.bibletranslationtools.otter.common.data.audio.VerseMarker
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.NarrationStateTransition.FINISH_SAVE
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.NarrationStateTransition.NEXT
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.NarrationStateTransition.PAUSE_AUDIO_PLAYBACK
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.NarrationStateTransition.PAUSE_RECORDING
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.NarrationStateTransition.PAUSE_RECORD_AGAIN
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.NarrationStateTransition.PLAY_AUDIO
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.NarrationStateTransition.RECORD
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.NarrationStateTransition.RECORD_AGAIN
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.NarrationStateTransition.RESUME_RECORDING
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.NarrationStateTransition.RESUME_RECORD_AGAIN
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.NarrationStateTransition.START_SAVE
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The teleprompter's states, as a table: after each step, the narration's state and each verse's.
 * It pins what the state machine does today, so a change to how its state is published can be
 * checked against it.
 */
class TeleprompterStateMachineTest {

    private fun machine(verses: Int = 3) = TeleprompterStateMachine((1..verses).map { VerseMarker(it, it, 0) })

    /** One row: the step, the narration's state, and each verse's state. */
    private fun TeleprompterStateMachine.row(step: String): String {
        assertEquals(getNarrationContext(), currentState.value.type, "currentState follows the narration after $step")
        return "$step: ${getNarrationContext()} ${getVerseItemStates().map { it.verseState }}"
    }

    private fun TeleprompterStateMachine.run(vararg steps: Pair<NarrationStateTransition, Int>): List<String> =
        steps.map { (transition, index) ->
            transition(transition, index)
            row("$transition $index")
        }

    @Test
    fun `before anything happens nothing has started`() {
        assertEquals(NarrationStateType.NOT_STARTED, machine().currentState.value.type)
    }

    @Test
    fun `initializing sets each verse from whether it has a recording`() {
        val machine = machine()
        val rows = listOf(listOf(false, false, false), listOf(true, false, false), listOf(true, true, true)).map {
            machine.initialize(it)
            machine.row("initialize $it")
        }

        assertEquals(
            listOf(
                "initialize [false, false, false]: NOT_STARTED [RECORD, RECORD_DISABLED, RECORD_DISABLED]",
                "initialize [true, false, false]: IN_PROGRESS [RECORD_AGAIN, RECORD, RECORD_DISABLED]",
                "initialize [true, true, true]: FINISHED [RECORD_AGAIN, RECORD_AGAIN, RECORD_AGAIN]"
            ).joinToString("\n"),
            rows.joinToString("\n")
        )
    }

    @Test
    fun `recording a chapter verse by verse, with a pause`() {
        val machine = machine()
        machine.initialize(listOf(false, false, false))

        val rows = machine.run(
            RECORD to 0,
            NEXT to 0,
            PAUSE_RECORDING to 1,
            RESUME_RECORDING to 1,
            NEXT to 1,
            PAUSE_RECORDING to 2
        )

        assertEquals(EXPECTED_RECORDING.trimIndent(), rows.joinToString("\n"))
    }

    @Test
    fun `recording a verse again, with a pause, then saving`() {
        val machine = machine()
        machine.initialize(listOf(true, true, true))

        val rows = machine.run(
            RECORD_AGAIN to 1,
            PAUSE_RECORD_AGAIN to 1,
            RESUME_RECORD_AGAIN to 1,
            PAUSE_RECORD_AGAIN to 1,
            START_SAVE to 1,
            FINISH_SAVE to -1
        )

        assertEquals(EXPECTED_RECORD_AGAIN.trimIndent(), rows.joinToString("\n"))
    }

    /**
     * An imported chapter whose title has no audio and every verse after it does. Nothing follows
     * the title to record, so Next can't hand the recording on: the narration screen saves instead,
     * and this is the path it takes. (NEXT here throws RECORDING → IN_PROGRESS after disabling the
     * title row, leaving no row with Pause or Save.)
     */
    @Test
    fun `recording the one unrecorded verse before recorded ones, then saving`() {
        val machine = machine()
        machine.initialize(listOf(false, true, true))

        val rows = machine.run(RECORD to 0, START_SAVE to 0, FINISH_SAVE to -1)

        assertEquals(
            listOf(
                "RECORD 0: RECORDING [RECORD_ACTIVE, RECORD_AGAIN_DISABLED, RECORD_AGAIN_DISABLED]",
                "START_SAVE 0: MODIFYING_AUDIO_FILE [RECORD_AGAIN, RECORD_AGAIN, RECORD_AGAIN]",
                "FINISH_SAVE -1: FINISHED [RECORD_AGAIN, RECORD_AGAIN, RECORD_AGAIN]"
            ).joinToString("\n"),
            rows.joinToString("\n")
        )
    }

    @Test
    fun `playing a verse of a finished chapter`() {
        val machine = machine()
        machine.initialize(listOf(true, true, true))

        val rows = machine.run(PLAY_AUDIO to 0, PAUSE_AUDIO_PLAYBACK to 0)

        assertEquals(EXPECTED_PLAYING.trimIndent(), rows.joinToString("\n"))
    }

    private companion object {
        const val EXPECTED_RECORDING = """
            RECORD 0: RECORDING [RECORD_ACTIVE, RECORD_DISABLED, RECORD_DISABLED]
            NEXT 0: RECORDING [RECORD_AGAIN_DISABLED, RECORD_ACTIVE, RECORD_DISABLED]
            PAUSE_RECORDING 1: RECORDING_PAUSED [RECORD_AGAIN, RECORDING_PAUSED, RECORD_DISABLED]
            RESUME_RECORDING 1: RECORDING [RECORD_AGAIN_DISABLED, RECORD_ACTIVE, RECORD_DISABLED]
            NEXT 1: RECORDING [RECORD_AGAIN_DISABLED, RECORD_AGAIN_DISABLED, RECORD_ACTIVE]
            PAUSE_RECORDING 2: RECORDING_PAUSED [RECORD_AGAIN, RECORD_AGAIN, RECORDING_PAUSED]
            """

        const val EXPECTED_RECORD_AGAIN = """
            RECORD_AGAIN 1: RECORDING_AGAIN [RECORD_AGAIN_DISABLED, RECORD_AGAIN_ACTIVE, RECORD_AGAIN_DISABLED]
            PAUSE_RECORD_AGAIN 1: RECORDING_AGAIN_PAUSED [RECORD_AGAIN_DISABLED, RECORD_AGAIN_PAUSED, RECORD_AGAIN_DISABLED]
            RESUME_RECORD_AGAIN 1: RECORDING_AGAIN [RECORD_AGAIN_DISABLED, RECORD_AGAIN_ACTIVE, RECORD_AGAIN_DISABLED]
            PAUSE_RECORD_AGAIN 1: RECORDING_AGAIN_PAUSED [RECORD_AGAIN_DISABLED, RECORD_AGAIN_PAUSED, RECORD_AGAIN_DISABLED]
            START_SAVE 1: MODIFYING_AUDIO_FILE [RECORD_AGAIN, RECORD_AGAIN, RECORD_AGAIN]
            FINISH_SAVE -1: FINISHED [RECORD_AGAIN, RECORD_AGAIN, RECORD_AGAIN]
            """

        const val EXPECTED_PLAYING = """
            PLAY_AUDIO 0: PLAYING [PLAYING, RECORD_AGAIN_DISABLED, RECORD_AGAIN_DISABLED]
            PAUSE_AUDIO_PLAYBACK 0: FINISHED [RECORD_AGAIN, RECORD_AGAIN, RECORD_AGAIN]
            """
    }
}
