package org.bibletranslationtools.bttrecorder2.ui

import io.reactivex.Single
import org.bibletranslationtools.otter.common.data.primitives.ContainerType
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.workbook.AssociatedAudio
import org.bibletranslationtools.otter.common.data.workbook.AudioState
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.ChapterId
import org.bibletranslationtools.otter.common.data.workbook.ChapterLayout
import org.bibletranslationtools.otter.common.data.workbook.Chunk
import org.bibletranslationtools.otter.common.data.workbook.ChunkId
import org.bibletranslationtools.otter.common.data.workbook.DraftId
import org.bibletranslationtools.otter.common.data.workbook.ElementId
import org.bibletranslationtools.otter.common.data.workbook.RechunkReceipt
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.data.workbook.TakeCheckingState
import org.bibletranslationtools.otter.common.data.workbook.TakeId
import org.bibletranslationtools.otter.common.data.workbook.TextItem
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import org.bibletranslationtools.otter.common.data.workbook.WorkbookStore
import org.bibletranslationtools.otter.common.data.workbook.WorkbookWriter
import java.io.File
import java.time.LocalDate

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
        id = TakeId(number)
    )

    fun createMockAssociatedAudio(takesList: List<Take> = emptyList()): AssociatedAudio {
        return AssociatedAudio(ChunkId(0), AudioState(takesList, takesList.firstOrNull()?.id), PreviewStore, previewWriter)
    }

    fun createMockChunk(sort: Int, label: String, hasAudio: Boolean = false) = Chunk(
        sort = sort,
        label = label,
        audio = createMockAssociatedAudio(if (hasAudio) listOf(createMockTake(1)) else emptyList()),
        resources = emptyList(),
        textItem = TextItem("Mock Text", MimeType.USFM!!),
        start = sort,
        end = sort,
        draftNumber = 1,
        contentType = ContentType.TEXT,
        id = ChunkId(sort)
    )

    fun createMockChapter(sort: Int, title: String, label: String, chunkCount: Int = 1) = Chapter(
        sort = sort,
        title = title,
        label = label,
        audio = createMockAssociatedAudio(),
        resources = emptyList(),
        subtreeResources = emptyList(),
        loadChunks = {
            (1..chunkCount).map {
                createMockChunk(
                    it,
                    it.toString()
                )
            }
        },
        // Wired like the real chapter, so these are refused like every other preview change.
        addChunk = { rows -> previewWriter.save { PreviewStore.addChunks(ChapterId(sort), rows) } },
        addDraft = { rows -> previewWriter.save { PreviewStore.rechunk(ChapterId(sort), rows) } },
        activateDraft = { to -> previewWriter.save { PreviewStore.switchDraft(ChapterId(sort), to) } },
        retireInactiveDrafts = { previewWriter.save { PreviewStore.retireInactiveDrafts(ChapterId(sort), LocalDate.now()) } },
        id = ChapterId(sort)
    )

    private val previewWriter = WorkbookWriter()

    /** Previews do not save: every change is refused. */
    private object PreviewStore : WorkbookStore {
        override suspend fun loadAudio(owner: ElementId) = AudioState.EMPTY
        override suspend fun loadChunks(chapter: ChapterId) = ChapterLayout(draft = null, chunks = emptyList())
        override suspend fun addTake(owner: ElementId, take: Take): Take = refuse()
        override suspend fun setSelected(owner: ElementId, take: TakeId?) = refuse()
        override suspend fun markDeleted(owner: ElementId, take: TakeId, on: LocalDate, clearSelection: Boolean) = refuse()
        override suspend fun restore(owner: ElementId, take: TakeId) = refuse()
        override suspend fun setChecking(owner: ElementId, take: TakeId, checking: TakeCheckingState) = refuse()
        override suspend fun addChunks(chapter: ChapterId, rows: List<Content>) = refuse()
        override suspend fun rechunk(chapter: ChapterId, rows: List<Content>): RechunkReceipt = refuse()
        override suspend fun switchDraft(chapter: ChapterId, to: DraftId) = refuse()
        override suspend fun retireInactiveDrafts(chapter: ChapterId, on: LocalDate) = refuse()
        override suspend fun deleteInactiveDrafts(chapter: ChapterId) = refuse()
        override suspend fun chaptersWithDrafts(): List<ChapterId> = emptyList()

        private fun refuse(): Nothing = throw UnsupportedOperationException("Previews do not save.")
    }

    val mockWorkbooks = listOf(
        createMockWorkbook(1, "gen", "Genesis", englishLanguage),
        createMockWorkbook(2, "exo", "Exodus", englishLanguage),
        createMockWorkbook(3, "lev", "Leviticus", spanishLanguage)
    )
}
