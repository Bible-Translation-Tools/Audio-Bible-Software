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
package org.bibletranslationtools.otter.common.domain.resourcecontainer

import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.domain.audio.OratureAudioFile
import org.wycliffeassociates.resourcecontainer.ResourceContainer
import org.wycliffeassociates.resourcecontainer.entity.Media
import java.io.File
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.audio.AudioFileFormat
import org.bibletranslationtools.otter.common.data.audio.AudioMarker
import org.bibletranslationtools.otter.common.data.audio.BookMarker
import org.bibletranslationtools.otter.common.data.audio.ChapterMarker
import org.bibletranslationtools.otter.common.data.audio.ChunkMarker
import org.bibletranslationtools.otter.common.data.primitives.BOOK_TITLE_SORT
import org.bibletranslationtools.otter.common.data.primitives.CHAPTER_TITLE_SORT
import org.bibletranslationtools.otter.common.data.workbook.Book
import org.bibletranslationtools.otter.common.data.audio.OratureCueType
import org.bibletranslationtools.otter.common.data.audio.VerseMarker
import org.bibletranslationtools.otter.common.domain.resourcecontainer.project.ProjectFilesAccessor
import org.bibletranslationtools.otter.common.api.persistence.IDirectoryProvider
import java.io.InputStream

data class SourceAudio(val file: File, val start: Int, val end: Int)

/**
 * Where a title is read in a chapter's audio, as start and end frames: from its own marker (the
 * book marker for [BOOK_TITLE_SORT], [chapter]'s chapter marker for [CHAPTER_TITLE_SORT]) to the
 * next marker of any kind, or to the end. Null when [markers] has no marker for that title, or
 * the next marker is at the same place: the title was not read, and what follows is not it.
 */
internal fun titleSection(markers: List<AudioMarker>, totalFrames: Int, titleSort: Int, chapter: Int): Pair<Int, Int>? {
    // In reading order: by place, and where places are equal book, chapter, then verses.
    val ordered = markers.sortedWith(compareBy({ it.location }, { it.sort }))
    val index = when (titleSort) {
        BOOK_TITLE_SORT -> ordered.indexOfFirst { it is BookMarker }
        CHAPTER_TITLE_SORT -> ordered.indexOfFirst { it is ChapterMarker && it.chapterNumber == chapter }
        else -> -1
    }
    if (index < 0) return null
    val start = ordered[index].location
    val end = ordered.getOrNull(index + 1)?.location ?: totalFrames
    return if (end > start) start to end else null
}

class SourceAudioAccessor(
    val directoryProvider: IDirectoryProvider,
    val metadata: ResourceMetadata,
    val project: String
) {

    private val logger = LoggerFactory.getLogger(SourceAudioAccessor::class.java)

    private val dir = File(directoryProvider.cacheDirectory, "source").apply { mkdirs() }
    private val cache = mutableMapOf<String, File>()

    fun getChapter(chapter: Int, target: Book? = null): SourceAudio? {
        logger.info("Looking for target audio for chapter: $chapter with book: $project")

        ResourceContainer.load(metadata.path).use { rc ->
            if (rc.media != null) {
                val mediaProject = rc.media!!.projects.find { it.identifier == project }
                val mediaOptions = mutableListOf<Media>()
                mediaProject?.media?.find { it.identifier == "wav" }?.let { mediaOptions.add(it) }
                var media = mediaProject?.media?.find { it.identifier == "mp3" }
                val cue = mediaProject?.media?.find { it.identifier == "cue" }
                if (media != null && cue != null) {
                    mediaOptions.add(media)
                }
                for (media in mediaOptions) {
                    getChapter(media, chapter, rc)?.let { return it }
                }
            }
        }
        logger.info("No source audio found")
        return null
    }

    fun getUserMarkedChapter(chapter: Int, target: Book? = null): SourceAudio? {
        logger.info("Looking for source audio (chunks) for chapter: $chapter with target book: $target")
        return target?.let { target ->
            val accessor = ProjectFilesAccessor(directoryProvider, metadata, target.resourceMetadata, target)
            val dir = accessor.sourceAudioDir
            val file = dir.listFiles()?.find {
                chapterMatches(it, chapter) && validAudioExtension(it)
            }
            file?.let {
                logger.info("Found the source audio file! ${it.path}")
                val oratureAudioFile = OratureAudioFile(it)
                val size = oratureAudioFile.totalFrames
                SourceAudio(it, 0, size)
            }
        }
    }

    private fun getChapter(
        media: Media,
        chapter: Int,
        rc: ResourceContainer
    ): SourceAudio? {
        return if (rc.media != null && media.chapterUrl.isNotEmpty()) {
            val path = media.chapterUrl.replace("{chapter}", chapter.toString())
            if (rc.accessor.fileExists(path)) {
                val file = when (cache.containsKey(path)) {
                    true -> cache[path]!!
                    false -> {
                        val temp = File(dir, File(path).name).apply { createNewFile() }
                        val extension = File(path).extension
                        if (extension == "mp3") {
                            val cueFile = File(temp.absolutePath.replace(".mp3", ".cue"))
                                .apply { createNewFile() }
                            cueFile.deleteOnExit()
                            val cuePath = path.replace(".mp3", ".cue")
                            if (rc.accessor.fileExists(cuePath)) {
                                rc.accessor.getInputStream(cuePath).use { input ->
                                    cueFile.outputStream().use { output ->
                                        input.copyTo(output)
                                    }
                                }
                            }
                        }
                        cache[path] = temp
                        temp.deleteOnExit()
                        rc.accessor.getInputStream(path).use { input ->
                            temp.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                        temp
                    }
                }

                val oratureAudioFile = OratureAudioFile(file)
                val size = oratureAudioFile.totalFrames

                if (size == 0) return null

                SourceAudio(file, 0, size)
            } else {
                null
            }
        } else {
            null
        }
    }

    fun getChunk(chapter: Int, chunk: Int, verse: Int, target: Book?): SourceAudio? {
        val file = getUserMarkedChapter(chapter, target)?.file
        if (file != null) {
            val oratureAudioFile = OratureAudioFile(file)
            val chunks = oratureAudioFile
                .getMarker<ChunkMarker>()
                .sortedBy { it.location }
            val marker = chunks.find { it.chunk == chunk }
            if (marker != null) {
                val markerIndex = chunks.indexOf(marker)
                val nextMarker = if (chunks.lastIndex > markerIndex) chunks[markerIndex + 1] else null
                val start = marker.location
                val end = nextMarker?.location ?: oratureAudioFile.totalFrames

                if (end - start == 0) return null

                return SourceAudio(file, start, end)
            }
        }
        return getVerse(chapter, verse, target)
    }

    /**
     * The source audio of a title of [chapter] ([titleSort] is the title unit's sort), found by its
     * book or chapter marker: first in the audio the user imported for the chapter, then in the
     * source's own. Null when neither has that marker.
     */
    fun getTitle(chapter: Int, titleSort: Int, target: Book?): SourceAudio? =
        sequenceOf({ getUserMarkedChapter(chapter, target) }, { getChapter(chapter, target) })
            .mapNotNull { find -> find()?.file }
            .firstNotNullOfOrNull { file ->
                val audio = OratureAudioFile(file)
                titleSection(audio.getMarkers(), audio.totalFrames, titleSort, chapter)
                    ?.let { (start, end) -> SourceAudio(file, start, end) }
            }

    private fun getVerse(chapter: Int, chunk: Int, target: Book?): SourceAudio? {
        val file = getChapter(chapter, target)?.file
        if (file != null) {
            val oratureAudioFile = OratureAudioFile(file)
            val verses = oratureAudioFile
                .getMarker<VerseMarker>()
                .sortedBy { it.location }
            val marker = verses.find { it.start == chunk }
            if (marker != null) {
                val markerIndex = verses.indexOf(marker)
                val nextMarker = if (verses.lastIndex > markerIndex) verses[markerIndex + 1] else null
                val start = marker.location
                val end = nextMarker?.location ?: oratureAudioFile.totalFrames

                if (end - start == 0) return null

                return SourceAudio(file, start, end)
            }
        }
        return null
    }

    private fun chapterMatches(file: File, chapter: Int): Boolean {
        return file.name.contains(Regex("_c(0*)$chapter\\."))
    }

    private fun validAudioExtension(file: File): Boolean {
        return AudioFileFormat.values().map { it.extension }.contains(file.extension)
    }

    companion object {
        fun hasSourceAudio(
            metadata: ResourceMetadata,
            projectSlug: String
        ): Boolean {
            ResourceContainer.load(metadata.path).use { rc ->
                val mediaTemplatePaths = rc.media?.projects
                    ?.find { it.identifier == projectSlug }
                    ?.media
                    ?.filter { AudioFileFormat.isSupported(it.identifier) }
                    ?.map { it.chapterUrl } ?: return false

                val fileNameRegex = mediaTemplatePaths
                    .map { File(it).nameWithoutExtension.replace("{chapter}", "\\d{1,3}") }
                    .joinToString("|")
                    .let { Regex(it) }


                val pathsInRC = rc.accessor.list(RcConstants.SOURCE_MEDIA_DIR)
                val hasAudioFile = pathsInRC.any {
                    File(it).nameWithoutExtension.matches(fileNameRegex)
                }

                return hasAudioFile
            }
        }
        /**
         * Batch variant: answer hasSourceAudio for MANY project slugs against the SAME resource
         * container by opening it (a zip) and listing its media directory ONCE. Building many project
         * descriptors otherwise re-opens the same source RC once per book, which dominated the
         * home-page load. Slugs not present in the container map to false.
         */
        fun hasSourceAudio(
            metadata: ResourceMetadata,
            projectSlugs: List<String>
        ): Map<String, Boolean> {
            if (projectSlugs.isEmpty()) return emptyMap()
            ResourceContainer.load(metadata.path).use { rc ->
                val pathsInRC = rc.accessor.list(RcConstants.SOURCE_MEDIA_DIR)
                return projectSlugs.distinct().associateWith { slug ->
                    val mediaTemplatePaths = rc.media?.projects
                        ?.find { it.identifier == slug }
                        ?.media
                        ?.filter { AudioFileFormat.isSupported(it.identifier) }
                        ?.map { it.chapterUrl } ?: return@associateWith false

                    val fileNameRegex = mediaTemplatePaths
                        .map { File(it).nameWithoutExtension.replace("{chapter}", "\\d{1,3}") }
                        .joinToString("|")
                        .let { Regex(it) }

                    pathsInRC.any { File(it).nameWithoutExtension.matches(fileNameRegex) }
                }
            }
        }
    }
}
