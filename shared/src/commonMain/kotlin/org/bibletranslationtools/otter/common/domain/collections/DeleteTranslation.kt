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

import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.api.persistence.repositories.ILanguageRepository

/**
 * Not called by either app today; kept for the screens still being ported.
 */
class DeleteTranslation(
    private val languageRepo: ILanguageRepository
) {
    suspend fun delete(
        sourceLanguage: Language,
        targetLanguage: Language
    ) {
        val translation = languageRepo.getTranslationSuspend(sourceLanguage, targetLanguage)
        languageRepo.deleteTranslationSuspend(translation)
    }
}