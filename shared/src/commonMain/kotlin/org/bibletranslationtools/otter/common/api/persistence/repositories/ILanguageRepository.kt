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

import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.workbook.Translation

interface ILanguageRepository : IRepository<Language> {
    suspend fun insert(language: Language): Int
    suspend fun insertAll(languages: List<Language>): List<Int>
    suspend fun upsertAll(languages: List<Language>)
    suspend fun updateRegions(languages: List<Language>)
    suspend fun getBySlug(slug: String): Language
    suspend fun getGateway(): List<Language>
    suspend fun getAvailableGatewaySources(): List<Language>
    suspend fun getTargets(): List<Language>
    suspend fun getTranslation(sourceLanguage: Language, targetLanguage: Language): Translation
    suspend fun getAllTranslations(): List<Translation>
    suspend fun insertTranslation(translation: Translation): Int
    suspend fun updateTranslation(translation: Translation)
    suspend fun deleteTranslation(translation: Translation)
}
