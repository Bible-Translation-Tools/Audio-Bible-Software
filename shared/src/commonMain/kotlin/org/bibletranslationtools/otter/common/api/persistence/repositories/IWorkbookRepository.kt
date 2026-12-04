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
package org.bibletranslationtools.otter.common.api.persistence.repositories

import io.reactivex.Maybe
import io.reactivex.Single
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.Take
import org.bibletranslationtools.otter.common.data.workbook.Book
import org.bibletranslationtools.otter.common.data.workbook.Translation
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor

interface IWorkbookRepository {
    fun get(source: Collection, target: Collection): Workbook
    fun getSoftDeletedTakes(book: Book): Single<List<Take>>
    fun getProjects(): Single<List<Workbook>>
    fun getProjects(translation: Translation): Single<List<Workbook>>
    fun getWorkbook(project: Collection): Maybe<Workbook>
    /**
     * Closes [workbook]: it refuses later changes, the change in progress is saved first, and the
     * next [get] for its project builds a fresh copy from storage.
     */
    suspend fun closeWorkbook(workbook: Workbook)

    /**
     * Closes the open workbook of project book [projectBookId] (its target collection), as
     * [closeWorkbook] does, if one is open. Builds none: a project whose books cannot be built
     * has nothing open, and a whole project's books close without being loaded first.
     */
    suspend fun closeOpenWorkbook(projectBookId: Int)

    suspend fun getSoftDeletedTakesSuspend(book: Book): List<Take>
    suspend fun getProjectsSuspend(): List<Workbook>
    suspend fun getProjectsSuspend(translation: Translation): List<Workbook>
    suspend fun getWorkbookSuspend(project: Collection): Workbook?
}
