package org.bibletranslationtools.otter.common.io.utils

import io.reactivex.functions.Consumer
import io.reactivex.plugins.RxJavaPlugins
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CopyFileToTest {

    private val previousErrorHandler: Consumer<in Throwable>? = RxJavaPlugins.getErrorHandler()

    @AfterTest
    fun restoreErrorHandler() {
        RxJavaPlugins.setErrorHandler(previousErrorHandler)
    }

    @Test
    fun `copies the file beside its own name under the destination`() {
        val source = Files.createTempDirectory("copy-source").resolve("take.wav").also { Files.write(it, byteArrayOf(1, 2, 3)) }
        val dest = Files.createTempDirectory("copy-dest")

        source.copyFileTo(dest)

        assertEquals(listOf<Byte>(1, 2, 3), Files.readAllBytes(dest.resolve("take.wav")).toList())
    }

    // Kept (a dropped error): a failed copy goes to the global Rx handler and isn't thrown.
    @Test
    fun `a failed copy goes to the global handler and isn't thrown`() {
        val reported = mutableListOf<Throwable>()
        RxJavaPlugins.setErrorHandler { reported.add(it) }
        val source = Files.createTempDirectory("copy-source").resolve("take.wav").also { Files.write(it, byteArrayOf(1)) }
        val dest = Files.createTempDirectory("copy-dest")
        // A non-empty directory where the file would go can't be replaced.
        Files.createDirectories(dest.resolve("take.wav").resolve("inside"))

        source.copyFileTo(dest)

        assertEquals(1, reported.size, "reported: $reported")
        assertTrue(generateSequence(reported.single()) { it.cause }.any { it is DirectoryNotEmptyException }, "reported: $reported")
    }
}
