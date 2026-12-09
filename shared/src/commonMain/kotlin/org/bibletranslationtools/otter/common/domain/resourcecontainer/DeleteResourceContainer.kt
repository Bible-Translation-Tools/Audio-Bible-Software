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
package org.bibletranslationtools.otter.common.domain.resourcecontainer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.api.persistence.IResourceContainerDirectories
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceContainerRepository
import org.wycliffeassociates.resourcecontainer.ResourceContainer
import java.io.File

class DeleteResourceContainer(
    private val directoryProvider: IResourceContainerDirectories,
    private val resourceContainerRepository: IResourceContainerRepository
) {
    private val logger = LoggerFactory.getLogger(DeleteResourceContainer::class.java)

    private fun removeEmptyParents(from: File?) {
        val sourceRoot = directoryProvider.internalSourceRCDirectory.canonicalFile
        var dir = from?.canonicalFile
        while (dir != null && dir != sourceRoot && dir.startsWith(sourceRoot) && dir.list()?.isEmpty() == true) {
            dir.delete()
            dir = dir.parentFile
        }
    }

    /**
     * Removes the source edition stored at [rcFile]: its database rows, then its files. Only that
     * edition is removed, even when others of the same source share its version label or folder.
     * Folders it leaves empty are removed too, up to the source directory.
     *
     * Once started it runs to the end, as it did when callers blocked on it: cancelled between the
     * database delete and the file delete, it would leave the edition's files behind with no rows.
     */
    suspend fun delete(rcFile: File): DeleteResult = withContext(Dispatchers.IO + NonCancellable) {
        // Closed before anything is deleted, as before: the removal reads only its location.
        val resourceContainer = ResourceContainer.load(rcFile).apply { close() }
        val stored = resourceContainer.file
        val result = try {
            resourceContainerRepository.removeResourceContainer(resourceContainer)
        } catch (e: Exception) {
            logger.error("Error when trying to delete rc: $stored.")
            throw e
        }
        if (result == DeleteResult.SUCCESS) {
            logger.info("Deleting RC: $stored")
            if (stored.deleteRecursively()) {
                logger.info("RC deleted successfully!")
                removeEmptyParents(stored.parentFile)
            } else {
                logger.error("RC partially deleted: $stored")
            }
        }
        result
    }
}
