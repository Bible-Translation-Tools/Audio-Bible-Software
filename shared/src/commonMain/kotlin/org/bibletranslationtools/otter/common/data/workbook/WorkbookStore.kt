package org.bibletranslationtools.otter.common.data.workbook

import org.bibletranslationtools.otter.common.data.primitives.Content

/**
 * What [AssociatedAudio] saves its takes through. It calls it from its own methods, so saving stays
 * automatic for the code that uses the workbook, and it changes its in-memory state only after the
 * call here returns. A call that fails throws, and the node passes the exception on.
 *
 * Takes belong to a content row (a chapter's meta row, a chunk's row, or a resource's title or body).
 */
interface WorkbookStore {

    /** Saves [take] as [content]'s and selects it. Returns the saved take, with its id. */
    suspend fun insertTake(content: Content, take: Take): Take

    /** Saves [take] as [content]'s selected take; null clears the selection. */
    suspend fun selectTake(content: Content, take: Take?)

    /**
     * Saves [take]'s deleted date and checking state. With [deselect], clears [content]'s selection
     * first, so a deleted take is never left selected.
     */
    suspend fun updateTake(content: Content, take: Take, deselect: Boolean = false)
}
