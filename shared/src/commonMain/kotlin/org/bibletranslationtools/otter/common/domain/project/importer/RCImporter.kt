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

import io.reactivex.Single
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.domain.resourcecontainer.ImportResult
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceMetadataRepository
import java.io.File
import java.io.InputStream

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
        importRx(file, callback, options).await()
    }

    /** The importer's Rx body, which the chain calls directly. */
    protected abstract fun importRx(
        file: File,
        callback: ProjectImporterCallback?,
        options: ImportOptions?
    ): Single<ImportResult>

    protected fun passToNextImporter(
        file: File,
        callback: ProjectImporterCallback?,
        options: ImportOptions?
    ): Single<ImportResult> {
        return next?.importRx(file, callback, options)
            ?: Single.just(ImportResult.FAILED)
    }

    protected fun importAsStream(filename: String, stream: InputStream): Single<ImportResult> {
        val outFile = directoryProvider.createTempFile(filename, ".zip")

        return Single
            .fromCallable {
                outFile.outputStream().use { ofs ->
                    stream.copyTo(ofs)
                }
            }
            .flatMap {
                importRx(outFile, null, null)
            }
            .doOnError { e ->
                logger.error("Error in import, filename: $filename", e)
            }
            .doFinally {
                stream.close()
                outFile.delete()
            }
            .subscribeOn(Schedulers.io())
    }

    fun setNext(next: RCImporter) {
        this.next = next
    }

    fun getNext() = next
}