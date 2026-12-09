package org.bibletranslationtools.otter.common.persistence.repositories

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IContentRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ITakeRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ModelTake
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkbookDatabaseAccessorTest {

    private val collectionRepo = mockk<ICollectionRepository>(relaxed = true)
    private val contentRepo = mockk<IContentRepository>(relaxed = true)
    private val takeRepo = mockk<ITakeRepository>(relaxed = true)

    private val accessor = WorkbookDatabaseAccessor(
        collectionRepo, contentRepo, mockk(), mockk(), takeRepo, mockk()
    )

    @Test
    fun `clearing a chapter deletes only its takes of that type, then purges them and the content`() = runTest {
        val chapter = mockk<Collection>()
        val text = mockk<ModelTake>()
        val meta = mockk<ModelTake>()
        coEvery { takeRepo.getByCollection(chapter, true) } returns listOf(text, meta)
        coEvery { takeRepo.getContentType(text) } returns ContentType.TEXT
        coEvery { takeRepo.getContentType(meta) } returns ContentType.META

        val cleared = accessor.clearContentForCollection(chapter, ContentType.TEXT)

        assertEquals(listOf(text), cleared)
        coVerify(exactly = 0) { takeRepo.delete(meta) }
        coVerifyOrder {
            takeRepo.delete(text)
            takeRepo.deleteExpiredTakes()
            contentRepo.deleteForCollection(chapter, ContentType.TEXT)
        }
    }

    @Test
    fun `added content is linked to the source chapter's content`() = runTest {
        val chapter = mockk<Collection>()
        val source = mockk<Collection>()
        val chunks = listOf(mockk<Content>())
        val inserted = listOf(mockk<Content>())
        val sourceContent = listOf(mockk<Content>())
        coEvery { contentRepo.insertForCollection(chunks, chapter) } returns inserted
        coEvery { collectionRepo.getSource(chapter) } returns source
        coEvery { contentRepo.getByCollection(source) } returns sourceContent

        accessor.addContentForCollection(chapter, chunks)

        coVerify { contentRepo.linkDerivedToSource(inserted, sourceContent) }
    }

    @Test
    fun `added content without a source chapter, or with an empty one, is not linked`() = runTest {
        val orphan = mockk<Collection>()
        val emptySourced = mockk<Collection>()
        val emptySource = mockk<Collection>()
        coEvery { collectionRepo.getSource(orphan) } returns null
        coEvery { collectionRepo.getSource(emptySourced) } returns emptySource
        coEvery { contentRepo.getByCollection(emptySource) } returns emptyList()

        accessor.addContentForCollection(orphan, listOf(mockk()))
        accessor.addContentForCollection(emptySourced, listOf(mockk()))

        coVerify(exactly = 0) { contentRepo.linkDerivedToSource(any(), any()) }
    }
}
