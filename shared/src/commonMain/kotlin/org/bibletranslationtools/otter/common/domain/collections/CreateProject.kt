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

import org.bibletranslationtools.otter.common.domain.resourcecontainer.EditionOrder
import io.reactivex.Completable
import io.reactivex.Single
import io.reactivex.rxkotlin.flatMapIterable
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.rx2.rxCompletable
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceMetadataRepository
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.utils.portSingle

class CreateProject(
    private val collectionRepo: ICollectionRepository,
    private val resourceMetadataRepo: IResourceMetadataRepository,
    private val translationCreation: CreateTranslation
) {

    /**
     * Create derived collections for each source RC that has content in sourceProject's subtree, optionally
     * limited to resourceId (if not null).
     *
     * @param sourceProject The Book Collection to derive from
     * @param targetLanguage The language of the derived project
     * @param resourceId Filters the source and linked RCs by this optional filter
     * @param deriveProjectFromVerses Derives Content/Chunks for Chapters based on the Verses parsed in the text.
     */
    suspend fun create(
        sourceProject: Collection,
        targetLanguage: Language,
        mode: ProjectMode? = null,
        resourceId: String? = null,
        deriveProjectFromVerses: Boolean = false
    ): Collection = createRx(sourceProject, targetLanguage, mode, resourceId, deriveProjectFromVerses).await()

    private fun createRx(
        sourceProject: Collection,
        targetLanguage: Language,
        mode: ProjectMode?,
        resourceId: String?,
        deriveProjectFromVerses: Boolean
    ): Single<Collection> {
        // Find the source RC and its linked (help) RCs
        val sourceRc = sourceProject.resourceContainer
            ?: throw NullPointerException("Source project has no metadata")
        val sourceLinkedRcs = portSingle { resourceMetadataRepo.getLinked(sourceRc) }
            .toObservable()
            .flatMapIterable()
        val sourceAndLinkedRcs = sourceLinkedRcs.startWith(sourceRc)

        // If a resourceId filter is requested, apply it.
        val matchingRcs = when (resourceId) {
            null -> sourceAndLinkedRcs
            else -> sourceAndLinkedRcs.filter { resourceId == it.identifier }
        }

        val projectMode = when {
            mode != null -> mode
            sourceProject.resourceContainer?.language == targetLanguage -> {
                ProjectMode.NARRATION
            }
            else -> {
                ProjectMode.TRANSLATION
            }
        }

        // Create derived projects for each of the sources
        return matchingRcs
            .toList()
            .flatMap {
                portSingle { collectionRepo.deriveProject(it, sourceProject, targetLanguage, deriveProjectFromVerses, projectMode) }
            }
    }

    /**
     * Derives a project for every book of the source in [sourceLanguage] (of [resourceId], when
     * given) into [targetLanguage], from [edition] when given and otherwise from the newest edition.
     * A book the language pair already has a project for, from any edition of that source, is left
     * alone: it keeps the edition it is on, and doesn't get a second, empty project.
     */
    suspend fun createAllBooks(
        sourceLanguage: Language,
        targetLanguage: Language,
        projectMode: ProjectMode,
        resourceId: String? = null,
        edition: ResourceMetadata? = null
    ) {
        createAllBooksRx(sourceLanguage, targetLanguage, projectMode, resourceId, edition).await()
    }

    private fun createAllBooksRx(
        sourceLanguage: Language,
        targetLanguage: Language,
        projectMode: ProjectMode,
        resourceId: String?,
        edition: ResourceMetadata?
    ): Completable {
        val isVerseByVerse = projectMode != ProjectMode.TRANSLATION
        // One action with plain blocking calls, not blocking calls inside an Rx chain's callbacks:
        // `firstOrError` hands its IO worker back to the pool while its callback still runs on it,
        // so a blocking call made there could be queued behind itself on that same thread.
        return Completable
            .fromAction {
                val rootCollection = portSingle { collectionRepo.getRootSources() }.blockingGet()
                    .filter { collection ->
                        collection.resourceContainer?.language == sourceLanguage &&
                            (resourceId?.let { collection.resourceContainer?.identifier == resourceId } ?: true) &&
                            (edition?.let { collection.resourceContainer?.id == it.id } ?: true)
                    }
                    // Several editions of a source may be installed; new projects use the newest.
                    .sortedWith(EditionOrder.newestFirstBy { it.resourceContainer })
                    .firstOrNull()
                    ?: throw NoSuchElementException("No source in ${sourceLanguage.slug} to create books from")
                val translated = booksWithProjects(rootCollection.resourceContainer!!, targetLanguage)
                portSingle { collectionRepo.getChildren(rootCollection) }.blockingGet()
                    .filter { it.slug !in translated }
                    .forEach { book ->
                        portSingle { collectionRepo.deriveProject(
                            listOf(book.resourceContainer!!), book, targetLanguage, isVerseByVerse, projectMode
                        ) }.blockingGet()
                    }
            }
            .subscribeOn(Schedulers.io())
            .concatWith(
                // Unconfined: the insert starts on this Rx thread, as it did when create returned a Single.
                rxCompletable(Dispatchers.Unconfined) { translationCreation.create(sourceLanguage, targetLanguage) }
            )
    }

    /** Slugs of the books with a project in [targetLanguage] from any installed edition of [source]'s source. */
    private fun booksWithProjects(source: ResourceMetadata, targetLanguage: Language): Set<String> {
        val derived = portSingle { resourceMetadataRepo.getAllSources() }.blockingGet()
            .filter { it.language.slug == source.language.slug && it.identifier == source.identifier }
            .flatMap { portSingle { resourceMetadataRepo.getAllDerivatives(it) }.blockingGet() }
            .filter { it.language.slug == targetLanguage.slug }
            .map { it.id }
            .toSet()
        if (derived.isEmpty()) return emptySet()
        return portSingle { collectionRepo.getDerivedProjects() }.blockingGet()
            .filter { it.resourceContainer?.id in derived }
            .map { it.slug }
            .toSet()
    }
}
