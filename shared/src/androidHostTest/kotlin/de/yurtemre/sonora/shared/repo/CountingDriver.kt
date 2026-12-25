package de.yurtemre.sonora.shared.repo

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.util.concurrent.atomic.AtomicInteger

/** The app's SQLite driver, counting how often the SELECTs that [counts] picks are run and how many rows they read. */
internal class CountingDriver(private val counts: (String) -> Boolean) : SQLiteDriver {
    private val real = BundledSQLiteDriver()
    val runs = AtomicInteger()
    val rows = AtomicInteger()

    override fun open(fileName: String): SQLiteConnection {
        val connection = real.open(fileName)
        return object : SQLiteConnection by connection {
            override fun prepare(sql: String): SQLiteStatement {
                val statement = connection.prepare(sql)
                return if (sql.startsWith("SELECT") && counts(sql)) Counted(statement) else statement
            }
        }
    }

    private inner class Counted(private val statement: SQLiteStatement) : SQLiteStatement by statement {
        private var running = false
        override fun step(): Boolean {
            if (!running) { running = true; runs.incrementAndGet() }
            return statement.step().also { if (it) rows.incrementAndGet() }
        }
        override fun reset() { running = false; statement.reset() }
    }
}
