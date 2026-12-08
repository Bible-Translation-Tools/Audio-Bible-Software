package org.bibletranslationtools.otter.common.domain.model

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.bibletranslationtools.otter.common.data.workbook.SaveResult
import java.util.ArrayDeque
import java.util.Deque

/**
 * A change to the workbook that can be undone and redone. Each step saves before it counts and
 * returns its [SaveResult].
 */
interface UndoableChange {
    suspend fun execute(): SaveResult<Unit>
    suspend fun undo(): SaveResult<Unit>
    suspend fun redo(): SaveResult<Unit>
}

/**
 * Runs [steps] in order and stops at the first that is not saved, returning its result; returns
 * saved when every step is.
 */
suspend fun inOrder(vararg steps: suspend () -> SaveResult<*>): SaveResult<Unit> {
    for (step in steps) {
        when (val result = step()) {
            is SaveResult.Saved -> Unit
            is SaveResult.Failed -> return result
            is SaveResult.Rejected -> return result
        }
    }
    return SaveResult.Saved(Unit)
}

/**
 * The undo and redo history of [UndoableChange]s. A change moves between the stacks only when its
 * step was saved, so an undo that failed to save stays undoable instead of vanishing.
 *
 * Steps run one at a time, as main's synchronous history did: a second undo, or a change made
 * while an undo is saving, waits for the first to finish. A [clear] while a step runs wins: the
 * step's change is not put back on either stack.
 */
class UndoableChangeHistory {
    private val undoStack: Deque<UndoableChange> = ArrayDeque()
    private val redoStack: Deque<UndoableChange> = ArrayDeque()
    private val lock = Mutex()

    // Guards the stacks and [generation]: [clear] and the reads below may come from any thread
    // while a step runs. Held only for the stack operations, never across a step's save.
    private val stacks = Any()

    /** Counts [clear]s, so a step can tell the history was cleared while it ran. */
    private var generation = 0

    suspend fun execute(change: UndoableChange): SaveResult<Unit> = lock.withLock {
        val started = synchronized(stacks) { generation }
        val result = change.execute()
        if (result is SaveResult.Saved) synchronized(stacks) {
            if (started == generation) {
                undoStack.push(change)
                redoStack.clear()
            }
        }
        result
    }

    suspend fun undo(): SaveResult<Unit> = lock.withLock {
        val (change, started) = synchronized(stacks) { undoStack.peek() to generation }
        if (change == null) return@withLock SaveResult.Saved(Unit)
        val result = change.undo()
        if (result is SaveResult.Saved) synchronized(stacks) {
            if (started == generation) {
                undoStack.pop()
                redoStack.push(change)
            }
        }
        result
    }

    suspend fun redo(): SaveResult<Unit> = lock.withLock {
        val (change, started) = synchronized(stacks) { redoStack.peek() to generation }
        if (change == null) return@withLock SaveResult.Saved(Unit)
        val result = change.redo()
        if (result is SaveResult.Saved) synchronized(stacks) {
            if (started == generation) {
                redoStack.pop()
                undoStack.push(change)
            }
        }
        result
    }

    fun clear() = synchronized(stacks) {
        generation++
        undoStack.clear()
        redoStack.clear()
    }

    /** The change the next [undo] would undo, if any. */
    fun peekUndo(): UndoableChange? = synchronized(stacks) { undoStack.peek() }

    /** The change the next [redo] would redo, if any. */
    fun peekRedo(): UndoableChange? = synchronized(stacks) { redoStack.peek() }

    fun canUndo() = synchronized(stacks) { undoStack.isNotEmpty() }
    fun canRedo() = synchronized(stacks) { redoStack.isNotEmpty() }
}
