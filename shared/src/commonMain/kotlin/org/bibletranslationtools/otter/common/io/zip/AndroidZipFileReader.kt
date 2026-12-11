package org.bibletranslationtools.otter.common.io.zip

import org.bibletranslationtools.otter.common.api.io.zip.IFileReader
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import java.util.zip.ZipEntry

/**
 * An Android-compatible implementation of IFileReader that works with ZIP/JAR files.
 * Replaces NioDirectoryFileReader when the source is a compressed archive.
 */
class AndroidZipFileReader(
    private val zipFileSource: File
) : IFileReader {

    // We keep the ZipFile open for the duration of this reader's life.
    // It must be closed by calling .close() when done.
    private val zipFile = ZipFile(zipFileSource)

    override fun bufferedReader(filepath: String): BufferedReader {
        val entry = getEntryOrThrow(filepath)
        return zipFile.getInputStream(entry).reader().buffered()
    }

    override fun stream(filepath: String): InputStream {
        val entry = getEntryOrThrow(filepath)
        return zipFile.getInputStream(entry)
    }

    override fun exists(filepath: String): Boolean {
        // We normalize to ensure we match the internal ZIP path format (forward slashes)
        val normalizedPath = normalizePath(filepath)
        // Check for exact file match or directory match (directories in zips often end in /)
        return zipFile.getEntry(normalizedPath) != null ||
                zipFile.getEntry("$normalizedPath/") != null
    }

    /**
     * The immediate children of [directory], each as a path from the archive root so that it can be
     * passed straight back to [stream], [bufferedReader] or [copyDirectory]. Callers rely on that:
     * they list a directory and then read each result.
     *
     * A subdirectory appears once, as its own path, rather than once per entry beneath it.
     */
    override fun list(directory: String): Sequence<String> {
        val prefix = normalizePath(directory).let { if (it.isEmpty()) "" else "$it/" }

        return zipFile.entries().asSequence()
            .map { normalizePath(it.name) }
            .filter { it.startsWith(prefix) && it != prefix.trimEnd('/') }
            .map { path ->
                // Only the first segment below the prefix, so entries deeper in the tree collapse
                // onto the subdirectory that contains them.
                prefix + path.removePrefix(prefix).substringBefore("/")
            }
            .distinct()
    }

    /**
     * Copies before it returns, as the port says. This used to be `Observable.create { … }`, which
     * did nothing until subscribed, and most callers never subscribed: on Android it silently
     * copied nothing, which is how the bundled ULB import ended up failing with "Missing
     * manifest.yaml" against an empty directory. Returning the list rules that out.
     */
    override fun copyDirectory(
        source: String,
        destinationDirectory: File,
        filter: (String) -> Boolean
    ): List<String> {
        val normalizedSource = normalizePath(source).let { if (it.endsWith("/")) it else "$it/" }
        val copied = mutableListOf<String>()

        for (entry in zipFile.entries()) {
            // Only entries genuinely under `source`. Without this an unrelated entry keeps its
            // full path through removePrefix and gets written into the destination anyway; it is
            // harmless when source is "/" but wrong for the subdirectory copies that
            // ProjectFilesAccessor does (RcConstants.TAKE_DIR and friends).
            if (normalizedSource != "/" && !entry.name.startsWith(normalizedSource)) continue

            val relativePath = entry.name.removePrefix(normalizedSource)
            if (relativePath.isEmpty()) continue // the root folder itself
            if (!filter(relativePath)) continue

            val outFile = File(destinationDirectory, relativePath)
            if (entry.isDirectory) {
                outFile.mkdirs()
            } else {
                outFile.parentFile?.mkdirs()
                zipFile.getInputStream(entry).use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output) }
                }
                copied.add(outFile.absolutePath)
            }
        }

        return copied
    }

    override fun close() {
        zipFile.close()
    }

    private fun getEntryOrThrow(filepath: String): ZipEntry {
        val normalized = normalizePath(filepath)
        return zipFile.getEntry(normalized)
            ?: throw java.io.FileNotFoundException("Entry '$filepath' not found in ${zipFileSource.absolutePath}")
    }

    /**
     * Resolves [path] to the entry name it refers to: separators normalized to the forward slashes
     * zip entries use, empty segments dropped so leading, trailing and doubled slashes carry no
     * meaning, `.` dropped, and `..` removing the segment before it. An empty result is the archive
     * root.
     *
     * `.apps` is an ordinary directory in an archive, so a segment is compared whole rather than by
     * a leading dot.
     *
     * `..` is resolved for parity with the zip file system backing this interface on other
     * platforms, which resolves it: a path that reader accepts must not be missing here. It cannot
     * climb above the root — a leading `..` has nothing to remove and is dropped — so no path can
     * name anything outside the archive.
     */
    private fun normalizePath(path: String): String =
        path.replace("\\", "/")
            .split("/")
            .fold(mutableListOf<String>()) { segments, segment ->
                when {
                    segment.isEmpty() || segment == "." -> segments
                    segment == ".." -> segments.apply { removeLastOrNull() }
                    else -> segments.apply { add(segment) }
                }
            }
            .joinToString("/")
}