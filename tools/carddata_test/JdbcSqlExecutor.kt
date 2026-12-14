import io.github.j0celyn22.potofgreedmanager.carddata.source.SqlExecutor
import java.sql.Connection

/** SqlExecutor over JDBC (sqlite-jdbc): for the JVM tests, and the starting point of the Desktop's executor. */
class JdbcSqlExecutor(private val connection: Connection) : SqlExecutor {
    private var depth = 0

    init {
        connection.autoCommit = true
    }

    private fun bind(statement: java.sql.PreparedStatement, arguments: List<Any?>) {
        for ((position, value) in arguments.withIndex()) {
            when (value) {
                null -> statement.setNull(position + 1, java.sql.Types.NULL)
                is Long -> statement.setLong(position + 1, value)
                is Int -> statement.setLong(position + 1, value.toLong())
                else -> statement.setString(position + 1, value.toString())
            }
        }
    }

    override fun execute(sql: String, vararg arguments: Any?) {
        connection.prepareStatement(sql).use { statement ->
            bind(statement, arguments.toList())
            statement.execute()
        }
    }

    override fun executeBatch(sql: String, rows: List<List<Any?>>) {
        connection.prepareStatement(sql).use { statement ->
            for (row in rows) {
                bind(statement, row)
                statement.addBatch()
            }
            statement.executeBatch()
        }
    }

    override fun query(sql: String, vararg arguments: Any?): List<List<Any?>> {
        connection.prepareStatement(sql).use { statement ->
            bind(statement, arguments.toList())
            statement.executeQuery().use { result ->
                val columns = result.metaData.columnCount
                val rows = ArrayList<List<Any?>>()
                while (result.next()) {
                    val row = ArrayList<Any?>(columns)
                    for (column in 1..columns) {
                        val value = result.getObject(column)
                        row.add(if (value is Int) value.toLong() else value)
                    }
                    rows.add(row)
                }
                return rows
            }
        }
    }

    override fun <T> transaction(block: () -> T): T {
        if (depth > 0) {
            return block()
        }
        depth++
        connection.autoCommit = false
        try {
            val result = block()
            connection.commit()
            return result
        } catch (error: Throwable) {
            connection.rollback()
            throw error
        } finally {
            depth--
            connection.autoCommit = true
        }
    }
}
