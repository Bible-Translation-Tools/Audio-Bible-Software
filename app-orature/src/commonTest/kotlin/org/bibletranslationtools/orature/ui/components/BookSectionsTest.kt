package org.bibletranslationtools.orature.ui.components

import org.bibletranslationtools.orature.ui.viewmodels.OratureBookUiModel
import org.bibletranslationtools.otter.common.data.primitives.Anthology
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import kotlin.test.Test
import kotlin.test.assertEquals

class BookSectionsTest {
    private fun book(sort: Int, title: String, anthology: Anthology, progress: Double) = OratureBookUiModel(
        id = sort, slug = title.take(3).lowercase(), title = title, anthology = anthology, progress = progress,
        sort = sort, hasSourceAudio = false, mode = ProjectMode.NARRATION
    )

    // Given out of order, as a search result may be.
    private val books = listOf(
        book(40, "Matthew", Anthology.NEW_TESTAMENT, 0.5),
        book(2, "Exodus", Anthology.OLD_TESTAMENT, 0.0),
        book(1, "Genesis", Anthology.OLD_TESTAMENT, 1.0),
        book(41, "Mark", Anthology.NEW_TESTAMENT, 0.0)
    )

    private fun titles(anthology: Anthology? = null, filter: BookFilter = BookFilter()) =
        books.sections(anthology, filter).mapValues { (_, books) -> books.map { it.title } }

    @Test
    fun `by default every book shows in Bible order, Old Testament first`() {
        assertEquals(
            listOf(
                Anthology.OLD_TESTAMENT to listOf("Genesis", "Exodus"),
                Anthology.NEW_TESTAMENT to listOf("Matthew", "Mark")
            ),
            titles().toList()
        )
    }

    @Test
    fun `a testament chip leaves only that testament`() {
        assertEquals(mapOf(Anthology.NEW_TESTAMENT to listOf("Matthew", "Mark")), titles(Anthology.NEW_TESTAMENT))
    }

    @Test
    fun `sorting by name orders each testament, either way`() {
        assertEquals(
            mapOf(Anthology.OLD_TESTAMENT to listOf("Exodus", "Genesis"), Anthology.NEW_TESTAMENT to listOf("Mark", "Matthew")),
            titles(filter = BookFilter(BookSort.NAME_ASCENDING))
        )
        assertEquals(
            mapOf(Anthology.OLD_TESTAMENT to listOf("Genesis", "Exodus"), Anthology.NEW_TESTAMENT to listOf("Matthew", "Mark")),
            titles(filter = BookFilter(BookSort.NAME_DESCENDING))
        )
    }

    @Test
    fun `status keeps completed, in-progress or not-started books, and may combine them`() {
        fun kept(vararg statuses: BookStatus) = titles(filter = BookFilter(statuses = statuses.toSet())).values.flatten()
        assertEquals(listOf("Genesis"), kept(BookStatus.COMPLETED))
        assertEquals(listOf("Matthew"), kept(BookStatus.IN_PROGRESS))
        assertEquals(listOf("Exodus", "Mark"), kept(BookStatus.NOT_STARTED))
        assertEquals(listOf("Genesis", "Matthew"), kept(BookStatus.COMPLETED, BookStatus.IN_PROGRESS))
    }

    @Test
    fun `a testament with no matching book has no section`() {
        assertEquals(setOf(Anthology.OLD_TESTAMENT), titles(filter = BookFilter(statuses = setOf(BookStatus.COMPLETED))).keys)
    }
}
