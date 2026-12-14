package org.bibletranslationtools.otter.common.persistence.database.sqldelight

import app.cash.sqldelight.Query
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlPreparedStatement
import app.cash.sqldelight.driver.jdbc.JdbcDriver
import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicInteger

/**
 * A JDBC SQLite driver that keeps its connections open and reuses them.
 *
 * SQLDelight's `JdbcSqliteDriver` opens a new connection for every statement run outside a
 * transaction and closes it afterwards. Each open also makes SQLite read the schema again before
 * the first statement can be prepared. Opening a book runs a query per verse, so on a first open
 * that overhead, not the queries, took most of the ~10 seconds measured.
 *
 * Here a finished statement hands its connection back to an idle pool, and the next statement on
 * any thread takes it. As before, there is no limit on how many are open at once: a statement that
 * finds the pool empty opens another. At most [maxIdle] are kept; the rest close as they come back.
 * A transaction holds one connection from its first statement to its end, as before.
 *
 * Every pooled connection is opened with the same [properties], so it starts in the same state a
 * fresh one did. What would change that is a `PRAGMA` run outside a transaction: it sets state on
 * the connection it runs on, and before this every one ran on a connection closed straight after.
 * So those still do, on a one-off connection, and a pooled connection never carries one. Inside a
 * transaction a `PRAGMA` runs on the transaction's connection, as it always did.
 *
 * @param connect opens a connection; replaceable so tests can count opens.
 */
class PooledJdbcSqliteDriver(
    url: String,
    properties: Properties = Properties(),
    private val maxIdle: Int = DEFAULT_MAX_IDLE,
    private val connect: () -> Connection = { DriverManager.getConnection(url, properties) }
) : JdbcDriver() {

    private val idle = ConcurrentLinkedDeque<Connection>()
    private val idleCount = AtomicInteger(0)

    @Volatile
    private var closed = false

    /** Set while a statement must use a one-off connection: a `PRAGMA` outside a transaction. */
    private val oneOff = ThreadLocal<Boolean>()

    private val listeners = linkedMapOf<String, MutableSet<Query.Listener>>()

    override fun getConnection(): Connection {
        if (oneOff.get() == true) return connect()
        while (true) {
            val pooled = idle.pollFirst() ?: return connect()
            idleCount.decrementAndGet()
            // A connection closed underneath the pool is dropped rather than handed out.
            if (!pooled.isClosed) return pooled
        }
    }

    override fun closeConnection(connection: Connection) {
        if (oneOff.get() == true || closed || connection.isClosed || !connection.autoCommit) {
            connection.close()
            return
        }
        if (idleCount.incrementAndGet() > maxIdle) {
            idleCount.decrementAndGet()
            connection.close()
            return
        }
        idle.offerFirst(connection)
        // close() may have drained the pool between the check above and the offer.
        if (closed && idle.remove(connection)) {
            idleCount.decrementAndGet()
            connection.close()
        }
    }

    override fun execute(
        identifier: Int?,
        sql: String,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?
    ): QueryResult<Long> = withConnectionFor(sql) { super.execute(identifier, sql, parameters, binders) }

    override fun <R> executeQuery(
        identifier: Int?,
        sql: String,
        mapper: (SqlCursor) -> QueryResult<R>,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?
    ): QueryResult<R> = withConnectionFor(sql) { super.executeQuery(identifier, sql, mapper, parameters, binders) }

    private inline fun <T> withConnectionFor(sql: String, run: () -> T): T {
        if (transaction != null || !isPragma(sql)) return run()
        oneOff.set(true)
        try {
            return run()
        } finally {
            oneOff.remove()
        }
    }

    /** Closes the idle connections. Any still in use close when they are handed back. */
    override fun close() {
        closed = true
        while (true) {
            val connection = idle.pollFirst() ?: break
            idleCount.decrementAndGet()
            connection.close()
        }
    }

    // Query listeners, as JdbcSqliteDriver keeps them.
    override fun addListener(vararg queryKeys: String, listener: Query.Listener) {
        synchronized(listeners) {
            queryKeys.forEach { listeners.getOrPut(it) { linkedSetOf() }.add(listener) }
        }
    }

    override fun removeListener(vararg queryKeys: String, listener: Query.Listener) {
        synchronized(listeners) {
            queryKeys.forEach { listeners[it]?.remove(listener) }
        }
    }

    override fun notifyListeners(vararg queryKeys: String) {
        val toNotify = linkedSetOf<Query.Listener>()
        synchronized(listeners) {
            queryKeys.forEach { listeners[it]?.let(toNotify::addAll) }
        }
        toNotify.forEach(Query.Listener::queryResultsChanged)
    }

    internal companion object {
        /**
         * Enough for the IO dispatcher's usual concurrency on book open. Beyond it connections
         * still open on demand; they just are not kept.
         */
        const val DEFAULT_MAX_IDLE = 8

        fun isPragma(sql: String): Boolean = sql.trimStart().startsWith("PRAGMA", ignoreCase = true)
    }
}
