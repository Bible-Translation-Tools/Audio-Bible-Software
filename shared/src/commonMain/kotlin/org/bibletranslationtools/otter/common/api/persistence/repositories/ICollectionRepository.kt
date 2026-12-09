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

import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata

interface ICollectionRepository : IRepository<Collection> {
    suspend fun insert(collection: Collection): Int
    suspend fun getProject(id: Int): Collection?
    /** Batch-build project collections by id in a handful of queries (vs one getProject per id). */
    suspend fun getProjects(ids: List<Int>): Map<Int, Collection>
    suspend fun getDerivedProject(sourceProject: Collection): Collection?
    suspend fun getDerivedProjects(): List<Collection>
    suspend fun getSourceProjects(): List<Collection>
    suspend fun getRootSources(): List<Collection>
    suspend fun getSource(project: Collection): Collection?
    suspend fun getChildren(collection: Collection): List<Collection>
    suspend fun getProjectBySlugAndMetadata(slug: String, metadata: ResourceMetadata): Collection
    suspend fun updateSource(collection: Collection, newSource: Collection)
    suspend fun updateParent(collection: Collection, newParent: Collection)
    suspend fun deriveProject(
        sourceMetadatas: List<ResourceMetadata>,
        sourceCollection: Collection,
        language: Language,
        verseByVerse: Boolean,
        mode: ProjectMode
    ): Collection
    suspend fun deriveProjects(
        rootCollection: Collection,
        language: Language,
        verseByVerse: Boolean,
        mode: ProjectMode
    ): List<Collection>
    /**
     * Deletes a derived project. This should remove all associated derived collections, content, and takes associated
     * with the project. Any backing derived manifests will have the project removed, and if the project is the last
     * referenced, then the manifest will be deleted.
     *
     * @param project the Collection corresponding to the project (Book) being deleted
     * @param deleteAudio flag for if take files referenced by Take entries should be removed from the filesystem
     */
    suspend fun deleteProject(project: Collection, deleteAudio: Boolean)
    /**
     * Deletes a derived project's resources. This should remove all associated takes.
     * Because takes are not attached to a derived project, but instead the source, the collections and content entries
     * will persist.
     *
     * @param project the Collection corresponding to the project (Book) being deleted (Note: this is NOT the resource!)
     * @param deleteAudio flag for if take files referenced by Take entries should be removed from the filesystem
     */
    suspend fun deleteResources(project: Collection, deleteAudio: Boolean)
    suspend fun collectionsWithoutTakes(project: Collection): List<Collection>
}
