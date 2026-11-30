package app.kept.memory

import android.util.Log
import app.kept.AppGraph
import io.github.pramodthe.relatememory.Memory

/**
 * Debug builds only: checks short-term memory (conversations, messages, their order and their searchable pieces)
 * against relate-memory's design, in a scratch memory file, so the user's memory is never touched.
 *
 * Creates three sessions with the library's own `addMessage`, then logs every node and link they made, what the
 * library's reads return, and what search finds. Tag "KeptSTM". Started with
 * `adb shell am start -n app.kept/.MainActivity --ez stm_check true`.
 */
object ShortTermCheck {
    private const val TAG = "KeptSTM"
    private const val USER = "stm-user"

    private val SESSIONS = linkedMapOf(
        "s-alpha" to listOf(
            "user" to "Hi, I'm Pramod. I work at a construction company.",
            "assistant" to "Nice to meet you, Pramod.",
            "user" to "My dream is to work at Google as an AI researcher.",
            "assistant" to "That's a great goal.",
        ),
        "s-beta" to listOf(
            "user" to "The spare key is under the blue pot by the back door.",
            "assistant" to "Got it.",
        ),
        "s-gamma" to listOf(
            "user" to "Yesterday I went to the Sydney AI Builders meetup at 3 Little Queen St. We talked about DeepSeek. " +
                "Then I had dinner with Priya near the station. She recommended a ramen place called Ippudo.",
        ),
    )

    /** Builds the scratch memory, then logs what it holds. */
    suspend fun run(graph: AppGraph) {
        val dir = graph.context.cacheDir
        dir.listFiles { f -> f.name.startsWith("stm-check") }?.forEach { it.deleteRecursively() }
        val file = java.io.File(dir, "stm-check.rl")
        log("scratch file: ${file.path}")
        val m = Memory.open(file.path, llm = graph.memoryModel, embedder = GemmaMemoryEmbedder(graph.embedder))
        try {
            val st = m.client.shortTerm
            for ((session, messages) in SESSIONS) for ((role, text) in messages) {
                val t0 = System.nanoTime()
                val msg = st.addMessage(USER, session, role, text)
                log("add $session $role → id=${msg.id} position=${msg.position} at=${msg.createdAt} (%.1f s)".format((System.nanoTime() - t0) / 1e9))
            }
            nodes(m)
            reads(m)
            similarity(m, GemmaMemoryEmbedder(graph.embedder), graph.embedder)
            log("memory's minimum score for search: 0.6 (MemoryConfig default; Kept passes no config)")
            search(m)
        } catch (e: Exception) {
            Log.w(TAG, "check failed", e)
        } finally {
            runCatching { m.close() }
        }
        log("done")
    }

    /**
     * Logs what the user's real memory holds, read only: node and link counts, every conversation with its messages in
     * order (embedding and pieces), then the long-term side: entities, facts with the words that stated them,
     * mentions and preferences. Started with `--ez memory_inspect true`.
     */
    suspend fun inspect(graph: AppGraph) = graph.memory.use { m ->
        log("== memory inspect ==")
        q(m, "labels", "MATCH (n) RETURN labels(n) AS label, count(n) AS n")
        q(m, "relationships", "MATCH ()-[r]->() RETURN type(r) AS type, count(r) AS n")
        q(m, "conversations", "MATCH (u:User)-[:HAS_CONVERSATION]->(c:Conversation) OPTIONAL MATCH (c)-[:HAS_MESSAGE]->(x:Message) " +
            "RETURN u.id AS user, c.session_id AS session, c.next_position AS next, count(x) AS messages")
        q(m, "first messages", "MATCH (c:Conversation)-[:FIRST_MESSAGE]->(x:Message) RETURN c.session_id AS session, x.position AS position")
        q(m, "messages", "MATCH (c:Conversation)-[:HAS_MESSAGE]->(x:Message) OPTIONAL MATCH (x)-[:HAS_CHUNK]->(k:Chunk) " +
            "RETURN c.session_id AS session, x.position AS pos, x.role AS role, x.content AS content, x.embedding IS NULL AS noEmbedding, " +
            "count(k) AS pieces ORDER BY session, pos")
        q(m, "message order", "MATCH (c:Conversation)-[:HAS_MESSAGE]->(a:Message)-[:NEXT_MESSAGE]->(b:Message) " +
            "RETURN c.session_id AS session, a.position AS from, b.position AS to ORDER BY session, from")
        q(m, "entities", "MATCH (e:Entity) RETURN e.name AS name, e.type AS type, e.aliases AS aliases")
        q(m, "facts", "MATCH (s:Entity)-[:SUBJECT_OF]->(f:Fact) OPTIONAL MATCH (f)-[:OBJECT]->(o:Entity) " +
            "RETURN s.name AS subject, f.type AS type, o.name AS object, f.value AS value, f.valid_until AS until")
        q(m, "stated by", "MATCH (x:Message)-[st:STATES]->(f:Fact) RETURN x.content AS message, f.type AS fact, st.evidence AS evidence")
        q(m, "mentions", "MATCH (x:Message)-[:MENTIONS]->(e:Entity) RETURN x.content AS message, e.name AS entity")
        q(m, "preferences", "MATCH (u:User)-[:HAS_PREFERENCE]->(p:Preference) RETURN p.category AS category, p.text AS text")
        log("== end ==")
    }

    // Every label and relationship type with counts, then each kind of node and link, generically.
    private fun nodes(m: Memory) {
        q(m, "labels", "MATCH (n) RETURN labels(n) AS label, count(n) AS n")
        q(m, "relationships", "MATCH ()-[r]->() RETURN type(r) AS type, count(r) AS n")
        q(m, "users", "MATCH (u:User) RETURN u AS user")
        q(m, "user → conversation", "MATCH (u:User)-[r]->(c:Conversation) RETURN type(r) AS rel, c AS conversation")
        q(m, "conversation → message", "MATCH (c:Conversation)-[r]->(x:Message) RETURN type(r) AS rel, x AS message")
        q(m, "message → message", "MATCH (a:Message)-[r]->(b:Message) RETURN type(r) AS rel, a.content AS from, b.content AS to")
        q(m, "message → chunk", "MATCH (x:Message)-[r]->(k:Chunk) RETURN type(r) AS rel, x.content AS message, k AS chunk")
        q(m, "other links from messages", "MATCH (x:Message)-[r]->(o) WHERE NOT o:Message AND NOT o:Chunk RETURN type(r) AS rel, labels(o) AS to, count(*) AS n")
    }

    // What the library's own reads return.
    private fun reads(m: Memory) {
        val st = m.client.shortTerm
        log("listConversations: " + st.listConversations(USER).joinToString(" | "))
        for (s in SESSIONS.keys) {
            log("getConversation($s): " + st.getConversation(USER, s).joinToString(" | ") { "${it.position}:${it.role}:${it.content.take(40)}" })
            log("getLast($s, 2): " + st.getLast(USER, s, 2).joinToString(" | ") { "${it.position}:${it.role}" })
        }
    }

    // The embedder alone: each query's raw cosine similarity to every message, highest first. Search drops a message
    // only when its similarity is below memory's minimum score, so this shows whether the embedder can tell apart.
    private suspend fun similarity(m: Memory, embedder: GemmaMemoryEmbedder, gemma: app.kept.retrieval.GemmaEmbedder) {
        val rows = m.client.db.run("MATCH (x:Message) RETURN x.content AS content, x.embedding AS embedding")
        val messages = rows.mapNotNull { r -> (r["embedding"] as? List<*>)?.map { (it as Number).toDouble() }?.let { r["content"].toString() to it } }
        fun cos(a: List<Double>, b: List<Double>): Double {
            var d = 0.0; var na = 0.0; var nb = 0.0
            for (i in a.indices) { d += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
            return d / (Math.sqrt(na) * Math.sqrt(nb))
        }
        for (query in QUERIES) {
            val asDocument = embedder.embedMany(listOf(query)).first().map { it.toDouble() }
            val asQuery = gemma.embedQuery(query).map { it.toDouble() }
            for ((how, q) in listOf("document prompt" to asDocument, "query prompt" to asQuery))
                log("cosine ($how) \"$query\": " + messages.map { (c, e) -> c to cos(q, e) }.sortedByDescending { it.second }
                    .joinToString(" | ") { (c, v) -> "%.2f %s".format(v, c.take(24)) })
        }
    }

    private val QUERIES = listOf("where is 3 little street", "where is the spare key", "what is my dream job", "which ramen place was recommended")

    // Search by meaning across sessions, as the memory agent does.
    private suspend fun search(m: Memory) {
        for (query in QUERIES) {
            val r = runCatching { m.search(query, USER, limit = 3) }.onFailure { log("search \"$query\" failed: $it") }.getOrNull() ?: continue
            log("search \"$query\": " + r.messages.joinToString(" | ") { "${it.sessionId} (score %.2f): ${it.message.content.take(50)}".format(it.score) })
        }
    }

    private fun q(m: Memory, what: String, cypher: String) {
        val rows = runCatching { m.client.db.run(cypher) }.onFailure { log("$what: query failed: ${it.message?.take(160)}") }.getOrNull() ?: return
        log("$what: ${rows.size} row(s)")
        rows.take(40).forEach { row -> log("  " + row.entries.joinToString(", ") { (k, v) -> "$k=${show(v)}" }) }
    }

    // A value as it reads in the log: an embedding is its length, long text is cut.
    private fun show(v: Any?): String = when (v) {
        null -> "null"
        is Map<*, *> -> v.entries.joinToString(", ", "{", "}") { (k, x) -> "$k=${show(x)}" }
        is List<*> -> if (v.size > 8 && v.all { it is Number }) "[${v.size} numbers]" else v.joinToString(", ", "[", "]") { show(it) }
        is FloatArray -> "[${v.size} floats]"
        is DoubleArray -> "[${v.size} doubles]"
        is String -> if (v.length > 70) "\"${v.take(67)}…\"" else "\"$v\""
        else -> v.toString().let { if (it.length > 120) it.take(117) + "…" else it }
    }

    private fun log(s: String) = Log.i(TAG, s)
}
