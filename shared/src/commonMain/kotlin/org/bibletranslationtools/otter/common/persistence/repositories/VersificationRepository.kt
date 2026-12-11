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
import org.bibletranslationtools.otter.common.domain.versification.ParatextVersification
import org.bibletranslationtools.otter.common.domain.versification.Versification
import org.bibletranslationtools.otter.common.api.persistence.IAppDirectories
import org.bibletranslationtools.otter.common.api.persistence.repositories.IVersificationRepository
import org.bibletranslationtools.otter.common.persistence.database.dao.DaoProvider
import org.bibletranslationtools.otter.common.persistence.repositories.LanguageRepository
import java.io.File
import org.bibletranslationtools.otter.common.OTTER_JSON

class VersificationRepository(
    database: DaoProvider,
    private val databaseWriter: DatabaseWriter,
    private val directoryProvider: IAppDirectories
) : IVersificationRepository {

    private val logger = LoggerFactory.getLogger(LanguageRepository::class.java)

    private val versificationDao = database.versificationDao

    // Neither is logged, as before.
    override suspend fun getVersification(slug: String): Versification? = withContext(Dispatchers.IO) {
        directoryProvider.versificationDirectory.mkdirs()
        val vrsFileName = versificationDao.fetchVersificationFile(slug)
        val vrsFile = File(directoryProvider.versificationDirectory, vrsFileName)
        OTTER_JSON.decodeFromString(ParatextVersification.serializer(), vrsFile.readText())
    }

    override suspend fun insertVersification(slug: String, path: File) {
        databaseWriter.write {
            versificationDao.upsert(slug, path.name)
        }
    }
}