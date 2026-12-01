package org.bibletranslationtools.otter.common.data.workbook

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
 */
class UndoableChangeHistory {
    private val undoStack: Deque<UndoableChange> = ArrayDeque()
    private val redoStack: Deque<UndoableChange> = ArrayDeque()

    suspend fun execute(change: UndoableChange) {
        change.execute()
        undoStack.push(change)
        redoStack.clear()
    }

    suspend fun undo() {
        val change = undoStack.peek() ?: return
        change.undo()
        undoStack.pop()
        redoStack.push(change)
    }

    suspend fun redo() {
        val change = redoStack.peek() ?: return
        change.redo()
        redoStack.pop()
        undoStack.push(change)
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    fun canUndo() = undoStack.isNotEmpty()
    fun canRedo() = redoStack.isNotEmpty()
}
