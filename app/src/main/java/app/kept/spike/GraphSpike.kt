package app.kept.spike

import android.content.Context
import android.os.SystemClock
import com.ladybugdb.Connection
import com.ladybugdb.Database
import com.ladybugdb.QueryResult
import java.io.File

/**
 * Task 38.0 smoke test: LadybugDB (embedded Cypher graph DB) running inside the app on Android.
 * Creates a tiny typed-relationship graph and runs a relationship lookup and a shortest-path query.
 */
class GraphSpike(private val context: Context, private val log: (String) -> Unit) {

    fun run() {
        val dir = File(context.filesDir, "graph-smoke").apply { deleteRecursively() }
        val t0 = SystemClock.elapsedRealtime()
        val db = Database(dir.absolutePath)
        val conn = Connection(db)
        log("LadybugDB opened in ${SystemClock.elapsedRealtime() - t0} ms at ${dir.name}")
        try {
            exec(conn, "CREATE NODE TABLE Person(name STRING PRIMARY KEY, kind STRING)")
            exec(conn, "CREATE REL TABLE RELATED(FROM Person TO Person, predicate STRING, qualifier STRING)")
            listOf("Maya", "Priya", "Daniel", "Rosa", "Tom", "Mum").forEach { exec(conn, "CREATE (:Person {name: '$it', kind: 'person'})") }
            listOf(
                Triple("Priya", "friend_of", "Maya" to ""), Triple("Daniel", "friend_of", "Priya" to ""),
                Triple("Rosa", "family_of", "Daniel" to "sister"), Triple("Tom", "manages", "Maya" to ""),
                Triple("Mum", "family_of", "Maya" to "mother"),
            ).forEach { (a, p, bq) ->
                exec(conn, "MATCH (a:Person {name: '$a'}), (b:Person {name: '${bq.first}'}) " +
                    "CREATE (a)-[:RELATED {predicate: '$p', qualifier: '${bq.second}'}]->(b)")
            }
            timed(conn, "Daniel's sister",
                "MATCH (d:Person {name: 'Daniel'})<-[r:RELATED {predicate: 'family_of'}]-(s:Person) WHERE r.qualifier = 'sister' RETURN s.name")
            timed(conn, "Tom → Rosa shortest path",
                "MATCH p = (a:Person {name: 'Tom'})-[:RELATED* SHORTEST 1..6]-(b:Person {name: 'Rosa'}) " +
                    "RETURN properties(nodes(p), 'name') AS people, properties(rels(p), 'predicate') AS how")
            timed(conn, "Two hops from Priya",
                "MATCH (a:Person {name: 'Priya'})-[:RELATED*1..2]-(b:Person) WHERE b.name <> 'Priya' RETURN DISTINCT b.name ORDER BY b.name")
            log("LadybugDB smoke test PASSED")
        } catch (e: Exception) {
            log("LadybugDB smoke test FAILED: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            conn.close(); db.close()
        }
    }

    private fun exec(conn: Connection, q: String) {
        val r = conn.query(q)
        try { check(r.isSuccess) { r.errorMessage } } finally { r.close() }
    }

    private fun timed(conn: Connection, label: String, q: String) {
        val t0 = System.nanoTime()
        val r: QueryResult = conn.query(q)
        try {
            check(r.isSuccess) { r.errorMessage }
            val rows = mutableListOf<String>()
            while (r.hasNext()) {
                val t = r.next
                rows += (0 until r.numColumns).joinToString(" | ") { t.getValue(it).toString() }
                t.close()
            }
            log("$label → ${rows.joinToString("; ")}  (${"%.1f".format((System.nanoTime() - t0) / 1e6)} ms)")
        } finally { r.close() }
    }
}

/** Task 38.2 check on the real memory: backfill, counts, Daniel's neighbourhood, and a Tom → Rosa path. */
suspend fun GraphSpike.real(g: app.kept.AppGraph) {
    val log = { m: String -> android.util.Log.i("Kept", m) }
    val t0 = SystemClock.elapsedRealtime()
    val n = g.contextGraph.backfillIfNeeded()
    log("graph backfill: $n notes in ${SystemClock.elapsedRealtime() - t0} ms · ${g.contextGraph.stats()}")
    val aliases = g.db.retrieval().aliases()
    fun id(name: String) = aliases.firstOrNull { it.canonicalName.equals(name, true) || it.alias.equals(name, true) }?.entityId
    val daniel = id("Daniel"); val tom = id("Tom"); val rosa = id("Rosa")
    if (daniel != null) {
        val t1 = System.nanoTime(); val hops = g.contextGraph.twoHopFacts(listOf(daniel))
        log("two-hop facts from Daniel: ${hops.size} (${hops.count { it.depth == 0 }} direct) in ${"%.1f".format((System.nanoTime() - t1) / 1e6)} ms")
    }
    if (tom != null && rosa != null) {
        val t2 = System.nanoTime(); val path = g.contextGraph.pathBetween(tom, rosa)
        log("path Tom → Rosa (${"%.1f".format((System.nanoTime() - t2) / 1e6)} ms): " +
            path.joinToString("  ") { (it.via?.let { v -> "-[$v]- " } ?: "") + it.label.take(60) })
    }
    // Ontology checks: typed relationships of "You", per-class counts, and the database refusing an edge the ontology forbids.
    g.db.graph().selfEntity()?.let { me ->
        log("You: " + g.contextGraph.relations(me.id).joinToString("; ") { r ->
            if (r.outgoing) "You -${r.predicate}-> ${r.other}" else "${r.other} -${r.predicate}${r.qualifier?.let { q -> "($q)" } ?: ""}-> You" })
    }
    val counts = app.kept.graph.Ontology.Cls.entries.map { c -> "${c.table}=" + g.graphDb.rows("MATCH (e:${c.table}) RETURN count(e)").first().first() }
    val edges = app.kept.graph.Ontology.relations.map { r -> r.table to g.graphDb.rows("MATCH ()-[x:${r.table}]->() RETURN count(x)").first().first() }
        .filter { (it.second as Number).toLong() > 0 }
    log("classes: ${counts.joinToString(", ")} · edges: ${edges.joinToString(", ") { "${it.first}=${it.second}" }}")
    val refused = runCatching { g.graphDb.exec("MATCH (a:Organization), (b:Person) WITH a, b LIMIT 1 CREATE (a)-[:FRIEND_OF]->(b)") }
    log("ontology enforcement: Organization -[FRIEND_OF]-> Person " +
        if (refused.isFailure) "REFUSED by LadybugDB: ${refused.exceptionOrNull()?.message?.take(140)}" else "was ACCEPTED (schema not enforcing!)")
}
