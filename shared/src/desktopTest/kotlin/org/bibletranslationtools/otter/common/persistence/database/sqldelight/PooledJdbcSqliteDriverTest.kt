package org.bibletranslationtools.otter.common.persistence.database.sqldelight

import app.cash.sqldelight.TransacterImpl
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * [PooledJdbcSqliteDriver] reuses connections, and otherwise behaves as SQLDelight's
 * `JdbcSqliteDriver` did: foreign keys on every connection, a transaction on one connection, and a
 * `PRAGMA` outside a transaction leaving no state behind.
 */
class PooledJdbcSqliteDriverTest {

    private val dbFile: File = File.createTempFile("pooled-driver", ".db").also { it.delete() }
    private val url = "jdbc:sqlite:${dbFile.absolutePath}"
    private val properties = Properties().apply { put("foreign_keys", "true") }
    private val opened = mutableListOf<Connection>()
    private val driver = PooledJdbcSqliteDriver(url, properties) {
        DriverManager.getConnection(url, properties).also { synchronized(opened) { opened += it } }
    }

    init {
        driver.execute(null, "CREATE TABLE parent (id INTEGER PRIMARY KEY)", 0)
        driver.execute(
            null,
            "CREATE TABLE child (id INTEGER PRIMARY KEY, parent_fk INTEGER NOT NULL REFERENCES parent(id))",
            0
        )
        driver.execute(null, "INSERT INTO parent (id) VALUES (1)", 0)
    }

    @AfterTest
    fun cleanUp() {
        driver.close()
        synchronized(opened) { opened.forEach { it.close() } }
        File(dbFile.path).delete()
        File(dbFile.path + "-wal").delete()
        File(dbFile.path + "-shm").delete()
    }

    private fun SqlDriver.count(table: String): Long =
        executeQuery(null, "SELECT COUNT(*) FROM $table", { c -> c.next(); QueryResult.Value(c.getLong(0)!!) }, 0).value

    private fun SqlDriver.foreignKeysOn(): Boolean =
        executeQuery(null, "SELECT foreign_keys FROM pragma_foreign_keys", { c ->
            c.next(); QueryResult.Value(c.getLong(0) == 1L)
        }, 0).value

    @Test
    fun statementsOnOneThreadReuseOneConnection() {
        val before = opened.size

        repeat(200) { driver.count("parent") }

        assertEquals(before, opened.size, "every statement after the first should reuse the pooled connection")
    }

    @Test
    fun pooledConnectionsEnforceForeignKeys() {
        assertTrue(driver.foreignKeysOn())
        assertFailsWith<Exception> {
            driver.execute(null, "INSERT INTO child (id, parent_fk) VALUES (1, 99)", 0)
        }
    }

    @Test
    fun aPragmaOutsideATransactionLeavesThePooledConnectionsAsTheyWere() {
        driver.execute(null, "PRAGMA foreign_keys=OFF;", 0)

        assertTrue(driver.foreignKeysOn(), "the PRAGMA ran on a one-off connection, as every statement did before")
        assertFailsWith<Exception> {
            driver.execute(null, "INSERT INTO child (id, parent_fk) VALUES (1, 99)", 0)
        }
    }

    private val transacter = object : TransacterImpl(driver) {}

    @Test
    fun aPragmaInsideATransactionRunsOnTheTransactionsConnection() {
        val deferred = transacter.transactionWithResult {
            driver.execute(null, "PRAGMA defer_foreign_keys=ON;", 0)
            driver.executeQuery(null, "SELECT defer_foreign_keys FROM pragma_defer_foreign_keys", { c ->
                c.next(); QueryResult.Value(c.getLong(0) == 1L)
            }, 0).value
        }
        assertTrue(deferred)
    }

    @Test
    fun aRolledBackTransactionLeavesNothingAndItsConnectionIsReusable() {
        transacter.transaction {
            driver.execute(null, "INSERT INTO parent (id) VALUES (2)", 0)
            rollback()
        }

        assertEquals(1L, driver.count("parent"))
        driver.execute(null, "INSERT INTO parent (id) VALUES (3)", 0)
        assertEquals(2L, driver.count("parent"), "the connection came back in autocommit")
    }

    @Test
    fun aWriteIsSeenByEveryOtherConnection() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            // Warm several connections first, so later reads are spread over them.
            pool.invokeAll(List(8) { Callable { driver.count("parent") } })

            driver.execute(null, "INSERT INTO parent (id) VALUES (2)", 0)

            val counts = pool.invokeAll(List(16) { Callable { driver.count("parent") } }).map { it.get() }
            assertEquals(List(16) { 2L }, counts)
        } finally {
            pool.shutdown()
            pool.awaitTermination(5, TimeUnit.SECONDS)
        }
    }

    @Test
    fun noMoreThanMaxIdleConnectionsAreKept() {
        val small = PooledJdbcSqliteDriver(url, properties, maxIdle = 2) {
            DriverManager.getConnection(url, properties).also { synchronized(opened) { opened += it } }
        }
        val pool = Executors.newFixedThreadPool(6)
        try {
            val before = opened.size
            val start = java.util.concurrent.CountDownLatch(1)
            pool.invokeAll(List(6) {
                Callable {
                    start.countDown(); start.await()
                    small.executeQuery(null, "SELECT COUNT(*) FROM parent", { c ->
                        Thread.sleep(50); c.next(); QueryResult.Value(Unit)
                    }, 0)
                }
            })
            val mine = synchronized(opened) { opened.drop(before) }
            assertTrue(mine.count { !it.isClosed } <= 2, "at most maxIdle stay open once handed back")
        } finally {
            pool.shutdown()
            pool.awaitTermination(5, TimeUnit.SECONDS)
            small.close()
        }
    }

    @Test
    fun closeClosesTheIdleConnections() {
        driver.count("parent")
        val before = synchronized(opened) { opened.toList() }

        driver.close()

        assertTrue(before.all { it.isClosed })
    }
}
