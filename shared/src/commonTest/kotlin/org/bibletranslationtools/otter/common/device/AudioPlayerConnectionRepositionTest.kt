package org.bibletranslationtools.otter.common.device

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A position that has been set is the position, from the statement after the call that set it.
 *
 * Narration is written against a player that works that way — Orature's was a plain pointer — and
 * leans on it at every verse boundary: finalizing a verse reloads the chapter, pauses, and seeks to
 * the end of the verse, in three consecutive statements, and the waveform is then drawn wherever the
 * player says it is.
 *
 * The connection sets its position when a call is made and moves the worker later, on its control
 * chain. In between, the worker is still where the audio used to be, and that stale position used to
 * find its way back: the pause's block copied it over the position the seek had just set, and the
 * seek's block then read that to find out where to go. The player ended up back where it started —
 * the beginning of the verse just recorded — and the waveform jumped there when the recording was
 * paused.
 */
class AudioPlayerConnectionRepositionTest {

    @Test
    fun aSeekMadeStraightAfterAPauseIsWhereThePlayerEndsUp() = runTest {
        withTransport(takeFrames = TAKE_FRAMES) {
            val connection = loadedConnection()
            connection.seek(VERSE_START)
            awaitCondition("the worker to reach the start of the verse") {
                worker.getLocationInFrames() == VERSE_START.toLong()
            }

            // Narration.finalizeVerse: loadChapterIntoPlayer() — a load and a pause — then seek().
            connection.load(take)
            connection.pause()
            connection.seek(VERSE_END)

            assertEquals(VERSE_END, connection.getLocationInFrames(), "the position, once seek() has returned")
            awaitCondition("the worker to be moved to the end of the verse, not left at its start") {
                worker.getLocationInFrames() == VERSE_END.toLong()
            }
            awaitEvent("Pause")
            assertEquals(
                VERSE_END,
                connection.getLocationInFrames(),
                "the position after the pause that was asked for before the seek has landed"
            )
        }
    }

    @Test
    fun aSeekMadeWhileAudioIsStillPlayingOutIsThePositionStraightAway() = runTest {
        withTransport(takeFrames = TAKE_FRAMES) {
            val connection = connection()
            loadAndPlay(connection)
            awaitWrites(5)

            // Stop and go somewhere else: what starting a re-record does to a chapter that is playing.
            connection.pause()
            connection.seek(VERSE_END)

            // Every read from here on, including the ones made before the pause has landed and the
            // device has stopped playing the audio being left behind.
            val seen = mutableSetOf<Int>()
            awaitCondition("the worker to be moved to the seek target") {
                seen += connection.getLocationInFrames()
                worker.getLocationInFrames() == VERSE_END.toLong() && !worker.isProducing
            }
            seen += connection.getLocationInFrames()

            assertEquals(setOf(VERSE_END), seen, "positions reported between the seek and its landing")
        }
    }

    @Test
    fun theLastOfSeveralSeeksWins() = runTest {
        withTransport(takeFrames = TAKE_FRAMES) {
            val connection = loadedConnection()

            // A scrub: each move of the pointer seeks, faster than the worker can follow.
            for (frame in VERSE_START..VERSE_END step SCRUB_STEP) connection.seek(frame)

            assertEquals(VERSE_END, connection.getLocationInFrames())
            awaitCondition("the worker to reach the last seek's target") {
                worker.getLocationInFrames() == VERSE_END.toLong()
            }
            assertEquals(VERSE_END, connection.getLocationInFrames())
        }
    }

    /**
     * A connection that holds the hardware with [AudioTransportHarness.take] loaded. The Load event
     * is not enough to wait for: the factory marks the connection active a step after emitting it,
     * and a seek made in between is only noted, not sent to the worker.
     */
    private suspend fun AudioTransportHarness.loadedConnection(): AudioPlayerConnection {
        val connection = connection()
        connection.load(take)
        awaitEvent("Load")
        awaitCondition("the connection to hold the hardware") {
            factory.isActiveConnection(AudioTransportHarness.DEFAULT_CONNECTION_ID)
        }
        return connection
    }

    private companion object {
        const val TAKE_FRAMES = AudioTransportHarness.BUFFER_FRAMES * 400
        const val VERSE_START = 50_000
        const val VERSE_END = 200_000
        const val SCRUB_STEP = 10_000
    }
}
