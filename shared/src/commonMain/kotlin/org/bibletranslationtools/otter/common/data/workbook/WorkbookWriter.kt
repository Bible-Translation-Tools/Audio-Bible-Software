package org.bibletranslationtools.otter.common.data.workbook

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.bibletranslationtools.otter.common.utils.withLockNonCancellable
import org.slf4j.LoggerFactory

/**
 * The one writer of a workbook: every node of one workbook saves through the same instance.
 *
 * [save] runs a change while holding the workbook's lock, so changes run one at a time in the order
 * they were called: the store call and the in-memory update after it, together. A failure becomes a
 * [SaveResult.Failed] instead of an exception; cancellation still propagates.
 *
 * The lock is not reentrant: a change must not call another node's change from inside [save]. Rules
 * that span nodes are one store call.
 */
class WorkbookWriter {

    private val logger = LoggerFactory.getLogger(WorkbookWriter::class.java)
    private val lock = Mutex()
    @Volatile
    private var closed = false

    /** Whether [close] has finished: the workbook refuses every change. */
    val isClosed: Boolean get() = closed

    /**
     * Runs [block] under the workbook's lock. [gate] runs inside the lock first; a reason it returns
     * refuses the change without running [block]. Once the gate passes, [block] finishes even if the
     * caller is cancelled, so a save and the in-memory update after it never part; waiting for the
     * lock can still be cancelled.
     */
    suspend fun <T> save(gate: () -> RejectReason? = { null }, block: suspend () -> T): SaveResult<T> =
        lock.withLockNonCancellable {
            if (closed) return@withLockNonCancellable SaveResult.Rejected(RejectReason.CLOSED)
            gate()?.let { return@withLockNonCancellable SaveResult.Rejected(it) }
            try {
                SaveResult.Saved(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("A workbook change was not saved", e)
                SaveResult.Failed(SaveFailure.of(e), e)
            }
        }

    /**
     * Runs [block] under the workbook's lock unless the workbook is closed, and says whether it ran:
     * for work on the project's files that follows a saved change, which [close] then waits for
     * like a save. [block] must not take a lock that is held while saving (a chapter's chunks lock).
     */
    suspend fun runWhileOpen(block: suspend () -> Unit): Boolean = lock.withLockNonCancellable {
        if (closed) false else { block(); true }
    }

    /** Refuses later changes and waits for the one in progress to finish. */
    suspend fun close() {
        lock.withLock { closed = true }
    }
}
