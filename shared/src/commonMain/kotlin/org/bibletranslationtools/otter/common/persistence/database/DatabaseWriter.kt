package org.bibletranslationtools.otter.common.persistence.database

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.persistence.database.dao.DaoProvider

/**
 * The one queue every database write in the app goes through. SQLDelight transactions are bound to
 * the thread that began them, so [write] runs its block as one transaction on a dispatcher that runs
 * one task at a time: writes never overlap and run in the order they were submitted.
 *
 * Never wait on the queue from inside a write: the queue is busy running the waiting block.
 *
 * Bind it as a singleton: two instances would be two queues.
 */
class DatabaseWriter(
    private val database: DaoProvider,
    private val queue: CoroutineDispatcher = defaultDispatcher()
) {

    /** Runs [block] as one transaction on the queue and returns its result. */
    suspend fun <T> write(block: () -> T): T = withContext(queue) { runOnQueue(block) }

    /**
     * [write] for blocking code. Called from a write block, it runs [block] there and then, inside
     * the running transaction, instead of waiting for a turn it would never get.
     */
    fun <T> writeBlocking(block: () -> T): T =
        if (isOnQueue()) {
            database.transactionResult(block)
        } else {
            kotlinx.coroutines.runBlocking { write(block) }
        }

    /** True while the calling thread is running a write block on the queue. */
    private fun isOnQueue(): Boolean = onQueue.get() == true

    private fun <T> runOnQueue(block: () -> T): T {
        val outer = onQueue.get()
        onQueue.set(true)
        try {
            return database.transactionResult(block)
        } finally {
            if (outer == null) onQueue.remove() else onQueue.set(outer)
        }
    }

    private companion object {
        /** Thread-local because a queued block is plain blocking code that runs on one thread. */
        val onQueue = ThreadLocal<Boolean>()

        @OptIn(ExperimentalCoroutinesApi::class)
        fun defaultDispatcher(): CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
    }
}
