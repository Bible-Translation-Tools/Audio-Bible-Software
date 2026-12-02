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
package org.bibletranslationtools.otter.common.api.io.zip

import io.reactivex.Observable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStream

interface IFileReader : AutoCloseable {
    fun bufferedReader(filepath: String): BufferedReader

    fun stream(filepath: String): InputStream

    fun exists(filepath: String): Boolean

    fun copyDirectory(
        source: String,
        destinationDirectory: File,
        filter: (String) -> Boolean = { _ -> true }
    ): Observable<String>

    /** Suspending [copyDirectory]: copies the files and returns the paths they were copied to. */
    suspend fun copyDirectorySuspend(
        source: String,
        destinationDirectory: File,
        filter: (String) -> Boolean = { _ -> true }
    ): List<String> = withContext(Dispatchers.IO) {
        copyDirectory(source, destinationDirectory, filter).toList().await()
    }

    fun list(directory: String): Sequence<String>
}
