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
package org.bibletranslationtools.otter.common.data.workbook

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.data.primitives.Content
import java.time.LocalDate

/**
 * The takes of one element (a chapter, a chunk, a resource's title or body) and which one is
 * selected. The takes belong to the element's content row, [owner].
 *
 * Its state is one [AudioState] value, so the takes and the selection always change together: no
 * reader ever sees a take deleted but still selected.
 *
 * Every change saves itself: the method saves through the [WorkbookStore] first, and only when that
 * succeeds does it change the state. A change that fails to save throws, and memory is untouched.
 * Changes run one at a time, each save together with the state update after it. Once a change
 * starts saving it finishes, even if its caller is cancelled, so the saved rows and the state
 * never part.
 */
class AssociatedAudio(
    private val owner: Content,
    initial: AudioState,
    private val store: WorkbookStore
) {
    private val _state = MutableStateFlow(initial)

    /** Serializes the changes: a save and the state update after it run together. */
    private val lock = Mutex()

    /**
     * Runs one change under [lock]. Waiting for the lock can be cancelled; the save and the update
     * cannot, as a cancel between them would leave the rows saved and the state not updated.
     */
    private suspend fun <T> change(block: suspend () -> T): T =
        lock.withLock { withContext(NonCancellable) { block() } }

    /** The takes, deleted ones included, and the selection. */
    val state: StateFlow<AudioState> = _state.asStateFlow()

    /** The takes, deleted ones included. */
    val takesFlow: Flow<List<Take>> get() = state.map { it.takes }.distinctUntilChanged()

    /** The selected take, or null. */
    val selectedFlow: Flow<Take?> get() = state.map { it.selectedTake }.distinctUntilChanged()

    fun getAllTakes(): List<Take> = _state.value.takes

    fun getSelectedTake(): Take? = _state.value.selectedTake

    /** The next take number: one past the highest, deleted takes included. */
    fun getNewTakeNumber(): Int = (_state.value.takes.maxOfOrNull { it.number } ?: 0) + 1

    /** Saves [take] and selects it. Returns the saved take, which has its id. */
    suspend fun insertTake(take: Take): Take = change {
        val saved = store.insertTake(owner, take)
        _state.update { s -> s.copy(takes = s.takes + saved, selected = saved.id) }
        saved
    }

    /** Selects [take]; null clears the selection. */
    suspend fun selectTake(take: Take?): Unit = change {
        requireSaved(take)
        store.selectTake(owner, take)
        _state.update { it.copy(selected = take?.id) }
    }

    /** Marks [take] deleted. If it was selected, the selection is cleared in the same step. */
    suspend fun deleteTake(take: Take): Unit = change {
        requireSaved(take)
        val deleted = current(take).copy(deletedTimestamp = LocalDate.now())
        val wasSelected = _state.value.selected == take.id
        store.updateTake(owner, deleted, deselect = wasSelected)
        _state.update { s ->
            s.copy(
                takes = s.takes.map { if (it.id == take.id) deleted else it },
                selected = s.selected.takeUnless { it == take.id }
            )
        }
    }

    /** Undoes [deleteTake]. Does not select the take again; call [selectTake] for that. */
    suspend fun restoreTake(take: Take): Unit = change {
        requireSaved(take)
        val restored = current(take).copy(deletedTimestamp = null)
        store.updateTake(owner, restored)
        _state.update { s -> s.copy(takes = s.takes.map { if (it.id == take.id) restored else it }) }
    }

    /**
     * Sets [take]'s checking status. Returns the updated take: the one this element holds, so a
     * caller's older copy (from before a delete, say) does not bring back stale fields.
     */
    suspend fun setChecking(take: Take, checking: TakeCheckingState): Take = change {
        requireSaved(take)
        val updated = current(take).copy(checkingState = checking)
        store.updateTake(owner, updated)
        _state.update { s -> s.copy(takes = s.takes.map { if (it.id == take.id) updated else it }) }
        updated
    }

    /** The take with [id] as this element holds it now, or null. */
    fun take(id: Int?): Take? = id?.let { _state.value.takes.firstOrNull { take -> take.id == it } }

    /** [take] as this element holds it now, so a change is saved over its current fields. */
    private fun current(take: Take): Take = take(take.id) ?: take

    /** Refuses a take that was never saved: it has no id to change. */
    private fun requireSaved(take: Take?) {
        require(take == null || take.id != null) { "The take has not been saved, so it has no id to change" }
    }
}

/** An element's takes and its selection, as one value: the two must always agree. */
data class AudioState(
    val takes: List<Take> = emptyList(),
    val selected: Int? = null
) {
    /** The selected take, if it is in [takes]. */
    val selectedTake: Take? get() = selected?.let { id -> takes.firstOrNull { it.id == id } }

    companion object {
        val EMPTY = AudioState()
    }
}
