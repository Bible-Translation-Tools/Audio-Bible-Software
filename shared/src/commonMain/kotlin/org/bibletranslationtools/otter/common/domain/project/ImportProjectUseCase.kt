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
package org.bibletranslationtools.otter.common.domain.project

import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.domain.project.importer.OngoingProjectImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.rx2.rxSingle
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.domain.resourcecontainer.InstalledSourceEditions
import org.bibletranslationtools.otter.common.domain.project.importer.EditionFingerprinter
import org.wycliffeassociates.resourcecontainer.ResourceContainer
import kotlinx.serialization.Serializable

import io.reactivex.Completable
import io.reactivex.Single
import io.reactivex.schedulers.Schedulers
import org.bibletranslationtools.otter.common.api.io.IBundledContentSource
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.domain.project.importer.BurritoImporterFactory
import org.bibletranslationtools.otter.common.domain.project.importer.IProjectImporter
import org.bibletranslationtools.otter.common.domain.project.importer.IProjectImporterFactory
import org.bibletranslationtools.otter.common.domain.project.importer.ImportOptions
import org.bibletranslationtools.otter.common.domain.project.importer.ProjectImporterCallback
import org.bibletranslationtools.otter.common.domain.project.importer.RCImporterFactory
import org.bibletranslationtools.otter.common.domain.project.importer.TsImporterFactory
import org.bibletranslationtools.otter.common.domain.resourcecontainer.ImportException
import org.bibletranslationtools.otter.common.domain.resourcecontainer.ImportResult
import org.bibletranslationtools.otter.common.domain.resourcecontainer.RcConstants
import org.bibletranslationtools.otter.common.domain.resourcecontainer.castOrFindImportException
import org.bibletranslationtools.otter.common.api.persistence.IFileIOFactory
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import java.io.File
import java.lang.IllegalArgumentException

// Packaged resource paths, resolved through IBundledContentSource. They are relative to the
// resources root with no leading prefix; how that root is packaged (today: Compose
// Multiplatform resources, which are not JVM classpath entries) is the adapter's business.
const val SOURCES_JSON_FILE = "files/gl_sources.json"
const val SOURCE_PATH_TEMPLATE = "files/content/%s.zip"
// Build-generated manifest (generateEmbeddedSourcesManifest) of the source names whose zip
// actually got bundled — the wa-catalog manifest is partly stale, so this reflects reality.
const val EMBEDDED_SOURCES_FILE = "files/embedded_gl_sources.json"
const val EMBEDDED_SOURCE_CHECKSUMS_FILE = "files/embedded_gl_source_checksums.json"

class ImportProjectUseCase(
    val burritoFactoryProvider: BurritoImporterFactory,
    val rcFactoryProvider: RCImporterFactory,
    val tsFactoryProvider: TsImporterFactory,
    val rcImporter: OngoingProjectImporter,
    val fileIO: IFileIOFactory,
    val tempFiles: ITempFileProvider,
    private val bundledContent: IBundledContentSource,
    private val glSourceCatalog: GlSourceCatalog,
    private val installedEditions: InstalledSourceEditions,
    private val fingerprinter: EditionFingerprinter,
    private val bundledStamps: BundledSourceStamps,
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    /**
     * Imports [file] with the importer for its format. Failures come back as an [ImportResult],
     * never as an exception.
     */
    suspend fun import(
        file: File,
        callback: ProjectImporterCallback? = null,
        options: ImportOptions? = null
    ): ImportResult = withContext(Dispatchers.IO) {
        importRx(file, callback, options).await()
    }

    private fun importRx(
        file: File,
        callback: ProjectImporterCallback?,
        options: ImportOptions?
    ): Single<ImportResult> {
        return Single
            .fromCallable {
                val format = try {
                    ProjectFormatIdentifier.getProjectFormat(file)
                } catch (e: IllegalArgumentException) {
                    logger.info("No project-format identifier matched $file; treating as unsupported.", e)
                    throw ImportException(ImportResult.UNSUPPORTED_CONTENT)
                }
                getImporter(format)
            }
            .flatMap { importer ->
                // Unconfined: the importer starts on this Rx thread, as it did when it returned a Single.
                rxSingle(Dispatchers.Unconfined) { importer.import(file, callback, options) }
            }
            .onErrorReturn { error ->
                // An importer (or the format/importer selection above) can carry a specific
                // ImportResult via ImportException — surface that rather than a blanket FAILED.
                val carried = error.castOrFindImportException()?.result
                if (carried != null) {
                    logger.warn("Could not import project file: $file (result=$carried)", error)
                    carried
                } else {
                    logger.error(
                        "Failed to import project file: $file. See exception detail below.",
                        error
                    )
                    ImportResult.FAILED
                }
            }
    }

    /** Installs the bundled source for [language]. The import's own result is not checked. */
    suspend fun sideloadSource(language: Language) {
        sideloadSourceRx(language).await()
    }

    private fun sideloadSourceRx(language: Language): Completable {
        return Single
            .fromCallable {
                getEmbeddedSource(language)
            }
            .subscribeOn(Schedulers.io())
            .doOnError {
                logger.error(
                    "Failed to get embedded source file for ${language.slug}",
                    it
                )
            }
            .flatMap { sourceFile ->
                importRx(sourceFile, null, null)
            }
            .doOnSuccess { result ->
                // So RefreshBundledSources doesn't import this same zip again at the next launch.
                if (result == ImportResult.SUCCESS || result == ImportResult.ALREADY_EXISTS) {
                    glSourceCatalog.sources.find { it.languageCode == language.slug }?.name?.let(bundledStamps::markImported)
                }
            }
            .ignoreElement()
    }

    private fun getEmbeddedSource(language: Language): File {
        val resourceName = glSourceCatalog.sources.find { it.languageCode == language.slug }?.name
            ?: throw IllegalArgumentException("No bundled source for ${language.slug}")
        // Through the bundled-content port, not the classloader: the zips are Compose resources.
        val bytes = bundledContent.readBlocking(SOURCE_PATH_TEMPLATE.format(resourceName))
        return File.createTempFile(resourceName, ".zip", tempFiles.tempDirectory)
            .apply { writeBytes(bytes) }
    }

    /**
     * Whether the source edition in [file] is already installed: the same edition, not just some
     * edition of the same source. The file is only parsed when some edition of it is installed.
     */
    fun isAlreadyImported(file: File): Boolean = runBlocking(Dispatchers.IO) {
        val dublinCore = ResourceContainer.load(file, true).use { it.manifest.dublinCore }
        val languageSlug = dublinCore.language.identifier
        if (installedEditions.editionsOf(languageSlug, dublinCore.identifier).isEmpty()) return@runBlocking false
        val fingerprint = fingerprinter.fingerprint(file)
        installedEditions.findSameEdition(languageSlug, dublinCore.identifier, dublinCore.creator, fingerprint) != null
    }

    fun isSourceAudioProject(file: File): Boolean {
        return fileIO.newFileReader(file).use {
            !it.exists(RcConstants.SELECTED_TAKES_FILE) && it.exists(RcConstants.SOURCE_MEDIA_DIR)
        }
    }

    /**
     * Get the corresponding importer based on the project format.
     */
    /**
     * The installed source edition a resource container [file] was made from, or null when [file]
     * isn't a resource container. Not called by either app today; kept for the screens still being
     * ported.
     */
    suspend fun getSourceMetadata(file: File): ResourceMetadata? {
        return when (ProjectFormatIdentifier.getProjectFormat(file)) {
            ProjectFormat.RESOURCE_CONTAINER -> rcImporter.getSourceMetadata(file)
            else -> null
        }
    }

    private fun getImporter(format: ProjectFormat): IProjectImporter {
        val factory: IProjectImporterFactory = when(format) {
            ProjectFormat.BURRITO_WRAPPER,
            ProjectFormat.SCRIPTURE_BURRITO -> burritoFactoryProvider
            ProjectFormat.RESOURCE_CONTAINER -> rcFactoryProvider
            ProjectFormat.TSTUDIO -> tsFactoryProvider
            else -> throw ImportException(ImportResult.UNSUPPORTED_CONTENT)
        }
        return factory.makeImporter()
    }
}

@Serializable
data class ResourceInfoSerializable(val name: String, val languageCode: String, val url: String)