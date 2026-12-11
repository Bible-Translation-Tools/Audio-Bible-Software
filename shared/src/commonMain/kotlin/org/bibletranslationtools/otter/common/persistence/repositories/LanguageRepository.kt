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
package org.bibletranslationtools.otter.common.persistence.repositories

import org.bibletranslationtools.otter.common.persistence.database.DatabaseWriter
import io.reactivex.Completable
import io.reactivex.Single
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.rx2.await
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.workbook.Translation
import org.bibletranslationtools.otter.common.domain.project.GlSourceCatalog
import org.bibletranslationtools.otter.common.api.persistence.repositories.ILanguageRepository
import org.bibletranslationtools.otter.common.persistence.database.dao.DaoProvider
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.LanguageMapper
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.TranslationMapper

class LanguageRepository(
    database: DaoProvider,
    private val databaseWriter: DatabaseWriter,
    private val mapper: LanguageMapper,
    private val translationMapper: TranslationMapper,
    private val glSourceCatalog: GlSourceCatalog
) : ILanguageRepository {
    private val logger = LoggerFactory.getLogger(LanguageRepository::class.java)

    private val languageDao = database.languageDao
    private val translationDao = database.translationDao

    private fun insertRx(language: Language): Single<Int> {
        return Single
            .fromCallable {
                languageDao.insert(mapper.mapToEntity(language))
            }
            .doOnError { e ->
                logger.error("Error in insert for language: $language", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun insertAllRx(languages: List<Language>): Single<List<Int>> {
        return Single
            .fromCallable {
                languageDao.insertAll(languages.map(mapper::mapToEntity))
            }
            .doOnError { e ->
                logger.error("Error in insertAll", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun upsertAllRx(languages: List<Language>): Completable {
        return Completable.fromCallable {
            languageDao.updateAll(languages.map(mapper::mapToEntity))
        }
            .doOnError { e ->
                logger.error("Error in updateAll", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun updateRegionsRx(languages: List<Language>): Completable {
        return Completable
            .fromCallable {
                languageDao.updateRegions(languages.map(mapper::mapToEntity))
            }
            .doOnError { e ->
                logger.error("Error in updateRegions", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun getAllRx(): Single<List<Language>> {
        return Single
            .fromCallable {
                languageDao
                    .fetchAll()
                    .map { mapper.mapFromEntity(it) }
            }
            .doOnError { e ->
                logger.error("Error in getAll", e)
            }
            .subscribeOn(Schedulers.io())
    }

    /**
     * Gets the list of Gateway (Source) languages
     */
    private fun getGatewayRx(): Single<List<Language>> {
        return Single
            .fromCallable {
                languageDao
                    .fetchGateway()
                    .map { mapper.mapFromEntity(it) }
            }
            .doOnError { e ->
                logger.error("Error in getGateway", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getAvailableGatewaySourcesRx(): Single<List<Language>> {
        return Single
            .fromCallable {
                val availableSourceGLs = listEmbeddedSourceLanguages()
                languageDao.fetchGateway()
                    .filter { it.slug in availableSourceGLs }
                    .map { mapper.mapFromEntity(it) }
            }
            .doOnError { e ->
                logger.error("Error in getAvailableGatewaySources", e)
            }
            .subscribeOn(Schedulers.io())
    }

    /**
     * Gets the list of Target (Heart) languages
     */
    private fun getTargetsRx(): Single<List<Language>> {
        return Single
            .fromCallable {
                languageDao
                    .fetchTargets()
                    .map { mapper.mapFromEntity(it) }
            }
            .doOnError { e ->
                logger.error("Error in getTargets", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getBySlugRx(slug: String): Single<Language> {
        return Single
            .fromCallable {
                val language = languageDao.fetchBySlug(slug)
                    ?: throw NullPointerException("Could not find language with slug $slug.")
                mapper.mapFromEntity(language)
            }
            .doOnError { e ->
                logger.error("Error in getBySlug for slug: $slug", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun updateRx(obj: Language): Completable {
        return Completable
            .fromAction {
                languageDao.update(mapper.mapToEntity(obj))
            }
            .doOnError { e ->
                logger.error("Error in update for language: $obj", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun deleteRx(obj: Language): Completable {
        return Completable
            .fromAction {
                languageDao.delete(mapper.mapToEntity(obj))
            }
            .doOnError { e ->
                logger.error("Error in delete for language: $obj", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun getTranslationRx(sourceLanguage: Language, targetLanguage: Language): Single<Translation> {
        return Single
            .fromCallable {
                val translation = translationDao
                    .fetch(sourceLanguage.id, targetLanguage.id)
                    ?: throw NullPointerException("Translation not found")

                translationMapper.mapFromEntity(translation, sourceLanguage, targetLanguage)
            }
            .doOnError {
                logger.error(
                    "Could not get translation for these languages: ${sourceLanguage.slug} -> ${targetLanguage.slug}.",
                    it
                )
            }
    }

    private fun getAllTranslationsRx(): Single<List<Translation>> {
        return Single.fromCallable {
            translationDao.fetchAll()
                .map {
                    val source = mapper
                        .mapFromEntity(languageDao.fetchById(it.sourceFk)!!)
                    val target = mapper
                        .mapFromEntity(languageDao.fetchById(it.targetFk)!!)
                    translationMapper.mapFromEntity(it, source, target)
                }
        }
    }

    private fun insertTranslationRx(translation: Translation): Single<Int> {
        return Single
            .fromCallable {
                val existing = translationDao.fetch(translation.source.id, translation.target.id)
                if (existing != null) {
                    existing.modifiedTs = translation.modifiedTs?.toString()
                    translationDao.update(existing)
                    existing.id
                } else {
                    translationDao.insert(translationMapper.mapToEntity(translation))
                }
            }
            .doOnError { e ->
                logger.error("Error in insert for translation: $translation", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun updateTranslationRx(translation: Translation): Completable {
        return Completable.fromCallable {
            translationDao.update(translationMapper.mapToEntity(translation))
        }
            .doOnError { e ->
                logger.error("Error in update translation: $translation", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun deleteTranslationRx(translation: Translation): Completable {
        return Completable
            .fromAction {
                translationDao.delete(translationMapper.mapToEntity(translation))
            }
            .doOnError { e ->
                logger.error("Error in delete translation: $translation", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    override suspend fun getAll(): List<Language> = getAllRx().await()
    override suspend fun update(obj: Language) = updateRx(obj).await()
    override suspend fun delete(obj: Language) = deleteRx(obj).await()

    override suspend fun insert(language: Language): Int = insertRx(language).await()
    override suspend fun insertAll(languages: List<Language>): List<Int> = insertAllRx(languages).await()
    override suspend fun upsertAll(languages: List<Language>) = upsertAllRx(languages).await()
    override suspend fun updateRegions(languages: List<Language>) = updateRegionsRx(languages).await()
    override suspend fun getBySlug(slug: String): Language = getBySlugRx(slug).await()
    override suspend fun getGateway(): List<Language> = getGatewayRx().await()
    override suspend fun getAvailableGatewaySources(): List<Language> = getAvailableGatewaySourcesRx().await()
    override suspend fun getTargets(): List<Language> = getTargetsRx().await()

    override suspend fun getTranslation(sourceLanguage: Language, targetLanguage: Language): Translation =
        getTranslationRx(sourceLanguage, targetLanguage).await()

    override suspend fun getAllTranslations(): List<Translation> = getAllTranslationsRx().await()
    override suspend fun insertTranslation(translation: Translation): Int = insertTranslationRx(translation).await()
    override suspend fun updateTranslation(translation: Translation) = updateTranslationRx(translation).await()
    override suspend fun deleteTranslation(translation: Translation) = deleteTranslationRx(translation).await()

    /**
     * Returns a list of source languages (slug) that ship with a bundled resource container.
     *
     * The bundled GL zips are Compose Multiplatform resources (composeResources/files/content/),
     * not JVM classpath entries, and Compose exposes no cheap "does this resource exist" probe
     * (Res.readBytes reads the whole file). So we consult the build-generated manifest of what
     * actually got bundled ([GlSourceCatalog.embeddedSourceNames]) — the source catalog is
     * partly stale, so this offers only gateway languages whose zip is really present and can
     * be sideloaded.
     */
    private fun listEmbeddedSourceLanguages(): List<String> {
        return glSourceCatalog.sources
            .filter { it.name in glSourceCatalog.embeddedSourceNames }
            .map { it.languageCode }
    }
}
