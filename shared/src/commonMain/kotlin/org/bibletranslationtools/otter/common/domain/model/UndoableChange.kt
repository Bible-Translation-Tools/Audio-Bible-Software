package org.bibletranslationtools.otter.common.domain.model

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.ArrayDeque
import java.util.Deque

/**
 * A change to the workbook that can be undone and redone. Each step saves before it counts; a step
 * that fails to save throws.
 */
interface UndoableChange {
    suspend fun execute()
    suspend fun undo()
    suspend fun redo()
}

/**
 * The undo and redo history of [UndoableChange]s. A change moves between the stacks only when its
 * step returned normally, so an undo that failed to save stays undoable instead of vanishing; the
 * step's exception propagates.
 *
 * Steps run one at a time, as main's synchronous history did: a second undo, or a change made
 * while an undo is saving, waits for the first to finish. A [clear] while a step runs wins: the
 * step's change is not put back on either stack.
 */
class UndoableChangeHistory {
    private val undoStack: Deque<UndoableChange> = ArrayDeque()
    private val redoStack: Deque<UndoableChange> = ArrayDeque()
    private val lock = Mutex()

    /** Counts [clear]s, so a step can tell the history was cleared while it ran. */
    private var generation = 0

    suspend fun execute(change: UndoableChange) = lock.withLock {
        val started = generation
        change.execute()
        if (started != generation) return@withLock
        undoStack.push(change)
        redoStack.clear()
    }

    suspend fun undo() = lock.withLock {
        val change = undoStack.peek() ?: return@withLock
        val started = generation
        change.undo()
        if (started != generation) return@withLock
        undoStack.pop()
        redoStack.push(change)
    }

    suspend fun redo() = lock.withLock {
        val change = redoStack.peek() ?: return@withLock
        val started = generation
        change.redo()
        if (started != generation) return@withLock
        redoStack.pop()
        undoStack.push(change)
    }

    fun clear() {
        generation++
        undoStack.clear()
        redoStack.clear()
    }

    fun canUndo() = undoStack.isNotEmpty()
    fun canRedo() = redoStack.isNotEmpty()
}
