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
import org.bibletranslationtools.otter.common.data.workbook.Chunk
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.data.workbook.TextItem
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import org.bibletranslationtools.otter.common.data.workbook.WorkbookStore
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
        id = number
    )

    fun createMockAssociatedAudio(takesList: List<Take> = emptyList()): AssociatedAudio {
        val owner = Content(
            sort = 0, labelKey = "", start = 0, end = 0, text = null, format = null,
            type = ContentType.TEXT, draftNumber = 1
        )
        return AssociatedAudio(owner, AudioState(takesList, takesList.firstOrNull()?.id), PreviewStore)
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
        id = sort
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
        addChunk = { },
        reset = { }
    )

    /** Previews do not save: every change is refused. */
    private object PreviewStore : WorkbookStore {
        override suspend fun insertTake(content: Content, take: Take): Take = refuse()
        override suspend fun selectTake(content: Content, take: Take?) = refuse()
        override suspend fun updateTake(content: Content, take: Take, deselect: Boolean) = refuse()

        private fun refuse(): Nothing = throw UnsupportedOperationException("Previews do not save.")
    }

    val mockWorkbooks = listOf(
        createMockWorkbook(1, "gen", "Genesis", englishLanguage),
        createMockWorkbook(2, "exo", "Exodus", englishLanguage),
        createMockWorkbook(3, "lev", "Leviticus", spanishLanguage)
    )
}
