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
package org.bibletranslationtools.otter.common.domain.collections

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.api.persistence.IProjectDirectories
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookDescriptorRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookRepository
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay

class DeleteProject(
    private val collectionRepository: ICollectionRepository,
    private val directoryProvider: IProjectDirectories,
    private val workbookRepository: IWorkbookRepository,
    private val workbookDescriptorRepo: IWorkbookDescriptorRepository
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    private suspend fun delete(workbook: Workbook, deleteFiles: Boolean) {
        // Order matters here, files won't remove anything from the database
        // delete resources will only remove take entries, but needs derived RCs and links intact
        // delete project may remove derived RCs and links, and thus needs to be last
        val targetProject = workbook.target.toCollection()
        deleteFiles(workbook, deleteFiles)
        collectionRepository.deleteResources(targetProject, deleteFiles)
        collectionRepository.deleteProject(targetProject, deleteFiles)
    }

    /**
     * Delete the project's content (files & data). This resets the project
     * to its initial state by deleting and re-inserting the project to its group.
     */
    suspend fun delete(workbookDescriptor: WorkbookDescriptor) {
        // Read before anything is deleted, so a source without its metadata fails first.
        val sourceMetadata = workbookDescriptor.sourceCollection.resourceContainer!!
        withContext(Dispatchers.IO) {
            try {
                val workbook = workbookRepository.get(
                    workbookDescriptor.sourceCollection,
                    workbookDescriptor.targetCollection
                )
                delete(workbook, deleteFiles = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logger.error("Error while deleting workbook.", e)
                throw e
            }
            recreateWorkbookDescriptor(workbookDescriptor, sourceMetadata)
        }
    }

    /**
     * Deletes all the projects/workbooks including the derived collections & content. The source
     * editions they used stay installed (O1-Q5).
     */
    suspend fun deleteProjects(list: List<WorkbookDescriptor>) {
        // One run at a time, across instances, as on Rx's single scheduler: two at once would
        // touch the same files and database rows.
        deleteProjectsLock.withLock {
            withContext(Dispatchers.IO) {
                list.map { workbookRepository.get(it.sourceCollection, it.targetCollection) }
                    .forEach {
                        delete(it, true) // one at a time: avoid concurrent accesses to the same file
                    }
                workbookDescriptorRepo.delete(list)
            }
        }
    }

    /**
     * Waits [timeoutMillis], calls [onBeforeDeleteCallback], then deletes [books] as [deleteProjects]
     * does. The callback runs on [Dispatchers.Default], as it ran on Rx's computation scheduler after
     * the timer. Not called by either app today; kept for the screens still being ported.
     */
    suspend fun deleteProjectsWithTimer(
        books: List<WorkbookDescriptor>,
        timeoutMillis: Int,
        onBeforeDeleteCallback: () -> Unit = {}
    ) {
        withContext(Dispatchers.Default) {
            delay(timeoutMillis.toLong())
            onBeforeDeleteCallback()
        }
        deleteProjects(books)
    }

    private suspend fun recreateWorkbookDescriptor(
        workbookDescriptor: WorkbookDescriptor,
        sourceMetadata: ResourceMetadata
    ) {
        try {
            collectionRepository.deriveProject(
                listOf(sourceMetadata),
                workbookDescriptor.sourceCollection,
                workbookDescriptor.targetLanguage,
                workbookDescriptor.mode != ProjectMode.TRANSLATION,
                workbookDescriptor.mode
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.error("Error while recreating workbook descriptor.", e)
            throw e
        }
    }

    private fun deleteFiles(workbook: Workbook, deleteFiles: Boolean) {
        if (deleteFiles) {
            val source = workbook.source
            val target = workbook.target

            directoryProvider.getProjectDirectory(
                source = source.resourceMetadata,
                target = target.resourceMetadata,
                bookSlug = target.slug
            )
                .deleteRecursively()

            // delete linked resources project files
            target.linkedResources.forEach {
                directoryProvider.getProjectDirectory(
                    source = source.resourceMetadata,
                    target = it,
                    bookSlug = target.slug
                )
                    .deleteRecursively()
            }
        }
    }

    private companion object {
        val deleteProjectsLock = Mutex()
    }
}
