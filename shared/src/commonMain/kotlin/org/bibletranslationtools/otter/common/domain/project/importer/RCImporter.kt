/**
 * Copyright (C) 2020-2024 Wycliffe Associates
 *
 * This file is part of Orature.
 *
 * Orature is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Orature is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Orature.  If not, see <https://www.gnu.org/licenses/>.
 */
package org.bibletranslationtools.otter.common.domain.project.importer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.domain.resourcecontainer.ImportResult
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceMetadataRepository
import java.io.File
import java.io.InputStream
import kotlin.coroutines.cancellation.CancellationException

/**
 * An importer for Resource Container project format.
 */
abstract class RCImporter(
    private val directoryProvider: ITempFileProvider,
    private val resourceMetadataRepository: IResourceMetadataRepository
) : IProjectImporter {
    private var next: RCImporter? = null
    private val logger = LoggerFactory.getLogger(javaClass)

    final override suspend fun import(
        file: File,
        callback: ProjectImporterCallback?,
        options: ImportOptions?
    ): ImportResult = withContext(Dispatchers.IO) {
        importInChain(file, callback, options)
    }

    /** This importer's own step, which the chain calls directly. */
    protected abstract suspend fun importInChain(
        file: File,
        callback: ProjectImporterCallback?,
        options: ImportOptions?
    ): ImportResult

    protected suspend fun passToNextImporter(
        file: File,
        callback: ProjectImporterCallback?,
        options: ImportOptions?
    ): ImportResult {
        return next?.importInChain(file, callback, options)
            ?: ImportResult.FAILED
    }

    protected suspend fun importAsStream(filename: String, stream: InputStream): ImportResult {
        val outFile = directoryProvider.createTempFile(filename, ".zip")

        return withContext(Dispatchers.IO) {
            try {
                outFile.outputStream().use { ofs ->
                    stream.copyTo(ofs)
                }
                importInChain(outFile, null, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logger.error("Error in import, filename: $filename", e)
                throw e
            } finally {
                stream.close()
                outFile.delete()
            }
        }
    }

    fun setNext(next: RCImporter) {
        this.next = next
    }

    fun getNext() = next
}