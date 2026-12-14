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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

    override suspend fun insert(language: Language): Int =
        databaseWriter.loggedWrite(logger, { "Error in insert for language: $language" }) {
            languageDao.insert(mapper.mapToEntity(language))
        }

    override suspend fun insertAll(languages: List<Language>): List<Int> =
        databaseWriter.loggedWrite(logger, { "Error in insertAll" }) {
            languageDao.insertAll(languages.map(mapper::mapToEntity))
        }

    override suspend fun upsertAll(languages: List<Language>) =
        databaseWriter.loggedWrite(logger, { "Error in updateAll" }) {
            languageDao.updateAll(languages.map(mapper::mapToEntity))
        }

    override suspend fun updateRegions(languages: List<Language>) =
        databaseWriter.loggedWrite(logger, { "Error in updateRegions" }) {
            languageDao.updateRegions(languages.map(mapper::mapToEntity))
        }

    override suspend fun getAll(): List<Language> = logger.loggedRead({ "Error in getAll" }) {
        languageDao
            .fetchAll()
            .map { mapper.mapFromEntity(it) }
    }

    /**
     * Gets the list of Gateway (Source) languages
     */
    override suspend fun getGateway(): List<Language> = logger.loggedRead({ "Error in getGateway" }) {
        languageDao
            .fetchGateway()
            .map { mapper.mapFromEntity(it) }
    }

    override suspend fun getAvailableGatewaySources(): List<Language> =
        logger.loggedRead({ "Error in getAvailableGatewaySources" }) {
            val availableSourceGLs = listEmbeddedSourceLanguages()
            languageDao.fetchGateway()
                .filter { it.slug in availableSourceGLs }
                .map { mapper.mapFromEntity(it) }
        }

    /**
     * Gets the list of Target (Heart) languages
     */
    override suspend fun getTargets(): List<Language> = logger.loggedRead({ "Error in getTargets" }) {
        languageDao
            .fetchTargets()
            .map { mapper.mapFromEntity(it) }
    }

    override suspend fun getBySlug(slug: String): Language = logger.loggedRead({ "Error in getBySlug for slug: $slug" }) {
        val language = languageDao.fetchBySlug(slug)
            ?: throw NullPointerException("Could not find language with slug $slug.")
        mapper.mapFromEntity(language)
    }

    override suspend fun update(obj: Language) =
        databaseWriter.loggedWrite(logger, { "Error in update for language: $obj" }) {
            languageDao.update(mapper.mapToEntity(obj))
        }

    override suspend fun delete(obj: Language) =
        databaseWriter.loggedWrite(logger, { "Error in delete for language: $obj" }) {
            languageDao.delete(mapper.mapToEntity(obj))
        }

    override suspend fun getTranslation(sourceLanguage: Language, targetLanguage: Language): Translation =
        logger.loggedRead(
            { "Could not get translation for these languages: ${sourceLanguage.slug} -> ${targetLanguage.slug}." }
        ) {
            val translation = translationDao
                .fetch(sourceLanguage.id, targetLanguage.id)
                ?: throw NullPointerException("Translation not found")

            translationMapper.mapFromEntity(translation, sourceLanguage, targetLanguage)
        }

    // Not logged, as before.
    override suspend fun getAllTranslations(): List<Translation> = withContext(Dispatchers.IO) {
        translationDao.fetchAll()
            .map {
                val source = mapper
                    .mapFromEntity(languageDao.fetchById(it.sourceFk)!!)
                val target = mapper
                    .mapFromEntity(languageDao.fetchById(it.targetFk)!!)
                translationMapper.mapFromEntity(it, source, target)
            }
    }

    override suspend fun insertTranslation(translation: Translation): Int =
        databaseWriter.loggedWrite(logger, { "Error in insert for translation: $translation" }) {
            val existing = translationDao.fetch(translation.source.id, translation.target.id)
            if (existing != null) {
                existing.modifiedTs = translation.modifiedTs?.toString()
                translationDao.update(existing)
                existing.id
            } else {
                translationDao.insert(translationMapper.mapToEntity(translation))
            }
        }

    override suspend fun updateTranslation(translation: Translation) =
        databaseWriter.loggedWrite(logger, { "Error in update translation: $translation" }) {
            translationDao.update(translationMapper.mapToEntity(translation))
        }

    override suspend fun deleteTranslation(translation: Translation) =
        databaseWriter.loggedWrite(logger, { "Error in delete translation: $translation" }) {
            translationDao.delete(translationMapper.mapToEntity(translation))
        }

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
