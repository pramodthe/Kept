package app.kept.graph

import android.content.Context
import android.util.Log
import com.ladybugdb.Connection
import com.ladybugdb.Database
import com.ladybugdb.LbugList
import com.ladybugdb.Value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The context graph's storage: an embedded LadybugDB (Cypher) database in app-private storage
 * (design.md §4.4). One connection, serialised by a mutex; every query is a prepared statement with
 * parameters, so names like "Daniel's" never become Cypher syntax.
 */
class GraphDb(context: Context) {
    val dir = File(context.filesDir, "graph")
    private val lock = Mutex()
    @Volatile private var db: Database? = null
    @Volatile private var conn: Connection? = null

    private fun open(): Connection {
        conn?.let { return it }
        val d = Database(dir.absolutePath)
        val c = Connection(d)
        db = d; conn = c
        SCHEMA.forEach { q -> run(c, q, emptyMap()) }
        return c
    }

    /** Executes a statement (DDL or write). */
    suspend fun exec(cypher: String, params: Map<String, Any?> = emptyMap()) = withContext(Dispatchers.IO) {
        lock.withLock { run(open(), cypher, params); Unit }
    }

    /** Runs a query and returns rows of plain Kotlin values (String, Long, Double, Boolean, LocalDate, List, null). */
    suspend fun rows(cypher: String, params: Map<String, Any?> = emptyMap()): List<List<Any?>> = withContext(Dispatchers.IO) {
        lock.withLock { run(open(), cypher, params) }
    }

    /** Several statements in one lock hold (used by the per-note sync). */
    suspend fun batch(block: suspend Batch.() -> Unit) = withContext(Dispatchers.IO) {
        lock.withLock { Batch(open()).block() }
    }

    inner class Batch(private val c: Connection) {
        fun exec(cypher: String, params: Map<String, Any?> = emptyMap()) { run(c, cypher, params) }
        fun rows(cypher: String, params: Map<String, Any?> = emptyMap()) = run(c, cypher, params)
    }

    /** Wipes the graph (Delete everything, R20). */
    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        lock.withLock {
            runCatching { conn?.close(); db?.close() }
            conn = null; db = null
            dir.deleteRecursively()
            File(dir.path + ".wal").delete()
        }
    }

    private fun run(c: Connection, cypher: String, params: Map<String, Any?>): List<List<Any?>> {
        val nonNull = params.filterValues { it != null }
        val r = if (nonNull.isEmpty()) c.query(cypher) else {
            val ps = c.prepare(cypher)
            try {
                check(ps.isSuccess) { "prepare failed: ${ps.errorMessage} — $cypher" }
                c.execute(ps, nonNull)
            } finally { ps.close() }
        }
        try {
            check(r.isSuccess) { "${r.errorMessage} — $cypher" }
            val out = ArrayList<List<Any?>>()
            val cols = r.numColumns
            while (r.hasNext()) {
                val t = r.next
                out += (0 until cols).map { unwrap(t.getValue(it)) }
                t.close()
            }
            return out
        } finally { r.close() }
    }

    private fun unwrap(v: Any?): Any? = when (v) {
        null -> null
        is Value -> if (v.isNull) null else unwrapRaw(v)
        else -> v
    }

    private fun unwrapRaw(v: Value): Any? {
        val raw: Any? = runCatching { v.getValue<Any?>() }.getOrNull()
        return when (raw) {
            is LbugList -> raw.toArray().map { unwrap(it) }
            is Value -> unwrap(raw)
            else -> raw ?: runCatching { LbugList(v).toArray().map { unwrap(it) } }.getOrNull()
        }
    }

    companion object {
        const val TAG = "KeptGraph"

        /** Generated from the Kept Life Ontology (Ontology.kt, design.md §4.4) — idempotent, run on every open. */
        val SCHEMA = Ontology.ddl()

        fun warn(msg: String, e: Throwable? = null) = Log.w(TAG, msg, e)
    }
}
