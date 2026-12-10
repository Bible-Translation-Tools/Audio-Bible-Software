package org.bibletranslationtools.shared.ui

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Held while an operation that shows progress runs, so that nothing lets the user leave until it
 * finishes: each app's root blocks back, Escape and input outside its dialogs while [isBusy], and the
 * desktop window refuses to close (the original apps showed these operations in modal,
 * non-cancelable progress dialogs). Counted, so operations that overlap or nest each hold it.
 *
 * A Koin `single`, shared by everything in an app: view models hold it around their work, and the
 * root and the desktop window read it.
 */
class BusyLock {
    private val _holds = MutableStateFlow(0)

    /** How many operations hold the lock; busy while above zero. One count, so it never disagrees with itself. */
    val holds: StateFlow<Int> = _holds.asStateFlow()

    /** True while anything holds the lock. */
    val isBusy: Boolean get() = _holds.value > 0

    private val _closeBlockedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Each refused window close, for the app to tell the user why. */
    val closeBlockedEvents: SharedFlow<Unit> = _closeBlockedEvents.asSharedFlow()

    /** Runs [block] holding the lock, releasing it however [block] ends. */
    suspend fun <T> hold(block: suspend () -> T): T {
        acquire()
        try {
            return block()
        } finally {
            release()
        }
    }

    /** Takes a hold; pair each with one [release]. Prefer [hold]. */
    fun acquire() {
        _holds.update { it + 1 }
    }

    /** Gives back a hold taken with [acquire]. An extra release is ignored. */
    fun release() {
        _holds.update { (it - 1).coerceAtLeast(0) }
    }

    /** Reports a window close refused because the lock is held. */
    fun notifyCloseBlocked() {
        _closeBlockedEvents.tryEmit(Unit)
    }
}
