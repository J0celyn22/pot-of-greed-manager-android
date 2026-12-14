package io.github.j0celyn22.potofgreedmanager

import android.database.sqlite.SQLiteDatabase
import io.github.j0celyn22.potofgreedmanager.carddata.source.SqlExecutor

/**
 * SqlExecutor over Android's SQLiteDatabase. Not compiled by the assistant (Android classes): the owner compiles it.
 * Open the database with `SQLiteDatabase.openOrCreateDatabase(file, null)` on a background thread, once, and keep it open.
 */
class AndroidSqlExecutor(private val database: SQLiteDatabase) : SqlExecutor {
    @Synchronized
    override fun execute(sql: String, vararg arguments: Any?) {
        if (sql.trimStart().startsWith("PRAGMA", ignoreCase = true)) {
            database.execSQL(sql)
            return
        }
        database.execSQL(sql, arguments.map { it ?: "" }.toTypedArray())
    }

    @Synchronized
    override fun executeBatch(sql: String, rows: List<List<Any?>>) {
        val statement = database.compileStatement(sql)
        try {
            for (row in rows) {
                statement.clearBindings()
                for ((position, value) in row.withIndex()) {
                    when (value) {
                        null -> statement.bindNull(position + 1)
                        is Long -> statement.bindLong(position + 1, value)
                        is Int -> statement.bindLong(position + 1, value.toLong())
                        else -> statement.bindString(position + 1, value.toString())
                    }
                }
                statement.executeInsert()
            }
        } finally {
            statement.close()
        }
    }

    @Synchronized
    override fun query(sql: String, vararg arguments: Any?): List<List<Any?>> {
        val cursor = database.rawQuery(sql, arguments.map { it?.toString() ?: "" }.toTypedArray())
        try {
            val rows = ArrayList<List<Any?>>()
            val columns = cursor.columnCount
            while (cursor.moveToNext()) {
                val row = ArrayList<Any?>(columns)
                for (column in 0 until columns) {
                    when (cursor.getType(column)) {
                        android.database.Cursor.FIELD_TYPE_NULL -> row.add(null)
                        android.database.Cursor.FIELD_TYPE_INTEGER -> row.add(cursor.getLong(column))
                        else -> row.add(cursor.getString(column))
                    }
                }
                rows.add(row)
            }
            return rows
        } finally {
            cursor.close()
        }
    }

    private var depth = 0

    @Synchronized
    override fun <T> transaction(block: () -> T): T {
        if (depth > 0) {
            return block()
        }
        depth++
        database.beginTransaction()
        try {
            val result = block()
            database.setTransactionSuccessful()
            return result
        } finally {
            depth--
            database.endTransaction()
        }
    }
}
