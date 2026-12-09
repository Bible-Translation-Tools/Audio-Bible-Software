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
package org.bibletranslationtools.otter.common.domain.project.exporter.resourcecontainer

import io.reactivex.Single
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.rx2.rxCompletable
import org.apache.commons.io.FileUtils
import org.bibletranslationtools.otter.common.api.io.zip.IFileWriter
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.data.OratureFileFormat
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.domain.content.FileNamer.Companion.inProgressNarrationPattern
import org.bibletranslationtools.otter.common.domain.content.FileNamer.Companion.takeFilenamePattern
import org.bibletranslationtools.otter.common.domain.project.BackupEditions
import org.bibletranslationtools.otter.common.domain.project.exporter.ExportOptions
import org.bibletranslationtools.otter.common.domain.project.exporter.ExportResult
import org.bibletranslationtools.otter.common.domain.project.exporter.ProjectExporterCallback
import org.bibletranslationtools.otter.common.domain.resourcecontainer.RcConstants
import org.bibletranslationtools.otter.common.api.persistence.IFileIOFactory
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookRepository
import java.io.File
import java.io.FileWriter
import java.lang.Exception
import java.util.regex.Pattern
import java.util.zip.ZipFile

class BackupProjectExporter(
    fileIO: IFileIOFactory,
    tempFiles: ITempFileProvider,
    private val workbookRepository: IWorkbookRepository,
    private val backupEditions: BackupEditions
) : RCProjectExporter(fileIO, tempFiles) {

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
        return Single
            .fromCallable {
                val resourceMetadata = workbook.target.resourceMetadata
                val projectSourceMetadata = workbook.source.linkedResources
                    .firstOrNull { it.identifier == resourceMetadata.identifier }
                    ?: workbook.source.resourceMetadata

                val projectAccessor = workbook.projectFilesAccessor
                if (!projectAccessor.isInitialized()) {
                    return@fromCallable ExportResult.FAILURE
                }
                val contributors = projectAccessor.getContributorInfo()
                val zipFilename = makeExportFilename(workbook, projectSourceMetadata)
                val zipFile = outputDirectory.resolve(zipFilename)

                logger.info("Exporting backup project: ${zipFile.nameWithoutExtension}")

                projectAccessor.initializeResourceContainerInFile(workbook, zipFile)
                setContributorInfo(contributors, zipFile)
                callback?.onNotifyProgress(20.0, messageKey = "exportingTakes")

                fileIO.newFileWriter(zipFile).use { fileWriter: IFileWriter ->
                    projectAccessor.copyTakeFiles(
                        fileWriter,
                        workbook,
                        workbookRepository,
                        isBook = true
                    ) {
                        takesFilter(it, takeFilenamePattern, options)
                    }

                    projectAccessor.copyInProgressNarrationFiles(fileWriter) {
                        takesFilter(it, inProgressNarrationPattern, options)
                    }
                    callback?.onNotifyProgress(70.0, messageKey = "copyingSource")

                    val linkedResource = workbook.source.linkedResources
                        .firstOrNull { it.identifier == resourceMetadata.identifier }

                    val embeddedSource = projectAccessor.copySourceFilesWithRelatedMedia(
                        fileWriter, tempFiles.tempDirectory, linkedResource
                    )
                    writeSourceEditions(fileWriter, workbook, embeddedSource)
                    callback?.onNotifyProgress(99.0)

                    projectAccessor.writeSelectedTakesFile(
                        fileWriter,
                        workbook,
                        isBook = true
                    ) { takeName ->
                        takesFilter(takeName, takeFilenamePattern, options)
                    }
                    projectAccessor.writeChunksFile(fileWriter, options?.chapters)
                    projectAccessor.copyProjectModeFile(fileWriter)
                    // On the io dispatcher and blocking, as when this returned an rxCompletable.
                    rxCompletable(Dispatchers.IO) {
                        projectAccessor.writeTakeCheckingStatus(fileWriter, workbook) { path ->
                            takesFilter(path, takeFilenamePattern, options)
                        }
                    }.blockingAwait()
                }

                val exportedFile = restoreFileExtension(zipFile, OratureFileFormat.ORATURE.extension)
                callback?.onNotifyProgress(100.0)
                callback?.onNotifySuccess(workbook.target.toCollection(), exportedFile)
                return@fromCallable ExportResult.SUCCESS
            }
            .doOnError {
                logger.error("Failed to export in-progress project", it)
            }
            .onErrorReturnItem(ExportResult.FAILURE)
            .subscribeOn(Schedulers.io())
    }

    /**
     * Records which edition the book and each held-back chapter use, and embeds the held-back
     * chapters' editions, so a restore can rebuild them (step 11). A backup is still worth having
     * without it, so a failure here is logged rather than failing the export.
     */
    private fun writeSourceEditions(fileWriter: IFileWriter, workbook: Workbook, embeddedSource: String) {
        runCatching {
            val (record, heldEditions) = runBlocking {
                backupEditions.recordFor(workbook.target.collectionId, embeddedSource)
            } ?: return
            heldEditions.forEach { edition ->
                workbook.projectFilesAccessor.copyEditionWithRelatedMedia(
                    fileWriter, tempFiles.tempDirectory, edition, backupEditions.embeddedFileFor(edition)
                )
            }
            backupEditions.write(fileWriter, record)
        }.onFailure { logger.error("Could not record the source editions of ${workbook.target.slug}", it) }
    }

    override suspend fun estimateExportSize(workbook: Workbook, chapterFilter: List<Int>): Long {
        var size = 0L
        val projectAccessor = workbook.projectFilesAccessor
        val chapterRegex = Regex("""c(\d+)""")
        val takeDir = projectAccessor.projectDir.resolve(RcConstants.TAKE_DIR)
        val chapterDirs = takeDir
            .listFiles()
            ?.filter {
                val chapter = chapterRegex.find(it.name)?.groupValues?.get(1)?.toIntOrNull()
                chapter in chapterFilter && it.isDirectory
            }

        chapterDirs?.forEach {
            size += FileUtils.sizeOfDirectory(it)
        }
        size += FileUtils.sizeOfDirectory(projectAccessor.sourceAudioDir)
        size += estimateSourceSize(workbook)

        return size
    }

    /**
     * Estimates the size of source media included in the export file.
     */
    private fun estimateSourceSize(workbook: Workbook): Long {
        val project = workbook.source.slug
        val sourceFile = workbook.source.resourceMetadata.path
        var size = 0L

        if (sourceFile.isFile) {
            ZipFile(sourceFile).use { zip ->
                // asSequence(), not Enumeration.asIterator(): that is API 33.
                zip.entries()
                    .asSequence()
                    .forEach {
                        if (it.name.contains("${RcConstants.SOURCE_MEDIA_DIR}/${project}")) {
                            size += it.compressedSize
                        }
                    }
            }
        } else {
            sourceFile.walk()
                .filter {
                    it.invariantSeparatorsPath.contains("${RcConstants.SOURCE_MEDIA_DIR}/${project}") && it.isFile
                }
                .forEach {
                    size += it.length()
                }

        }


        return size
    }

    private fun takesFilter(path: String, pattern: Pattern, exportOptions: ExportOptions?): Boolean {
        if (exportOptions == null) {
            return true
        }

        return try {
            pattern
                .matcher(File(path).invariantSeparatorsPath)
                .apply { find() }
                .group(1)
                .toInt() in exportOptions.chapters
        } catch (e: Exception) {
            false
        }
    }
}
