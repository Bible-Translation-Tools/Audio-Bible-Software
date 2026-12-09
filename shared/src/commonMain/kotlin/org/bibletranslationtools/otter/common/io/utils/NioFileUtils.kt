package org.bibletranslationtools.otter.common.io.utils

import io.reactivex.exceptions.OnErrorNotImplementedException
import io.reactivex.plugins.RxJavaPlugins
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.streams.asSequence

/**
 *  Create a Jar:File: URI.
 *  See https://docs.oracle.com/javase/7/docs/technotes/guides/io/fsp/zipfilesystemprovider.html
 */
internal fun File.jarUri() = toURI().run { URI("jar:" + scheme, path, null) }

/** If this file's parent directories don't exist, create them. */
internal fun Path.createParentDirectories() = parent?.let { Files.createDirectories(it) }

/**
 * What [copyDirectoryTo] copied: the destination [paths], and the error that stopped the walk
 * partway, if one did. The files found before it are copied either way.
 */
internal class DirectoryCopy(val paths: List<String>, val walkError: Exception?)

/**
 * Recursively copy a directory, possibly to another [java.nio.file.FileSystem], with per-file filter predicate.
 *
 * Keeps the outcomes of the Rx version this replaced until its callers can handle failures:
 * - A walk that cannot start throws.
 * - A failed copy stops the rest and goes to RxJavaPlugins, as the Rx forEach that copied sent it
 *   there; every path found is still returned.
 * - A walk that fails partway goes to RxJavaPlugins too (unless a copy already failed) and comes
 *   back as [DirectoryCopy.walkError]: readers threw it, because their callers subscribed, and the
 *   zip writer, whose callers never did, did not.
 */
internal fun Path.copyDirectoryTo(dest: Path, filter: (String) -> Boolean): DirectoryCopy {
    val sourceRoot = toAbsolutePath()
    val pairsOfFilesToCopy = mutableListOf<Pair<Path, Path>>()
    val walkError = Files.walk(sourceRoot).use { files ->
        try {
            files.asSequence()
                .filter { Files.isRegularFile(it) }
                .mapNotNull { fromFile ->
                    val relativePath = sourceRoot.relativize(fromFile).toString()
                    if (filter(relativePath)) {
                        val toFile = dest.resolve(relativePath)
                        fromFile to toFile
                    } else null
                }
                .forEach(pairsOfFilesToCopy::add)
            null
        } catch (e: Exception) {
            e
        }
    }

    var copyFailed = false
    try {
        pairsOfFilesToCopy.forEach { (fromFile, toFile) ->
            toFile.createParentDirectories()
            Files.copy(fromFile, toFile, StandardCopyOption.REPLACE_EXISTING)
        }
    } catch (e: Exception) {
        copyFailed = true
        RxJavaPlugins.onError(OnErrorNotImplementedException(e))
    }
    if (walkError != null && !copyFailed) {
        RxJavaPlugins.onError(OnErrorNotImplementedException(walkError))
    }

    return DirectoryCopy(pairsOfFilesToCopy.map { (_, toFile) -> toFile.toString() }, walkError)
}

/**
 * Copy a File, possibly to another [java.nio.file.FileSystem]. Returns the destination path.
 *
 * Keeps the outcome of the Rx forEach that copied: a failed copy goes to RxJavaPlugins, and the
 * destination path is still returned.
 */
internal fun Path.copyFileTo(dest: Path): String {
    val sourceRoot = toAbsolutePath().parent
    val fromFile = this
    val relativePath = sourceRoot.relativize(fromFile).toString()
    val toFile = dest.resolve(relativePath)
    toFile.createParentDirectories()
    try {
        toFile.createParentDirectories()
        Files.copy(fromFile, toFile, StandardCopyOption.REPLACE_EXISTING)
    } catch (e: Throwable) {
        // As Rx did, a fatal JVM error still propagates.
        if (e is VirtualMachineError || e is ThreadDeath || e is LinkageError) throw e
        RxJavaPlugins.onError(OnErrorNotImplementedException(e))
    }
    return toFile.toString()
}
