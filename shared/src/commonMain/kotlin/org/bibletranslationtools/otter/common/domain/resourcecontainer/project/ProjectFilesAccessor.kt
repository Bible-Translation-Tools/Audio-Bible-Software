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
package org.bibletranslationtools.otter.common.domain.resourcecontainer.project

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import io.reactivex.exceptions.OnErrorNotImplementedException
import io.reactivex.plugins.RxJavaPlugins
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.api.io.zip.IFileReader
import org.bibletranslationtools.otter.common.api.io.zip.IFileWriter
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.data.OratureFileFormat
import org.bibletranslationtools.otter.common.domain.resourcecontainer.RcConstants
import org.bibletranslationtools.otter.common.domain.resourcecontainer.projectimportexport.buildManifest
import org.bibletranslationtools.otter.common.api.persistence.IDirectoryProvider
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookRepository
import org.wycliffeassociates.resourcecontainer.ResourceContainer
import org.wycliffeassociates.resourcecontainer.ZipAccessor
import org.wycliffeassociates.resourcecontainer.entity.Project
import java.io.File
import java.io.OutputStream
import kotlin.io.path.createTempDirectory
import kotlin.io.path.outputStream
import org.bibletranslationtools.otter.common.audio.AudioFileFormat
import org.bibletranslationtools.otter.common.audio.AudioMetadataFileFormat
import org.bibletranslationtools.otter.common.data.Chunkification
import org.bibletranslationtools.otter.common.domain.project.InProgressNarrationFileFormat
import org.bibletranslationtools.otter.common.data.primitives.*
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.workbook.Book
import org.bibletranslationtools.otter.common.data.workbook.TakeCheckingState
import org.bibletranslationtools.otter.common.domain.project.TakeCheckingStatusMap
import org.bibletranslationtools.otter.common.data.workbook.*
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.domain.content.FileNamer
import org.bibletranslationtools.otter.common.domain.resourcecontainer.project.usfm.getText
import org.wycliffeassociates.usfmtools.USFMParser
import org.wycliffeassociates.usfmtools.models.markers.CMarker
import org.wycliffeassociates.usfmtools.models.markers.VMarker
import org.bibletranslationtools.otter.common.OTTER_JSON
import org.bibletranslationtools.otter.common.domain.project.TAKE_CHECKING
import org.bibletranslationtools.otter.common.data.CHUNKIFICATION

class ProjectFilesAccessor(
    directoryProvider: IDirectoryProvider,
    private val sourceMetadata: ResourceMetadata,
    private val targetMetadata: ResourceMetadata,
    private val project: Collection
) {

    constructor(
        directoryProvider: IDirectoryProvider,
        sourceMetadata: ResourceMetadata,
        targetMetadata: ResourceMetadata,
        project: Book
    ) : this(directoryProvider, sourceMetadata, targetMetadata, project.toCollection())

    private val log = LoggerFactory.getLogger(ProjectFilesAccessor::class.java)

    val projectDir = directoryProvider.getProjectDirectory(
        sourceMetadata,
        targetMetadata,
        project
    )

    val sourceDir = directoryProvider.getProjectSourceDirectory(
        sourceMetadata,
        targetMetadata,
        project
    )

    val sourceAudioDir = directoryProvider.getProjectSourceAudioDirectory(
        sourceMetadata,
        targetMetadata,
        project.slug
    )

    val audioDir = directoryProvider.getProjectAudioDirectory(
        sourceMetadata,
        targetMetadata,
        project
    )

    /**
     * The chapter's audio directory, created if missing. Blocks to read the book's chapters, which
     * are loaded once per workbook; call it off the main thread.
     */
    fun getChapterAudioDir(workbook: Workbook, chapter: Chapter): File {
        val namer = FileNamer(
            bookSlug = workbook.target.slug,
            languageSlug = workbook.target.language.slug,
            chapterCount = runBlocking { workbook.target.chapters().size.toLong() },
            chapterTitle = chapter.title,
            chapterSort = chapter.sort,
            // The directory is named by chapter only; reading the chunk count would load (and lock)
            // the chapter's chunks for nothing.
            chunkCount = 0,
            contentType = ContentType.TEXT,
            rcSlug = if (workbook.source.language.slug == workbook.target.language.slug) {
                workbook.sourceMetadataSlug
            } else {
                FileNamer.DEFAULT_RC_SLUG
            }
        )
        val formattedChapterName = namer.formatChapterNumber()
        val chapterDir = audioDir.resolve(formattedChapterName).also {
            if (!it.exists()) it.mkdirs()
        }
        return chapterDir
    }

    fun getInProgressNarrationFiles(workbook: Workbook, chapter: Chapter): List<File> {
        val chapterDir = getChapterAudioDir(workbook, chapter)
        val chapterNarrationPath = RcConstants.CHAPTER_NARRATION_FILE.format(chapterDir.name)
        val activeVersesPath = RcConstants.ACTIVE_VERSES_FILE.format(chapterDir.name)

        val chapterNarrationFile = projectDir.resolve(chapterNarrationPath)
        val activeVersesFile = projectDir.resolve(activeVersesPath)

        return listOf(chapterNarrationFile, activeVersesFile)
    }

    fun isInitialized(): Boolean {
        return try {
            ResourceContainer.load(projectDir).close()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun copySourceFiles(
        linkedResource: ResourceMetadata? = null,
        excludeMedia: Boolean = true
    ) {
        val target = sourceDir.resolve(sourceMetadata.path.nameWithoutExtension + ".zip")
        if (!target.exists()) {
            if (excludeMedia) {
                copySourceWithoutMedia(sourceMetadata.path, target)
            } else {
                sourceMetadata.path.copyTo(target)
            }
        }

        // Copy linked resource
        linkedResource?.let {
            val targetRc = sourceDir.resolve(it.path.name)
            if (!targetRc.exists()) {
                it.path.copyTo(targetRc)
            }
        }
    }

    fun copySourceFiles(fileReader: IFileReader) {
        val sourceDirectories = listOf(RcConstants.SOURCE_DIR, RcConstants.SOURCE_AUDIO_DIR)
        for (dir in sourceDirectories) {
            if (!fileReader.exists(dir)) {
                continue
            }
            val sourceFiles: Sequence<String> = fileReader
                .list(dir)
                .filter {
                    val ext = it.substringAfterLast(".")
                    when (dir) {
                        RcConstants.SOURCE_DIR -> OratureFileFormat.isSupported(ext)
                        RcConstants.SOURCE_AUDIO_DIR -> AudioFileFormat.isSupported(ext) || AudioMetadataFileFormat.isSupported(
                            ext
                        )

                        else -> false
                    }
                }

            val outDir = when (dir) {
                RcConstants.SOURCE_DIR -> sourceDir
                RcConstants.SOURCE_AUDIO_DIR -> sourceAudioDir
                else -> continue
            }
            sourceFiles.forEach { path ->
                val inFile = File(path)
                val outFile = outDir.resolve(inFile.name)

                if (!outFile.exists()) {
                    val stream = fileReader.stream(path)
                    stream.use { ifs ->
                        outFile.outputStream().use { ofs ->
                            ifs.copyTo(ofs)
                        }
                    }
                }
            }
        }
    }

    fun copySourceFiles(fileWriter: IFileWriter, linkedResource: ResourceMetadata? = null) {
        if (sourceAudioDir.exists()) {
            sourceAudioDir.listFiles()?.forEach {
                fileWriter.copyFile(it, RcConstants.SOURCE_AUDIO_DIR)
            }
        }

        val sources = mutableListOf(sourceMetadata)
        linkedResource?.let { sources.add(it) }

        sources
            .map { it.path }
            .distinct()
            .forEach {
                fileWriter.copyFile(it, RcConstants.SOURCE_DIR)
            }
    }

    /**
     * Copies the source files of the project containing project-related media only.
     *
     * Each is named `<language>_<identifier>.zip`, as Orature names them, whatever its folder is
     * called on this device (an edition's folder is named after its version).
     *
     * @param fileWriter used to write to the project file.
     * @param tempDir a temporary directory used to dump source file before copying.
     * @param linkedResource the associated resource file to the project's source.
     * @return where the project's own source went in the project file.
     */
    fun copySourceFilesWithRelatedMedia(
        fileWriter: IFileWriter,
        tempDir: File,
        linkedResource: ResourceMetadata? = null
    ): String {
        val sources = listOfNotNull(sourceMetadata, linkedResource)
        /* generate a sub-temp directory to avoid dirty file
            being accidentally reused due to the same name */
        val sourceTempDir = createTempDirectory(tempDir.toPath(), "otter-export").toFile()

        sources
            .distinctBy { it.path }
            .forEach { source ->
                // prepare source before copying into export file.
                val newSource = filterSourceFileToContainProjectRelatedMedia(
                    source.path, sourceTempDir.resolve(embeddedSourceName(source))
                )
                fileWriter.copyFile(newSource, RcConstants.SOURCE_DIR)
            }

        fileWriter.copyDirectory(sourceAudioDir, RcConstants.SOURCE_AUDIO_DIR)
        return "${RcConstants.SOURCE_DIR}/${embeddedSourceName(sourceMetadata)}"
    }

    /**
     * Copies another edition of the project's source, with the project's media only, to
     * [destination] in the project file: an earlier edition a chapter keeps its verses from.
     */
    fun copyEditionWithRelatedMedia(fileWriter: IFileWriter, tempDir: File, edition: ResourceMetadata, destination: String) {
        val editionTempDir = createTempDirectory(tempDir.toPath(), "otter-export").toFile()
        val newSource = filterSourceFileToContainProjectRelatedMedia(
            edition.path, editionTempDir.resolve(destination.substringAfterLast('/'))
        )
        fileWriter.copyFile(newSource, destination.substringBeforeLast('/'))
    }

    private fun embeddedSourceName(source: ResourceMetadata) = "${source.language.slug}_${source.identifier}.zip"

    fun initializeResourceContainerInDir(overwrite: Boolean = true) {
        if (!overwrite) { // if existing container is valid, then use it
            try {
                ResourceContainer.load(projectDir).close()
                return
            } catch (_: Exception) {
                log.info("Unable to load resource container at $projectDir. Creating a new one...")
            }
        }

        ResourceContainer
            .create(projectDir) {
                val projectPath = "./${RcConstants.MEDIA_DIR}"
                manifest = buildManifest(targetMetadata, sourceMetadata, project, projectPath)
                getLicense(sourceMetadata.path)?.let {
                    addFileToContainer(it, RcConstants.LICENSE_FILE)
                    it.delete()
                }
            }
            .use {
                it.write()
            }
    }

    fun initializeResourceContainerInFile(workbook: Workbook, container: File) {
        ResourceContainer
            .create(container) {
                val projectPath = "./${RcConstants.MEDIA_DIR}"
                manifest = buildManifest(targetMetadata, workbook, projectPath)

                getLicense(workbook.source.resourceMetadata.path)?.let {
                    addFileToContainer(it, RcConstants.LICENSE_FILE)
                    it.delete()
                }
            }
            .use {
                it.write()
            }
    }

    fun createSelectedTakesFile() {
        val outFile = projectDir.resolve(RcConstants.SELECTED_TAKES_FILE)
        outFile.createNewFile()
    }

    fun createChunksFile() {
        val outFile = projectDir.resolve(RcConstants.CHUNKS_FILE)
        outFile.createNewFile()
    }

    fun copySelectedTakesFile(fileReader: IFileReader) {
        val outFile = projectDir.resolve(RcConstants.SELECTED_TAKES_FILE)
        if (!outFile.exists()) {
            fileReader.stream(RcConstants.SELECTED_TAKES_FILE).use { ifs ->
                outFile.outputStream().use { ofs ->
                    ifs.copyTo(ofs)
                }
            }
        }
    }

    /**
     * Writes the book's selected.txt on the IO dispatcher; see [writeSelectedTakesFile]. Not called
     * by either app today; kept for the screens still being ported.
     */
    suspend fun updateSelectedTakesFile(workbook: Workbook) {
        withContext(Dispatchers.IO) {
            writeSelectedTakesFile(workbook, true)
        }
    }

    suspend fun writeSelectedTakesFile(workbook: Workbook, isBook: Boolean) {
        val selectedTakes = projectDir.resolve(RcConstants.SELECTED_TAKES_FILE)
        selectedTakes.outputStream().use { stream ->
            writeSelectedTakePaths("Error in updateSelectedMarker", { fetchSelectedTakes(workbook, isBook) }) {
                stream.write("$it\n".toByteArray())
            }
        }
    }

    suspend fun writeSelectedTakesFile(
        fileWriter: IFileWriter,
        workbook: Workbook,
        isBook: Boolean,
        takeFilter: (String) -> Boolean = { true }
    ) {
        fileWriter.bufferedWriter(RcConstants.SELECTED_TAKES_FILE).use { _fileWriter ->
            writeSelectedTakePaths(
                "Error in writeSelectedTakesFile",
                { fetchSelectedTakes(workbook, isBook, filter = takeFilter) }
            ) {
                _fileWriter.appendLine(it)
            }
        }
    }

    /**
     * Writes each selected take's path with [write], in order. Keeps the outcomes of the Rx stream
     * this replaced: a failure to read the takes or to form a path is logged as [errorMessage]. That,
     * or a failed write (not logged), goes to the global Rx error handler, and the call returns
     * normally, leaving what was written so far. As in Rx, any Throwable reading the takes counts as
     * a failure, and so does any but a fatal JVM error forming or writing a path. Once started it
     * runs to the end, as the blocking stream did: cancelled partway, it would leave selected.txt
     * cut short.
     */
    private suspend fun writeSelectedTakePaths(
        errorMessage: String,
        selectedTakes: suspend () -> List<Take>,
        write: (String) -> Unit
    ) {
        val takes = try {
            withContext(NonCancellable) { selectedTakes() }
        } catch (e: Throwable) {
            log.error(errorMessage, e)
            RxJavaPlugins.onError(OnErrorNotImplementedException(e))
            return
        }
        for (take in takes) {
            val path = try {
                relativeTakePath(take)
            } catch (e: Throwable) {
                if (e is VirtualMachineError || e is ThreadDeath || e is LinkageError) throw e
                log.error(errorMessage, e)
                RxJavaPlugins.onError(OnErrorNotImplementedException(e))
                return
            }
            try {
                write(path)
            } catch (e: Throwable) {
                if (e is VirtualMachineError || e is ThreadDeath || e is LinkageError) throw e
                RxJavaPlugins.onError(OnErrorNotImplementedException(e))
                return
            }
        }
    }

    fun writeChunksFile(fileWriter: IFileWriter, chapterFilter: List<Int>? = null) {
        val inFile = projectDir.resolve(RcConstants.CHUNKS_FILE)

        if (inFile.exists() && inFile.length() > 0) {
            val chunks: Chunkification = OTTER_JSON.decodeFromString(CHUNKIFICATION, inFile.readText())
            val filteredChunks = if (chapterFilter != null) {
                chunks.filterKeys { chapter -> chapter in chapterFilter }
            } else {
                chunks
            }
            fileWriter.bufferedWriter(RcConstants.CHUNKS_FILE).use { _fileWriter ->
                _fileWriter.write(OTTER_JSON.encodeToString(CHUNKIFICATION, Chunkification(filteredChunks)))
            }
        } else if (inFile.exists()) {
            fileWriter.bufferedWriter(RcConstants.CHUNKS_FILE).use { _fileWriter ->
                inFile.reader().use { _fileReader ->
                    _fileReader.copyTo(_fileWriter)
                }
            }
        }
    }

    suspend fun writeTakeCheckingStatus(
        fileWriter: IFileWriter,
        workbook: Workbook,
        takeFilter: (String) -> Boolean = { true }
    ) {
        withContext(Dispatchers.IO) {
            val takeCheckingMap: TakeCheckingStatusMap = fetchTakes(workbook)
                .filter { takeFilter(it.name) }
                .associate { take ->
                    val path = relativeTakePath(take)
                    val checking = TakeCheckingState(
                        take.checking.status,
                        take.getSavedChecksum()
                    )
                    Pair(path, checking)
                }
            writeTakeChecking(fileWriter, takeCheckingMap)
        }
    }

    /**
     * A take file staged out of an import, and the folder it was staged under. Its path relative
     * to [root] (`c03/en_ulb_tit_c03_meta_t1.wav`) is the name the import records its selection
     * and checking status under.
     */
    data class StagedTake(val root: File, val file: File)

    /**
     * Copies the take files in [fileReader]'s project into [destination], keeping their folders
     * (`c19/...`). An import copies them to a staging folder first, so that none overwrites a take
     * already in the project (see OngoingProjectImporter).
     *
     * A backup keeps takes in two folders, the app's takes folder and the manifest project's own,
     * and the same take can be in both: older exports wrote a selected chapter take to each. Each
     * folder is staged under its own subfolder of [destination], so no copy overwrites another and
     * both reach the importer. Deciding what a duplicate means is the importer's job.
     */
    fun copyTakeFiles(
        fileReader: IFileReader,
        manifestProject: Project,
        filter: (String) -> Boolean = { true },
        destination: File
    ): List<StagedTake> {
        val audioDirsInRc = listOf(RcConstants.TAKE_DIR, manifestProject.path)
            .filter(fileReader::exists)
            .map { File(it).normalize().path }
            .distinct()
        return audioDirsInRc.withIndex().flatMap { (index, audioDirInRc) ->
            val root = File(destination, index.toString())
            fileReader.copyDirectory(audioDirInRc, root) {
                isAudioFile(it) && filter(it)
            }.map { StagedTake(root, File(it)) }
        }
    }

    suspend fun copyTakeFiles(
        fileWriter: IFileWriter,
        workbook: Workbook,
        workbookRepository: IWorkbookRepository,
        isBook: Boolean,
        filter: (String) -> Boolean = { true }
    ) {
        val selectedChapters = selectedChapterFilePaths(workbook, isBook)
        val deletedTakes = deletedTakeFilePaths(workbook, workbookRepository)
        fileWriter.copyDirectory(audioDir, RcConstants.TAKE_DIR) {
            val normalized = File(it).invariantSeparatorsPath
            !selectedChapters.contains(normalized) && !deletedTakes.contains(normalized)
                    && filter(it)
        }
        fileWriter.copyDirectory(audioDir, RcConstants.MEDIA_DIR) {
            val normalized = File(it).invariantSeparatorsPath
            selectedChapters.contains(normalized) && filter(it)
        }
    }

    fun copyInProgressNarrationFiles(
        fileReader: IFileReader,
        manifestProject: Project
    ): List<String> {
        return listOf(RcConstants.TAKE_DIR, manifestProject.path)
            .filter(fileReader::exists)
            .flatMap { audioDirInRc ->
                val normalized = File(audioDirInRc).normalize().path
                fileReader.copyDirectory(normalized, audioDir) {
                    isInProgressNarrationFile(it)
                }
            }
    }

    fun copyInProgressNarrationFiles(
        fileWriter: IFileWriter,
        filter: (String) -> Boolean = { true }
    ) {
        fileWriter.copyDirectory(audioDir, RcConstants.TAKE_DIR) {
            filter(it)
        }
    }

    fun getContributorInfo(): List<Contributor> {
        return ResourceContainer.load(projectDir).use { rc ->
            rc.manifest.dublinCore.contributor.map { Contributor(it) }
        }
    }

    fun setContributorInfo(contributors: List<Contributor>) {
        ResourceContainer.load(projectDir).use { rc ->
            rc.manifest.dublinCore.contributor = contributors.map { it.toString() }.toMutableList()
            rc.writeManifest()
        }
    }

    fun getChapterContent(
        projectSlug: String,
        chapterNumber: Int,
        showVerseNumber: Boolean = true
    ): List<Content> {
        val chapterContent = arrayListOf<Content>()

        ResourceContainer.load(sourceMetadata.path).use { rc ->
            val projectEntry = rc.manifest.projects.find { it.identifier == projectSlug }
            projectEntry?.let {
                val text = rc.accessor.getReader(it.path.removePrefix("./")).readText()
                val parser = USFMParser(arrayListOf("s5"))
                val doc = parser.parseFromString(text)
                val chapters = doc.getChildMarkers(CMarker::class.java)
                val chap = chapters.find { it.number == chapterNumber }
                chap?.let {
                    it.getChildMarkers(VMarker::class.java).forEachIndexed { idx, vm ->
                        val text = when (showVerseNumber) {
                            true -> "${vm.verseNumber}. ${vm.getText()}"
                            false -> vm.getText()
                        }
                        val content = Content(
                            sort = chapterContent.size,
                            labelKey = ContentLabel.VERSE.value,
                            start = vm.startingVerse,
                            end = vm.endingVerse,
                            text = text,
                            bridged = false,
                            type = ContentType.TEXT,
                            format = "usfm",
                            draftNumber = 0
                        )
                        chapterContent.add(content)

                        // the rest of bridged verses should be marked bridged
                        for (i in vm.startingVerse + 1..vm.endingVerse) {
                            chapterContent.add(
                                Content(
                                    sort = chapterContent.size,
                                    labelKey = ContentLabel.VERSE.value,
                                    start = i,
                                    end = vm.endingVerse,
                                    text = "",
                                    bridged = true,
                                    type = ContentType.TEXT,
                                    format = "usfm",
                                    draftNumber = 0
                                )
                            )
                        }
                    }
                }
            }
        }

        return chapterContent
    }

    fun getChapterText(
        projectSlug: String,
        chapterNumber: Int,
        showVerseNumber: Boolean = true
    ): List<String> {
        val chapterText = arrayListOf<String>()

        ResourceContainer.load(sourceMetadata.path).use { rc ->
            val projectEntry = rc.manifest.projects.find { it.identifier == projectSlug }
            projectEntry?.let {
                val text = rc.accessor.getReader(it.path.removePrefix("./")).readText()
                val parser = USFMParser(arrayListOf("s5"))
                val doc = parser.parseFromString(text)
                val chapters = doc.getChildMarkers(CMarker::class.java)
                val chap = chapters.find { it.number == chapterNumber }
                chap?.let {
                    it.getChildMarkers(VMarker::class.java).forEach {
                        when (showVerseNumber) {
                            true -> chapterText.add("${it.verseNumber}. ${it.getText()}")
                            false -> chapterText.add(it.getText())
                        }
                    }
                }
            }
        }

        return chapterText
    }

    fun getChunkText(
        projectSlug: String,
        chapterNumber: Int,
        startVerse: Int,
        endVerse: Int
    ): List<String> {
        val chunkText = arrayListOf<String>()

        ResourceContainer.load(sourceMetadata.path).use { rc ->
            val projectEntry = rc.manifest.projects.find { it.identifier == projectSlug }
            projectEntry?.let {
                val text = rc.accessor.getReader(it.path.removePrefix("./")).readText()
                val parser = USFMParser(arrayListOf("s5"))
                val doc = parser.parseFromString(text)
                val chapters = doc.getChildMarkers(CMarker::class.java)
                val chap = chapters.find { it.number == chapterNumber }
                chap?.let {
                    for (i in startVerse..endVerse) {
                        val verse =
                            it.getChildMarkers(VMarker::class.java).find { it.startingVerse == i }
                        verse?.let {
                            chunkText.add("${it.verseNumber}. ${it.getText()}")
                        }
                    }
                }
            }
        }

        return chunkText
    }

    private suspend fun fetchTakes(
        workbook: Workbook
    ): List<Take> {
        return workbook.target.chapters()
            .flatMap { chapter ->
                val chunks: List<BookElement> = if (chapter.chunkCount() > 0) {
                    chapter.chunksSuspend()
                } else {
                    emptyList()
                }

                (listOf<BookElement>(chapter) + chunks)
                    .flatMap { content -> content.audio.getAllTakes() }
            }
    }

    private fun writeTakeChecking(
        fileWriter: IFileWriter,
        takeCheckingMap: TakeCheckingStatusMap
    ) {
        fileWriter.bufferedWriter(RcConstants.CHECKING_STATUS_FILE).use { writer ->
            writer.write(OTTER_JSON.encodeToString(TAKE_CHECKING, takeCheckingMap))
        }
    }

    private fun copySourceWithoutMedia(source: File, target: File) {
        if (!OratureFileFormat.isSupported(source.extension)) {
            return
        }

        val targetZip = ZipAccessor(target)
        ResourceContainer.load(source).use {
            val inMap = it.accessor.getInputStreams(".", listOf())
                .filterKeys {
                    File(it).extension !in ignoredSourceMediaExtensions
                }
            val filesToWrite = inMap.mapValues {
                { output: OutputStream ->
                    it.value.copyTo(output)
                    Unit
                }
            }
            try {
                targetZip.write(filesToWrite)
            } catch (e: Exception) {
                log.error("Error while copying source container to derived project.", e)
            }
        }

        // update media manifest
        ResourceContainer.load(target).use { rc ->
            rc.media?.projects = listOf()
            rc.writeMedia()
        }
    }

    /**
     * Returns a new file containing source media of the corresponding project only.
     */
    private fun filterSourceFileToContainProjectRelatedMedia(
        source: File,
        newSourceFile: File
    ): File {
        val newSourceZip = ZipAccessor(newSourceFile)

        ResourceContainer.load(source).use {
            val inMap = it.accessor.getInputStreams(".", listOf())
                .filterKeys { path ->
                    val sourceAudioDir = "${RcConstants.SOURCE_MEDIA_DIR}/"
                    if (path.contains(sourceAudioDir)) {
                        path.substringAfter(sourceAudioDir)
                            .contains("${sourceMetadata.identifier}_${project.slug}")
                    } else {
                        true
                    }
                }
            val filesToWrite = inMap.mapValues {
                { output: OutputStream ->
                    it.value.copyTo(output)
                    Unit
                }
            }
            try {
                newSourceZip.write(filesToWrite)
            } catch (e: Exception) {
                log.error("Error while copying source container to derived project.", e)
            } finally {
                newSourceZip.close()
            }
        }

        // filter media projects that are not related to the current project
        ResourceContainer.load(newSourceFile).use { rc ->
            val singleProjectList = listOfNotNull(
                rc.media?.projects?.find { it.identifier == project.slug }
            )
            rc.media?.projects = singleProjectList
            rc.writeMedia()
        }

        return newSourceFile
    }

    suspend fun selectedChapterFilePaths(workbook: Workbook, isBook: Boolean): Set<String> {
        return fetchSelectedTakes(workbook, isBook, true)
            .mapTo(hashSetOf<String>()) { relativeTakePath(it) }
    }

    private suspend fun fetchSelectedTakes(
        workbook: Workbook,
        isBook: Boolean,
        chaptersOnly: Boolean = false,
        filter: (String) -> Boolean = { true }
    ): List<Take> {
        val chapters = when {
            isBook -> workbook.target.chapters()
            // Work around a quirk that records resource takes to the source tree
            else -> workbook.source.chapters() + workbook.target.chapters()
        }

        val bookElements: List<BookElement> = when {
            chaptersOnly -> chapters
            else -> {
                chapters.flatMap { chapter ->
                    listOf<BookElement>(chapter) + chapter.chunksSuspend()
                }
            }
        }

        return bookElements
            .flatMap { getAudioForCurrentResource(it, isBook) }
            .mapNotNull { audio -> audio.getSelectedTake() }
            .filter {
                filter(it.file.name)
            }
    }

    private suspend fun deletedTakeFilePaths(
        workbook: Workbook,
        workbookRepository: IWorkbookRepository
    ): List<String> {
        val deletedTakes = workbookRepository
            .getSoftDeletedTakes(workbook.source)
            .map { relativeTakePath(it.path) }
        val targetTakes = workbookRepository
            .getSoftDeletedTakes(workbook.target)
            .map { relativeTakePath(it.path) }
        return deletedTakes + targetTakes
    }

    private suspend fun getAudioForCurrentResource(
        bookElement: BookElement,
        isBook: Boolean
    ): List<AssociatedAudio> {
        return when (isBook) {
            true -> listOf(bookElement.audio)
            false -> {
                val resourceGroup = bookElement.resources
                    .firstOrNull { it.metadata.identifier == targetMetadata.identifier }

                resourceGroup?.let { _resourceGroup ->
                    _resourceGroup.resources().flatMap { resource ->
                        listOfNotNull(resource.title.audio, resource.body?.audio)
                    }
                } ?: emptyList()
            }
        }
    }

    private fun relativeTakePath(take: Take): String {
        return relativeTakePath(take.file)
    }

    private fun relativeTakePath(file: File): String {
        val relativeFile = file.relativeToOrSelf(audioDir)
        return relativeFile.invariantSeparatorsPath
    }

    private fun getLicense(sourceContainer: File): File? {
        ResourceContainer.load(sourceContainer).use { rc ->
            if (rc.accessor.fileExists(RcConstants.LICENSE_FILE)) {
                val license = kotlin.io.path.createTempFile(suffix = ".md")

                rc.accessor.getInputStream(RcConstants.LICENSE_FILE).use { input ->
                    // readBytes(), not InputStream.readAllBytes(): that is API 33 and threw
                    // NoSuchMethodError on Android 7 when opening a book.
                    license.outputStream().write(input.readBytes())
                }
                return license.toFile()
            }
        }
        return null
    }

    private fun isAudioFile(file: String) = isAudioFile(File(file))

    private fun isAudioFile(file: File) =
        file.extension.lowercase().let { it == "wav" || it == "mp3" }

    private fun isInProgressNarrationFile(file: String) = isInProgressNarrationFile(File(file))

    private fun isInProgressNarrationFile(file: File) =
        InProgressNarrationFileFormat.isSupported(file.extension)

    fun getChunkFile(): File {
        return projectDir.resolve(RcConstants.CHUNKS_FILE)
    }

    fun copyChunkFile(fileReader: IFileReader) {
        val outFile = projectDir.resolve(RcConstants.CHUNKS_FILE)
        if (!outFile.exists() && fileReader.exists(RcConstants.CHUNKS_FILE)) {
            fileReader.stream(RcConstants.CHUNKS_FILE).use { ifs ->
                outFile.outputStream().use { ofs ->
                    ifs.copyTo(ofs)
                }
            }
        }
    }

    fun getProjectMode(): ProjectMode? {
        val file = projectDir.resolve(RcConstants.PROJECT_MODE_FILE)
        return if (file.exists() && file.length() > 0) {
            val serialized: SerializableProjectMode =
                OTTER_JSON.decodeFromString(SerializableProjectMode.serializer(), file.readText())
            serialized.mode
        } else {
            null
        }
    }

    fun setProjectMode(mode: ProjectMode) {
        val file = projectDir.resolve(RcConstants.PROJECT_MODE_FILE)
        file.writeText(OTTER_JSON.encodeToString(SerializableProjectMode.serializer(), SerializableProjectMode(mode)))
    }

    fun copyProjectModeFile(fileWriter: IFileWriter) {
        val file = projectDir.resolve(RcConstants.PROJECT_MODE_FILE)
        fileWriter.bufferedWriter(RcConstants.PROJECT_MODE_FILE).use { writer ->
            file.bufferedReader().use { reader ->
                reader.copyTo(writer)
            }
        }
    }

    fun copyProjectModeFile(fileReader: IFileReader) {
        val modeFile = projectDir.resolve(RcConstants.PROJECT_MODE_FILE)
        if (fileReader.exists(RcConstants.PROJECT_MODE_FILE)) {
            fileReader.stream(RcConstants.PROJECT_MODE_FILE).use { ifs ->
                modeFile.outputStream().use { ofs ->
                    ifs.copyTo(ofs)
                }
            }
        }
    }

    companion object {
        val ignoredSourceMediaExtensions = listOf("wav", "mp3", "jpg", "jpeg", "png", "cue")

        fun getTakesDirPath(): String {
            return RcConstants.TAKE_DIR
        }
    }
}
