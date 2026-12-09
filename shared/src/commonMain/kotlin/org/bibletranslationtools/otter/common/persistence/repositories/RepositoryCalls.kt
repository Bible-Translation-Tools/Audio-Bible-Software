/**
 * Copyright (C) 2020-2026 Wycliffe Associates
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

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.persistence.database.DatabaseWriter
import org.slf4j.Logger

/*
 * How the repositories run a call: a read on the io dispatcher, a write as one transaction on the
 * [DatabaseWriter] queue. Either way a failure is logged with its message and rethrown, as the Rx
 * versions' doOnError did; a cancellation is not a failure, and isn't logged.
 */

internal suspend fun <T> Logger.loggedRead(message: () -> String, block: () -> T): T =
    logFailure(this, message) { withContext(Dispatchers.IO) { block() } }

internal suspend fun <T> DatabaseWriter.loggedWrite(logger: Logger, message: () -> String, block: () -> T): T =
    logFailure(logger, message) { write(block) }

internal inline fun <T> logFailure(logger: Logger, message: () -> String, block: () -> T): T =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        logger.error(message(), e)
        throw e
    }
