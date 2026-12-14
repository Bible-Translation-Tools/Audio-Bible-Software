package org.bibletranslationtools.otter.common.device

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine
import org.slf4j.LoggerFactory

class JvmAudioSource(
    private val lineProvider: () -> TargetDataLine?
) : AudioSource {

    private var currentLine: TargetDataLine? = null

    // Set once a line has been caught reporting nothing available while holding audio. See [read].
    @Volatile
    private var availableIsUnreliable = false

    override fun open(spec: AudioSpec) {
        val format = AudioFormat(
            spec.sampleRate.toFloat(),
            spec.bitDepth,
            spec.channels,
            true,
            spec.isBigEndian
        )

        // Release the line this source already holds BEFORE asking the device for another one.
        //
        // A capture line is exclusive on Windows: with the previous one still open, the `line.open`
        // below fails with "no line ... available"/"line unavailable", and the line we were holding
        // is orphaned — `currentLine` has been overwritten, so nothing can ever close it again. One
        // missed [close] therefore used to disable the microphone for the rest of the process.
        //
        // That is exactly what the record screen hit: its teardown could lose the race with the
        // ViewModel being cleared, so the mic worker never reached `close()`, and re-entering the
        // screen failed to allocate a line. The teardown is fixed at the source (see
        // `AudioRecorder.releaseAsync`); this makes a re-open self-healing rather than fatal, which
        // is what `open()` replacing the line has to mean anyway.
        releaseCurrentLine()

        val line = try {
            lineProvider()
        } catch (e: Exception) {
            null
        } ?: fallbackLine(format)
            ?: throw AudioDeviceUnavailableException("No TargetDataLine available for format $format")

        try {
            if (line.isOpen) {
                line.close()
            }
            line.open(format)
        } catch (e: Exception) {
            throw AudioDeviceUnavailableException("Unable to open TargetDataLine with format $format", e)
        }

        currentLine = line
        // A different line gets its own verdict.
        availableIsUnreliable = false
    }

    private fun fallbackLine(format: AudioFormat): TargetDataLine? {
        val info = DataLine.Info(TargetDataLine::class.java, format)
        val default = runCatching {
            AudioSystem.getLine(info) as TargetDataLine
        }.getOrNull()
        if (default != null) {
            return default
        }

        return AudioSystem.getMixerInfo()
            .asSequence()
            .mapNotNull { mixerInfo ->
                runCatching {
                    val mixer = AudioSystem.getMixer(mixerInfo)
                    if (!mixer.isLineSupported(info)) {
                        null
                    } else {
                        mixer.getLine(info) as TargetDataLine
                    }
                }.getOrNull()
            }
            .firstOrNull()
    }

    override fun start() {
        currentLine?.start()
    }

    /**
     * Reads [size] bytes as soon as the line has them, by asking the line only for what it already
     * holds.
     *
     * Handing the wait to `TargetDataLine.read` is what made recording feel late. A read that comes up
     * short sleeps there for a quarter of the line's buffer before looking again, and the line is
     * opened at JavaSound's default of 500 ms — so the microphone's audio reached the app in bursts
     * 125 ms apart. Everything fed by it moved eight times a second: the live waveform, the level
     * meter, and the write position a verse boundary is taken from, which put a marker dropped at the
     * end of a word up to 125 ms back inside it.
     *
     * A smaller line buffer would shorten that sleep too, but the buffer is also the only slack
     * between a stalled reader and the device dropping samples, so it stays as it is and the waiting
     * is done here instead, in steps of [POLL_MILLIS].
     */
    override fun read(buffer: ByteArray, offset: Int, size: Int): Int {
        val line = currentLine ?: return 0
        if (availableIsUnreliable) return line.read(buffer, offset, size)

        val giveUpAt = System.nanoTime() + MAX_WAIT_NANOS
        while (line.available() < size) {
            if (System.nanoTime() >= giveUpAt) {
                // Nothing for far longer than a packet takes to arrive. A stopped line returns 0 from
                // the read below at once, which hands control back to a caller that may be trying to
                // stop. A running line that does produce the audio was holding it all along, so its
                // available() cannot be used to pace reads; fall back to blocking in the line.
                val read = line.read(buffer, offset, size)
                if (read > 0) {
                    availableIsUnreliable = true
                    LoggerFactory.getLogger(JvmAudioSource::class.java).warn(
                        "The capture line reported no audio available while holding some; " +
                            "reading it in blocking mode, which delivers audio in bursts"
                    )
                }
                return read
            }
            try {
                Thread.sleep(POLL_MILLIS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return 0
            }
        }
        return line.read(buffer, offset, size)
    }

    override fun stop() {
        currentLine?.stop()
        currentLine?.flush()
    }

    override fun close() {
        releaseCurrentLine()
    }

    /**
     * Gives back the held line, if any, and forgets it.
     *
     * `stop()` before `close()` because a leaked line can still be running, and every step is
     * wrapped: a stale line that throws on the way out must not stop us releasing the reference or
     * acquiring the next one — the reference is the only thing keeping the device claimed.
     */
    private fun releaseCurrentLine() {
        val line = currentLine ?: return
        currentLine = null
        runCatching { line.stop() }
        runCatching { line.flush() }
        runCatching { line.close() }
    }

    private companion object {
        /** How often to look for audio. Well under a packet (11.6 ms at 44.1 kHz), and cheap. */
        const val POLL_MILLIS = 2L

        /**
         * How long to wait for audio before concluding the line is stopped or its available() cannot
         * be trusted. Under the line's 500 ms buffer, so a line that has to fall back loses nothing.
         */
        const val MAX_WAIT_NANOS = 250_000_000L
    }
}
