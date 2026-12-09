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
package org.bibletranslationtools.otter.common.domain.languages

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.api.persistence.ILanguageDataSource
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.api.persistence.repositories.ILanguageRepository
import java.io.InputStream
import org.bibletranslationtools.otter.common.OTTER_JSON
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.Serializable
import kotlin.coroutines.cancellation.CancellationException

// Imports from langnames.json
class ImportLanguages(
    private val languageRepo: ILanguageRepository,
    private val languageDataSource: ILanguageDataSource
    ) {

    private val logger = LoggerFactory.getLogger(ImportLanguages::class.java)

    /** Reads the languages in [inputStream] and saves them. */
    suspend fun import(inputStream: InputStream) {
        withContext(Dispatchers.IO) {
            logFailure("Error in ImportLanguages") {
                languageRepo.insertAll(mapLanguages(inputStream))
            }
        }
    }

    /** Reads the languages in [inputStream] and updates the regions of those already saved. */
    suspend fun updateRegions(inputStream: InputStream) {
        withContext(Dispatchers.IO) {
            logFailure("Error in updateRegions") {
                val languages = mapLanguages(inputStream)
                // Today's outcome, kept by the coroutine migration: a failed update is dropped
                // here (the repository logs it), as Completable.blockingGet() dropped it.
                try {
                    languageRepo.updateRegions(languages)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Fetches the language names at [url] and saves them. */
    suspend fun update(url: String) {
        withContext(Dispatchers.IO) {
            logFailure("Error in update languages") {
                languageRepo.upsertAll(languageDataSource.fetchLanguageNames(url))
            }
        }
    }

    /** Runs [block], logging a failure as [message] before passing it on. */
    private suspend fun logFailure(message: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error(message, e)
            throw e
        }
    }

    private fun mapLanguages(inputStream: InputStream): List<Language> {
        val languages = inputStream.bufferedReader().use {
            OTTER_JSON.decodeFromString(ListSerializer(Door43Language.serializer()), it.readText())
        }
        return languages.map { it.toLanguage() }
    }
}

@Serializable
private data class Door43Language(
    val pk: Int, // id
    val lc: String, // slug
    val ln: String, // name
    val ld: String, // direction
    val gw: Boolean, // isGateway
    val ang: String, // anglicizedName
    val lr: String // region
) {
    fun toLanguage(): Language = Language(lc, ln, ang, ld, gw, lr)
}
