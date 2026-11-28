package app.kept.graph

import app.kept.data.KeptDatabase
import java.time.LocalDate

/** One step of a path between two entities: an entity, or the fact that connects two entities. */
data class PathStep(val kind: String, val label: String, val via: String?)

data class Relation(val otherId: Long, val other: String, val predicate: String, val qualifier: String?, val outgoing: Boolean,
                    val validFrom: LocalDate?, val validTo: LocalDate?, val quote: String?, val noteId: Long? = null)

/**
 * The context graph as answers use it (requirements R25/R26): an entity's typed relationships, and how two entities
 * are connected. Callers depend on this interface; the implementation reads Kept's own tables.
 */
interface ContextGraph {
    /** The entity's accepted relationships, each once, earliest first. Empty if it has none. */
    suspend fun relations(entityId: Long): List<Relation>

    /** The shortest connection between two entities over relationships and shared facts (at most 10 links). Empty if none. */
    suspend fun pathBetween(a: Long, b: Long): List<PathStep>
}

/**
 * The context graph read straight from Room, which is the record. (It used to be mirrored into an embedded graph
 * database and queried there; a personal graph is small enough to walk in memory.)
 */
class RoomContextGraph(private val db: KeptDatabase) : ContextGraph {

    override suspend fun relations(entityId: Long): List<Relation> =
        db.graph().allRelations().filter { it.subjectId == entityId || it.objectId == entityId }.mapNotNull { r ->
            val outgoing = r.subjectId == entityId
            val otherId = if (outgoing) r.objectId else r.subjectId
            val other = db.memory().entity(otherId) ?: return@mapNotNull null
            Relation(otherId, other.canonicalName, r.predicate, r.qualifier?.ifBlank { null }, outgoing, date(r.validFrom), date(r.validTo), r.quote, r.noteId)
        }.sortedBy { it.validFrom }   // one row per supporting note (provenance); show each relationship once, earliest first
            .distinctBy { listOf(it.otherId, it.predicate, it.qualifier, it.outgoing) }

    override suspend fun pathBetween(a: Long, b: Long): List<PathStep> {
        val relations = db.graph().allRelations().map { GraphPaths.Link(it.subjectId, it.objectId, it.predicate) }
        val inFacts = db.graph().acceptedFactEntities().map { it.factId to it.entityId }
        return GraphPaths.shortest(a, b, relations, inFacts).map { step ->
            when (step) {
                is GraphPaths.Step.Entity -> PathStep("entity", db.memory().entity(step.id)?.canonicalName ?: "?", step.via)
                is GraphPaths.Step.Fact -> PathStep("fact", db.retrieval().facts(listOf(step.id)).firstOrNull()?.summary ?: "?", null)
            }
        }
    }

    companion object {
        fun date(s: String?): LocalDate? = s?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
    }
}

/** Shortest paths over the context graph. Pure, so it can be tested without a database. */
object GraphPaths {
    /** A typed relationship between two entities, e.g. Link(1, 2, "works_with"). */
    data class Link(val a: Long, val b: Long, val predicate: String)

    sealed interface Step {
        /** An entity on the path; [via] is the relationship that led to it ("works_with"), null for the start or after a fact. */
        data class Entity(val id: Long, val via: String?) : Step
        /** A fact that involves the entities before and after it. */
        data class Fact(val id: Long) : Step
    }

    /**
     * Finds the shortest connection from entity [a] to entity [b].
     *
     * Two entities are one link apart when a relationship joins them, and two links apart when one fact involves
     * both. Direction is ignored. A direct relationship is preferred to a shared fact.
     *
     * @param relations The typed relationships.
     * @param inFacts Which entities each fact involves, as (fact id, entity id) pairs.
     * @param maxLinks The longest path looked for, e.g. 10.
     * @return The steps from [a] to [b], both included. Empty if they are the same entity, either is unknown, or no
     *     path is short enough.
     */
    fun shortest(a: Long, b: Long, relations: List<Link>, inFacts: List<Pair<Long, Long>>, maxLinks: Int = 10): List<Step> {
        if (a == b) return emptyList()
        // Nodes are "e<id>" and "f<id>"; each neighbour comes with the relationship used, or null for a fact link.
        val next = HashMap<String, MutableList<Pair<String, String?>>>()
        fun join(x: String, y: String, via: String?) { next.getOrPut(x) { mutableListOf() } += y to via; next.getOrPut(y) { mutableListOf() } += x to via }
        relations.forEach { if (it.a != it.b) join("e${it.a}", "e${it.b}", it.predicate.lowercase()) }
        inFacts.forEach { (fact, entity) -> join("f$fact", "e$entity", null) }

        val start = "e$a"; val goal = "e$b"
        if (start !in next || goal !in next) return emptyList()
        val cameFrom = HashMap<String, Pair<String, String?>>()   // node -> (previous node, relationship used)
        val depth = hashMapOf(start to 0)
        val queue = ArrayDeque(listOf(start))
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node == goal) break
            val d = depth.getValue(node)
            if (d >= maxLinks) continue
            for ((other, via) in next[node].orEmpty()) {
                if (other in depth) continue
                depth[other] = d + 1; cameFrom[other] = node to via; queue += other
            }
        }
        if (goal !in cameFrom) return emptyList()
        val steps = ArrayDeque<Step>()
        var node = goal
        while (true) {
            val from = cameFrom[node]
            steps.addFirst(if (node.startsWith("f")) Step.Fact(node.drop(1).toLong()) else Step.Entity(node.drop(1).toLong(), from?.second))
            node = from?.first ?: break
        }
        return steps
    }
}
