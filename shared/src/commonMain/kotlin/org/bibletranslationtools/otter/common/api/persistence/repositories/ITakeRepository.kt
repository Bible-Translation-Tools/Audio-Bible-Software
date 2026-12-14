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

import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.Take

interface ITakeRepository : IRepository<Take> {
    suspend fun insertForContent(take: Take, content: Content): Int
    suspend fun getByContent(content: Content, includeDeleted: Boolean = false): List<Take>
    suspend fun deleteForContent(content: Content)
    suspend fun removeNonExistentTakes()
    suspend fun markDeleted(take: Take)
    suspend fun getSoftDeletedTakes(project: Collection): List<Take>
    suspend fun deleteExpiredTakes(expiry: Int = 0)
    suspend fun getByCollection(chapterCollection: Collection, includeDeleted: Boolean = false): List<Take>
    suspend fun getContentType(take: Take): ContentType
}
