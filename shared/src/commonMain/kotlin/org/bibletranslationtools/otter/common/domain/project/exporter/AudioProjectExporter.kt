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

import io.reactivex.Single
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.rx2.rxCompletable
import kotlinx.coroutines.rx2.rxSingle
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
    ): ExportResult = exportRx(outputDirectory, workbook, callback, options).await()

    private fun exportRx(
        outputDirectory: File,
        workbook: Workbook,
        callback: ProjectExporterCallback?,
        options: ExportOptions?
    ): Single<ExportResult> {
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

    private fun exportBookMp3(
        directory: File,
        workbook: Workbook,
        projectFilesAccessor: ProjectFilesAccessor,
        callback: ProjectExporterCallback?,
        options: ExportOptions?
    ): Single<ExportResult> {
        callback?.onNotifyProgress(25.0, messageKey = "exportingTakes")
        val outputProjectDir = directory.resolve(workbook.target.slug).apply { mkdirs() }
        val contributors = projectFilesAccessor.getContributorInfo()
        val license = License.get(workbook.target.resourceMetadata.license)

        return rxSingle(Dispatchers.IO) { workbook.target.chapters() }
            .flattenAsObservable { it }
            .filter { chapterFilter(it, options) }
            .flatMapCompletable { chapter ->
                chapter.audio.getSelectedTake()!!.let {
                    val outputFile = outputProjectDir.resolve("chapter-${chapter.sort}.mp3")
                    val metadata = AudioExporter.ExportMetadata(license, contributors)
                    // Unconfined: each export starts at once and runs on the io dispatcher, in parallel as before.
                    rxCompletable(Dispatchers.Unconfined) { audioExporter.exportMp3(it.file, outputFile, metadata) }
                }
            }
            .toSingle {
                callback?.onNotifyProgress(100.0)
                callback?.onNotifySuccess(workbook.target.toCollection(), outputProjectDir)
                ExportResult.SUCCESS
            }
            .onErrorReturnItem(ExportResult.FAILURE)
            .subscribeOn(Schedulers.io())
    }

    private fun chapterFilter(chapter: Chapter, options: ExportOptions?): Boolean {
        val included = options?.chapters?.contains(chapter.sort) ?: true
        return included && chapter.hasSelectedAudio()
    }
}