package org.bibletranslationtools.otter.common.utils

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** [UnhandledErrors] does what RxJavaPlugins.onError did, so errors nothing waits for end up where they did. */
class UnhandledErrorsTest {

    private val previousHandler = UnhandledErrors.handler
    private val thread = Thread.currentThread()
    private val previousUncaught = thread.uncaughtExceptionHandler
    private val uncaught = mutableListOf<Throwable>()

    init {
        thread.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, e -> uncaught += e }
    }

    @AfterTest
    fun restore() {
        UnhandledErrors.handler = previousHandler
        thread.uncaughtExceptionHandler = previousUncaught
    }

    @Test
    fun `with no handler, an error goes to the thread's uncaught-exception handler`() {
        UnhandledErrors.handler = null
        val error = IllegalStateException("nobody waited")

        UnhandledErrors.report(error)

        assertEquals(listOf<Throwable>(error), uncaught)
    }

    @Test
    fun `a handler receives the error in place of the default`() {
        val handled = mutableListOf<Throwable>()
        UnhandledErrors.handler = { handled += it }
        val error = IllegalStateException("nobody waited")

        UnhandledErrors.report(error)

        assertEquals(listOf<Throwable>(error), handled)
        assertEquals(emptyList(), uncaught)
    }

    @Test
    fun `a handler that throws sends both errors to the default, its own first`() {
        val handlerFailure = RuntimeException("handler broke")
        UnhandledErrors.handler = { throw handlerFailure }
        val error = IllegalStateException("nobody waited")

        UnhandledErrors.report(error)

        assertEquals(listOf<Throwable>(handlerFailure, error), uncaught)
    }
}
