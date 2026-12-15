package org.bibletranslationtools.otter.common.domain.narration

import org.bibletranslationtools.otter.common.data.audio.VerseMarker
import org.bibletranslationtools.otter.common.domain.audio.OratureAudioFile
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class NewVerseActionTest {

    private val frameSizeInBytes = 2

    private fun verses() = mutableListOf(
        VerseNode(false, VerseMarker(1, 1, 0)),
        VerseNode(false, VerseMarker(2, 2, 0))
    )

    private fun scratchAudio(bytes: Int): OratureAudioFile {
        val file = File.createTempFile("new-verse-action-test", ".pcm").apply {
            deleteOnExit()
            writeBytes(ByteArray(bytes))
        }
        return OratureAudioFile(file)
    }

    /** A verse recorded from a standing start begins at the end of what is already on disk. */
    @Test
    fun aVerseStartsAtTheEndOfTheWorkingAudio() {
        val verses = verses()
        val history = NarrationHistory()

        history.execute(NewVerseAction(0, frameSizeInBytes), verses, scratchAudio(bytes = 4096))

        assertEquals(4096, verses[0].firstIndex())
    }

    /**
     * "Next" while recording finalizes a verse and starts the following one with the recording
     * still running, so by the time the new verse is created the file has grown past where the old
     * one ended. The new verse has to start on the byte after the old one all the same: started at
     * the file's length, the audio recorded in between belonged to neither verse. In the field that
     * was 16,384 bytes — 186 ms — cut out of the middle of a continuous reading.
     */
    @Test
    fun aVerseContinuingARecordingStartsWhereThePreviousVerseEnded() {
        val verses = verses()
        val history = NarrationHistory()

        // Verse 1 is recording from the start of the file and is finalized at 8 KB...
        history.execute(NewVerseAction(0, frameSizeInBytes), verses, scratchAudio(bytes = 0))
        val previousVerseEnd = 8191
        history.finalizeVerse(previousVerseEnd, verses)

        // ...and by the time verse 2 is created, another 16 KB has been recorded.
        val grownSince = scratchAudio(bytes = 8192 + 16_384)
        history.execute(
            NewVerseAction(1, frameSizeInBytes, startIndex = previousVerseEnd + 1),
            verses,
            grownSince
        )

        assertEquals(previousVerseEnd, verses[0].lastIndex())
        assertEquals(previousVerseEnd + 1, verses[1].firstIndex())
    }
}
