package org.bibletranslationtools.otter.common.domain.resourcecontainer

import org.bibletranslationtools.otter.common.data.audio.BookMarker
import org.bibletranslationtools.otter.common.data.audio.ChapterMarker
import org.bibletranslationtools.otter.common.data.audio.VerseMarker
import org.bibletranslationtools.otter.common.data.primitives.BOOK_TITLE_SORT
import org.bibletranslationtools.otter.common.data.primitives.CHAPTER_TITLE_SORT
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Where a book or chapter title is read in a chapter's source audio, from the file's markers. */
class SourceAudioTitleSectionTest {
    private val total = 1000
    private val narrated = listOf(
        BookMarker("1pe", 0),
        ChapterMarker(1, 100),
        VerseMarker(1, 1, 250),
        VerseMarker(2, 2, 600)
    )

    @Test
    fun `the book title runs from the book marker to the chapter marker`() {
        assertEquals(0 to 100, titleSection(narrated, total, BOOK_TITLE_SORT, chapter = 1))
    }

    @Test
    fun `the chapter title runs from the chapter marker to the first verse`() {
        assertEquals(100 to 250, titleSection(narrated, total, CHAPTER_TITLE_SORT, chapter = 1))
    }

    @Test
    fun `a title that is the last marker runs to the end of the file`() {
        assertEquals(100 to total, titleSection(listOf(ChapterMarker(1, 100)), total, CHAPTER_TITLE_SORT, chapter = 1))
    }

    @Test
    fun `audio with verse markers only has no title in it`() {
        val versesOnly = listOf(VerseMarker(1, 1, 0), VerseMarker(2, 2, 600))

        assertNull(titleSection(versesOnly, total, BOOK_TITLE_SORT, chapter = 1))
        assertNull(titleSection(versesOnly, total, CHAPTER_TITLE_SORT, chapter = 1))
    }

    @Test
    fun `another chapter's marker is not this chapter's title`() {
        assertNull(titleSection(narrated, total, CHAPTER_TITLE_SORT, chapter = 2))
    }

    /** Title markers left at the start, where verse 1 begins, mark titles that were never read. */
    @Test
    fun `a title at the same place as the next marker is not verse 1's audio`() {
        val unread = listOf(VerseMarker(2, 2, 600), VerseMarker(1, 1, 0), ChapterMarker(1, 0), BookMarker("1pe", 0))

        assertNull(titleSection(unread, total, BOOK_TITLE_SORT, chapter = 1))
        assertNull(titleSection(unread, total, CHAPTER_TITLE_SORT, chapter = 1))
    }
}
