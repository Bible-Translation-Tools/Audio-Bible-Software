package org.bibletranslationtools.otter.common.data.workbook

import kotlinx.coroutines.sync.Mutex
import org.bibletranslationtools.otter.common.utils.withLockNonCancellable

/**
 * The one writer of a workbook: every node of one workbook saves through the same instance.
 *
 * [save] runs a change while holding the workbook's lock, so changes run one at a time in the order
 * they were called: the store call and the in-memory update after it, together. A failure is thrown
 * to the caller; memory is updated only after the store call returns.
 *
 * The lock is not reentrant: a change must not call another node's change from inside [save]. Rules
 * that span nodes are one store call.
 */
class WorkbookWriter {

    private val lock = Mutex()

    /**
     * Runs [block] under the workbook's lock and returns its value; its exceptions propagate. Once
     * [block] starts it finishes even if the caller is cancelled, so a save and the in-memory update
     * after it never part; waiting for the lock can still be cancelled.
     */
    suspend fun <T> save(block: suspend () -> T): T = lock.withLockNonCancellable { block() }
}
