/**
 * Copyright (C) 2020-2024 Wycliffe Associates
 *
 * This file is part of Orature.
 *
 * Orature is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Orature is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Orature.  If not, see <https://www.gnu.org/licenses/>.
 */
package org.bibletranslationtools.otter.common.domain.translation

import org.bibletranslationtools.otter.common.data.primitives.CheckingStatus
import org.bibletranslationtools.otter.common.data.workbook.AssociatedAudio
import org.bibletranslationtools.otter.common.data.workbook.Chunk
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.data.workbook.TakeCheckingState
import org.bibletranslationtools.otter.common.data.workbook.UndoableChange

abstract class TranslationTakeAction(
    protected val chunk: Chunk,
    protected val take: Take
) : UndoableChange

class TranslationTakeRecordAction(
    chunk: Chunk,
    take: Take,
    private val previouslySelectedTake: Take? = null
) : TranslationTakeAction(chunk, take) {

    private var savedTake: Take? = null

    override suspend fun execute() {
        savedTake = chunk.audio.insertTake(take)
    }

    override suspend fun undo() {
        val saved = savedTake ?: return
        chunk.audio.deleteTake(saved)
        previouslySelectedTake?.let { chunk.audio.selectTake(it) }
    }

    override suspend fun redo() {
        val saved = savedTake ?: return
        saved.file.setLastModified(System.currentTimeMillis())
        chunk.audio.restoreTake(saved)
        chunk.audio.selectTake(saved)
    }
}

class TranslationTakeDeleteAction(
    chunk: Chunk,
    take: Take,
    private val isTakeSelected: Boolean,
    private val postDeleteCallback: suspend (Take, Boolean) -> Unit
) : TranslationTakeAction(chunk, take) {

    override suspend fun execute() {
        chunk.audio.deleteTake(take)
        postDeleteCallback(take, isTakeSelected)
    }

    override suspend fun undo() {
        take.file.setLastModified(System.currentTimeMillis())
        chunk.audio.restoreTake(take)
        if (isTakeSelected) {
            chunk.audio.selectTake(take)
        }
    }

    override suspend fun redo() = execute()
}

class TranslationTakeSelectAction(
    chunk: Chunk,
    take: Take,
    private val previouslySelectedTake: Take? = null
) : TranslationTakeAction(chunk, take) {
    override suspend fun execute() {
        take.file.setLastModified(System.currentTimeMillis())
        chunk.audio.selectTake(take)
    }

    override suspend fun undo() {
        previouslySelectedTake?.let {
            chunk.audio.selectTake(it)
        }
    }

    override suspend fun redo() = execute()
}

class TranslationTakeApproveAction(
    private val audio: AssociatedAudio,
    private val take: Take,
    private val checking: CheckingStatus,
    private val oldCheckingStage: TakeCheckingState
) : UndoableChange {

    private var undoCallback: () -> Unit = {}
    private var redoCallback: () -> Unit = {}

    override suspend fun execute() {
        audio.setChecking(take, TakeCheckingState(checking, take.checksum()))
    }

    override suspend fun undo() {
        audio.setChecking(take, oldCheckingStage)
        undoCallback()
    }

    override suspend fun redo() {
        execute()
        redoCallback()
    }

    fun setUndoCallback(op: () -> Unit) {
        undoCallback = op
    }

    fun setRedoCallback(op: () -> Unit) {
        redoCallback = op
    }
}
