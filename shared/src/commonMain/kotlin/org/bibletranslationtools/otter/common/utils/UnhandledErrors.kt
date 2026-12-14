package org.bibletranslationtools.otter.common.utils

/**
 * Where an error goes when nothing is waiting for it: a failed background task nobody awaits, or a
 * failure the caller is not told about.
 *
 * It replaces RxJava's global error hook, which these errors reached through a bare `subscribe()`,
 * and keeps what that hook did. With no [handler], the error is printed and handed to the current
 * thread's uncaught-exception handler, which on desktop is the crash reporter. An app can set a
 * [handler] instead: Android's logs the error and carries on.
 */
object UnhandledErrors {

    /** Receives each reported error in place of the default. If it throws, both errors take the default. */
    @Volatile
    var handler: ((Throwable) -> Unit)? = null

    // Printing to stderr is what RxJavaPlugins.onError did before passing the error on; kept as it was.
    @Suppress("PrintStackTrace")
    fun report(error: Throwable) {
        handler?.let { handle ->
            try {
                handle(error)
                return
            } catch (e: Throwable) {
                e.printStackTrace()
                uncaught(e)
            }
        }
        error.printStackTrace()
        uncaught(error)
    }

    private fun uncaught(error: Throwable) {
        val thread = Thread.currentThread()
        thread.uncaughtExceptionHandler.uncaughtException(thread, error)
    }
}
