package org.bibletranslationtools.otter.common.device

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Which half of the audio hardware failed (JVM: `AudioErrorType`). */
enum class AudioErrorType {
    PLAYBACK,
    RECORDING
}

/** An output or input device that would not open (JVM: `AudioError`). */
class AudioError(val type: AudioErrorType, val cause: Throwable)

/**
 * Thrown by a sink or source when its device will not open: unplugged, busy, gone stale, or refusing
 * the format. This is the failure the user can act on by choosing another device, so it is the one
 * the connection factories report to [AudioDeviceErrors]. Anything else propagates as before.
 *
 * An [IllegalStateException], which is what the sinks and sources threw for this before, so existing
 * catches still see it.
 */
class AudioDeviceUnavailableException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

/**
 * The app-wide stream of device failures, so an app can tell the user and offer another device
 * rather than play or record nothing in silence (JVM: `AudioConnectionFactory.errorListener()`,
 * which drove `AudioErrorDialog`).
 *
 * Reporting never suspends or blocks: it runs inside the factories' locks. With nobody collecting,
 * reports are dropped.
 */
class AudioDeviceErrors {
    private val _errors = MutableSharedFlow<AudioError>(
        extraBufferCapacity = BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val errors: SharedFlow<AudioError> = _errors.asSharedFlow()

    fun report(type: AudioErrorType, cause: Throwable) {
        _errors.tryEmit(AudioError(type, cause))
    }

    private companion object {
        const val BUFFER = 8
    }
}
