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
package org.bibletranslationtools.otter.common.domain.project.exporter

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.audio.AudioFileFormat
import org.bibletranslationtools.otter.common.data.primitives.License
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.domain.audio.AudioExporter
import org.bibletranslationtools.otter.common.domain.audio.WAV_TO_MP3_COMPRESSED_RATE
import org.bibletranslationtools.otter.common.domain.resourcecontainer.project.ProjectFilesAccessor
import org.bibletranslationtools.otter.common.api.persistence.IDirectoryProvider
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

class AudioProjectExporter(
    private val directoryProvider: IDirectoryProvider,
    private val audioExporter: AudioExporter
) : IDirectoryExporter {

    private val logger = LoggerFactory.getLogger(this.javaClass)

    override suspend fun export(
        outputDirectory: File,
        workbook: Workbook,
        callback: ProjectExporterCallback?,
        options: ExportOptions?
    ): ExportResult {
        val projectAccessor = ProjectFilesAccessor(
            directoryProvider,
            workbook.source.resourceMetadata,
            workbook.target.resourceMetadata,
            workbook.target.toCollection()
        )
        logger.info("Exporting project as mp3: ${workbook.target.slug}")
        return exportBookMp3(outputDirectory, workbook, projectAccessor, callback, options)
    }

    override suspend fun estimateExportSize(workbook: Workbook, chapterFilter: List<Int>): Long {
        return workbook.target.chapters()
            .filter { it.sort in chapterFilter }
            .mapNotNull { it.getSelectedTake()?.file }
            .fold(0L) { size, nextFile ->
                when (AudioFileFormat.of(nextFile.extension)) {
                    AudioFileFormat.MP3 -> size + nextFile.length()
                    AudioFileFormat.WAV -> size + nextFile.length() / WAV_TO_MP3_COMPRESSED_RATE
                    else -> size
                }
            }
    }

    private suspend fun exportBookMp3(
        directory: File,
        workbook: Workbook,
        projectFilesAccessor: ProjectFilesAccessor,
        callback: ProjectExporterCallback?,
        options: ExportOptions?
    ): ExportResult {
        callback?.onNotifyProgress(25.0, messageKey = "exportingTakes")
        val outputProjectDir = directory.resolve(workbook.target.slug).apply { mkdirs() }
        val contributors = projectFilesAccessor.getContributorInfo()
        val license = License.get(workbook.target.resourceMetadata.license)

        return withContext(Dispatchers.IO) {
            try {
                // The chapters export at once, in parallel, as they did with flatMapCompletable.
                coroutineScope {
                    workbook.target.chapters()
                        .filter { chapterFilter(it, options) }
                        .map { chapter ->
                            val take = chapter.audio.getSelectedTake()!!
                            val outputFile = outputProjectDir.resolve("chapter-${chapter.sort}.mp3")
                            val metadata = AudioExporter.ExportMetadata(license, contributors)
                            async { audioExporter.exportMp3(take.file, outputFile, metadata) }
                        }
                        .awaitAll()
                }
                callback?.onNotifyProgress(100.0)
                callback?.onNotifySuccess(workbook.target.toCollection(), outputProjectDir)
                ExportResult.SUCCESS
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                ExportResult.FAILURE
            }
        }
    }

    private fun chapterFilter(chapter: Chapter, options: ExportOptions?): Boolean {
        val included = options?.chapters?.contains(chapter.sort) ?: true
        return included && chapter.hasSelectedAudio()
    }
}