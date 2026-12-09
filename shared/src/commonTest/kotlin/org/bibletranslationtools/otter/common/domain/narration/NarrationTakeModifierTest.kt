package org.bibletranslationtools.otter.common.domain.narration

import io.mockk.every
import io.mockk.spyk
import io.reactivex.functions.Consumer
import io.reactivex.plugins.RxJavaPlugins
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bibletranslationtools.otter.common.audio.AudioFile
import org.bibletranslationtools.otter.common.data.audio.AudioMarker
import org.bibletranslationtools.otter.common.data.audio.OratureCueType
import org.bibletranslationtools.otter.common.data.audio.VerseMarker
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.domain.audio.OratureAudioFile
import java.io.File
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [NarrationTakeModifier] is a process-wide object: each test leaves it idle, by modifying no take.
 */
class NarrationTakeModifierTest {

    private val frames = 44_100
    private val previousErrorHandler: Consumer<in Throwable>? = RxJavaPlugins.getErrorHandler()

    @AfterTest
    fun leaveIdle() {
        NarrationTakeModifier.modifyAudioData(null, spyk(source().reader()), emptyList())
        RxJavaPlugins.setErrorHandler(previousErrorHandler)
    }

    private fun source(): AudioFile {
        val wav = File.createTempFile("narration-source", ".wav").apply { deleteOnExit() }
        return OratureAudioFile(wav, 1, 44_100, 16).apply {
            writer().use { it.write(ByteArray(frames * 2)) }
        }
    }

    private fun take(): Take {
        val file = File.createTempFile("narration-take", ".wav").apply { deleteOnExit() }
        source().file.copyTo(file, overwrite = true)
        return Take(file.name, file, 1, MimeType.WAV, LocalDate.now())
    }

    private fun verses(take: Take): List<Int> =
        OratureAudioFile(take.file).getMarker(OratureCueType.VERSE).map { it.location }.sorted()

    private suspend fun awaitVerses(take: Take, expected: List<Int>) {
        withTimeout(10_000) {
            while (runCatching { verses(take) }.getOrNull() != expected) delay(20)
        }
    }

    @Test
    fun `a marker update made during a bounce is written after the bounce`() = runBlocking {
        val take = take()
        val bounceMayStart = CountDownLatch(1)
        val reader = spyk(source().reader())
        every { reader.open() } answers {
            bounceMayStart.await(10, TimeUnit.SECONDS)
            callOriginal()
        }
        val bounced: List<AudioMarker> = listOf(VerseMarker(1, 1, 0))
        val moved: List<AudioMarker> = listOf(VerseMarker(1, 1, 0), VerseMarker(2, 2, 20_000))

        NarrationTakeModifier.modifyAudioData(take, reader, bounced)
        NarrationTakeModifier.modifyMetadata(take, moved)
        delay(500)
        assertEquals(emptyList(), verses(take), "nothing is written while the bounce waits")
        bounceMayStart.countDown()

        // The bounce writes only verse 1; verse 2 is there only if the update ran after it.
        awaitVerses(take, listOf(0, 20_000))
    }

    // Kept: a failed bounce reaches the global Rx handler and never returns to idle, so a marker
    // update made after it waits for the next audio change.
    @Test
    fun `a failed bounce goes to the global handler and leaves marker updates waiting`() = runBlocking {
        val take = take()
        val failure = IllegalStateException("can't read the chapter")
        val reported = CompletableDeferred<Throwable>()
        RxJavaPlugins.setErrorHandler { reported.complete(it) }
        val reader = spyk(source().reader())
        every { reader.open() } throws failure

        NarrationTakeModifier.modifyAudioData(take, reader, listOf(VerseMarker(1, 1, 0)))

        val error = withTimeout(10_000) { reported.await() }
        assertTrue(generateSequence(error) { it.cause }.any { it === failure }, "reported: $error")
        NarrationTakeModifier.modifyMetadata(take, listOf(VerseMarker(1, 1, 0), VerseMarker(2, 2, 20_000)))
        delay(500)
        assertEquals(emptyList(), verses(take))
    }
}
