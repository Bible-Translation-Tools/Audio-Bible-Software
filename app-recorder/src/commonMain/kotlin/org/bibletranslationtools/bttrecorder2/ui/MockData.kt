package org.bibletranslationtools.bttrecorder2.ui

import io.reactivex.Single
import kotlinx.coroutines.runBlocking
import org.bibletranslationtools.otter.common.data.primitives.ContainerType
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.workbook.AssociatedAudio
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.Chunk
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import org.bibletranslationtools.otter.common.data.primitives.CheckingStatus
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.workbook.AudioState
import org.bibletranslationtools.otter.common.data.workbook.WorkbookStore
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

object MockData {
    val englishLanguage = Language(
        slug = "eng",
        name = "English",
        anglicizedName = "English",
        direction = "ltr",
        isGateway = true,
        region = "US"
    )

    val spanishLanguage = Language(
        slug = "spa",
        name = "Español",
        anglicizedName = "Spanish",
        direction = "ltr",
        isGateway = true,
        region = "ES"
    )

    fun createMockCollection(slug: String, label: String, language: Language) = Collection(
        sort = 1,
        slug = slug,
        labelKey = label,
        titleKey = label,
        resourceContainer = ResourceMetadata(
            conformsTo = "rc0.2",
            creator = "WA",
            description = "Mock",
            format = "audio/wav",
            identifier = slug,
            issued = LocalDate.now(),
            language = language,
            modified = LocalDate.now(),
            publisher = "WA",
            subject = "Bible",
            type = ContainerType.Bundle,
            title = label,
            version = "1",
            license = "CC BY-SA 4.0",
            path = File("")
        )
    )

    fun createMockWorkbook(id: Int, slug: String, label: String, language: Language) =
        WorkbookDescriptor(
            id = id,
            sourceCollection = createMockCollection(slug, label, language),
            targetCollection = createMockCollection(slug, label, language),
            mode = ProjectMode.TRANSLATION,
            progress = Single.just(0.5),
            hasSourceAudio = true
        )

    fun createMockTake(number: Int, name: String = "Take $number") = Take(
        name = name,
        file = File("mock/path/$name.wav"),
        number = number,
        format = MimeType.WAV!!,
        createdTimestamp = LocalDate.now(),
        id = number
    )

    fun createMockChunk(sort: Int, label: String, hasAudio: Boolean = false): Chunk {
        // A chunk is built by its chapter, so this one comes from a chapter of its own.
        val chapter = mockChapter(
            sort = 1,
            title = "1",
            label = "1",
            chunks = listOf(mockChunkRow(sort, label, if (hasAudio) listOf(createMockTake(1)) else emptyList()))
        )
        return runBlocking { chapter.chunks().single() }
    }

    fun createMockChapter(sort: Int, title: String, label: String, chunkCount: Int = 1) = mockChapter(
        sort = sort,
        title = title,
        label = label,
        chunks = (1..chunkCount).map {
            mockChunkRow(
                it,
                it.toString()
            )
        }
    )

    private val previewStore = PreviewStore()
    private val lastId = AtomicInteger()

    /** A chunk's row, its first take selected; [takes] are what the preview store lists for it. */
    private fun mockChunkRow(sort: Int, label: String, takes: List<Take> = emptyList()): Content {
        val row = Content(
            sort = sort,
            labelKey = label,
            start = sort,
            end = sort,
            selectedTake = takes.firstOrNull()?.let(::selectedRow),
            text = "Mock Text",
            format = "usfm",
            type = ContentType.TEXT,
            draftNumber = 1,
            id = lastId.incrementAndGet()
        )
        previewStore.takes[row.id] = takes
        return row
    }

    /** The stored form of [take], as a content row's selected take. */
    private fun selectedRow(take: Take) = org.bibletranslationtools.otter.common.data.primitives.Take(
        filename = take.name,
        path = take.file,
        number = take.number,
        created = take.createdTimestamp,
        deleted = null,
        played = false,
        checkingStatus = CheckingStatus.UNCHECKED,
        checksum = null,
        markers = emptyList(),
        id = take.id ?: 0
    )

    private fun mockChapter(sort: Int, title: String, label: String, chunks: List<Content>): Chapter {
        val id = lastId.incrementAndGet()
        previewStore.chunks[id] = chunks
        val meta = Content(
            sort = 0, labelKey = "chapter", start = sort, end = sort, text = null, format = null,
            type = ContentType.META, draftNumber = 1, id = lastId.incrementAndGet()
        )
        return Chapter(
            id = id,
            sort = sort,
            title = title,
            label = label,
            audio = AssociatedAudio(meta, AudioState.EMPTY, previewStore),
            resources = emptyList(),
            subtreeResources = emptyList(),
            store = previewStore
        )
    }

    /** The preview chapters' chunk rows and their takes. Every change is refused. */
    private class PreviewStore : WorkbookStore {
        val chunks = mutableMapOf<Int, List<Content>>()
        val takes = mutableMapOf<Int, List<Take>>()

        override suspend fun getTakes(content: Content) = takes[content.id].orEmpty()
        override suspend fun getChunks(chapter: Int) = chunks.getValue(chapter)
        override suspend fun insertTake(content: Content, take: Take): Take = refuse()
        override suspend fun selectTake(content: Content, take: Take?) = refuse()
        override suspend fun updateTake(content: Content, take: Take, deselect: Boolean) = refuse()
        override suspend fun clearChunks(chapter: Int) = refuse()
        override suspend fun addChunks(chapter: Int, chunks: List<Content>) = refuse()

        private fun refuse(): Nothing = throw UnsupportedOperationException("Previews do not save.")
    }

    val mockWorkbooks = listOf(
        createMockWorkbook(1, "gen", "Genesis", englishLanguage),
        createMockWorkbook(2, "exo", "Exodus", englishLanguage),
        createMockWorkbook(3, "lev", "Leviticus", spanishLanguage)
    )
}
