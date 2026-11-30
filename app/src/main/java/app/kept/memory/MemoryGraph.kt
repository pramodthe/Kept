package app.kept.memory

import app.kept.core.privacy.NameSpotter
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate

/**
 * Memory's graph as Kept's cards read it: the people, places and things memory knows, and the facts between them,
 * each with the day it holds from, the user's own words, and the note it came from.
 *
 * Built from relate-memory's graph data (the same data the memory viewer draws) with [parse]. Pure, so it is
 * unit-tested; reading the memory file is [NoteMemory.graph]'s job.
 *
 * @property entities Everything memory knows by name, the user included (marked [Entity.you]).
 * @property facts Every fact, current and replaced; see [Fact.current].
 */
class MemoryGraph(val entities: List<Entity>, val facts: List<Fact>) {
    /**
     * Something memory knows by name.
     *
     * @property type PERSON, LOCATION, ORGANIZATION, EVENT or OBJECT.
     * @property aliases What else the user calls it, e.g. "best friend".
     * @property you True for the user themself.
     */
    data class Entity(val id: String, val name: String, val type: String, val aliases: List<String>, val you: Boolean)

    /**
     * One fact: "[source] [type] [target or value]".
     *
     * @property from The day it holds from (or was said), if memory has one.
     * @property current False if it ended or a later fact replaced it.
     * @property replacedBy The id of the fact that replaced it, if any.
     * @property quote The user's own words it came from, if memory kept them.
     * @property noteId The Kept note it was learned from, if it came from a note.
     */
    data class Fact(
        val id: String, val type: String, val source: String, val target: String?, val value: String?, val from: LocalDate?,
        val current: Boolean, val replacedBy: String?, val quote: String?, val noteId: Long?,
    )

    private val byId = entities.associateBy { it.id }
    private val factById = facts.associateBy { it.id }

    /** The user, if memory knows who they are. */
    val you: Entity? = entities.firstOrNull { it.you }

    /** Returns the entity with [id]; null if there is none. */
    fun entity(id: String?): Entity? = id?.let { byId[it] }

    /** Returns the fact with [id]; null if there is none. */
    fun fact(id: String?): Fact? = id?.let { factById[it] }

    /**
     * The people memory knows, the user left out, each once under the name it reads as ("Paid Priya" is Priya).
     * A relation word learned as a person ("sister") is not a person.
     */
    val people: List<Entity> by lazy {
        // A name learned from a sentence's opening verb that names no one ("Told") is not a person.
        entities.filter { it.type == "PERSON" && !it.you && !generic(it.name) && NameSpotter.tidy(it.name, "person") != null }
            .distinctBy { display(it).lowercase() }
    }

    private val shown = HashMap<String, String>()

    /** Returns how [e] reads: "You" for the user, the tidied name for a person, capitals for a lower-case name. */
    fun display(e: Entity): String = shown.getOrPut(e.id) {
        when {
            e.you -> "You"
            e.type == "PERSON" -> WhoIs.display(NameSpotter.tidy(e.name, "person") ?: e.name, e.type)
            else -> WhoIs.display(e.name, e.type)
        }
    }

    private val byShownName by lazy { entities.groupBy({ display(it).lowercase() }, { it.id }).mapValues { it.value.toSet() } }

    /** Returns the name of the entity with [id] as it reads; null if there is none. */
    fun nameOf(id: String?): String? = entity(id)?.let(::display)

    /** Every entity that reads as [e] does (the same person learned twice, e.g. "Priya" and "Paid Priya"). */
    fun same(e: Entity): Set<String> = byShownName[display(e).lowercase()] ?: setOf(e.id)

    /** Returns the facts about [e] (as source or target), current ones only unless [all], newest first. */
    fun factsOf(e: Entity, all: Boolean = false): List<Fact> {
        val ids = same(e)
        return facts.filter { (it.source in ids || it.target in ids) && (all || it.current) }
            .sortedByDescending { it.from ?: LocalDate.MIN }
    }

    /**
     * Returns [f] as a sentence, e.g. "Priya booked tickets", "You live at Brighton".
     *
     * @return The sentence; null if its source is unknown.
     */
    fun sentence(f: Fact): String? {
        val source = nameOf(f.source) ?: return null
        val target = entity(f.target)?.let { if (it.you) "you" else display(it) } ?: f.value?.takeIf { it.isNotBlank() } ?: return null
        return "$source ${verb(f.type, source == "You")} $target"
    }

    /**
     * Returns the people named in [text], by name or alias as whole words, ignoring case, in the order [text] names
     * them. A name inside a longer one is the longer one's: "Aunt Carol" is not also "Carol". Empty if none.
     */
    fun peopleIn(text: String): List<Entity> {
        val t = text.lowercase()
        val hits = people.mapNotNull { p ->
            (listOf(display(p)) + aliasesOf(p).filter { ' ' in it || !generic(it) }).filter { it.length >= 2 }
                .mapNotNull { n -> Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(n.lowercase()) + "(?![\\p{L}\\p{N}])").find(t)?.range }
                .maxByOrNull { it.last - it.first }?.let { p to it }
        }
        return hits.filter { (_, r) -> hits.none { (_, o) -> o.first <= r.first && o.last >= r.last && o.last - o.first > r.last - r.first } }
            .sortedBy { it.second.first }.map { it.first }
    }

    /** Returns what the user calls [e], across every entry that reads as [e], e.g. ["best friend"]. Empty if nothing. */
    fun aliasesOf(e: Entity): List<String> =
        same(e).mapNotNull { entity(it) }.flatMap { it.aliases }.map { it.trim() }.filter { it.isNotBlank() && !it.equals(display(e), true) }
            .distinctBy { it.lowercase() }

    /**
     * Returns the shortest chain of current facts from [a] to [b]: each step the entity reached and how it connects
     * to the one before, e.g. [(Priya, ""), (Daniel, "knows")]. Null if they aren't connected within [maxSteps].
     */
    fun path(a: Entity, b: Entity, maxSteps: Int = 4): List<Pair<Entity, String>>? {
        val start = same(a); val goal = same(b)
        val edges = facts.filter { it.current && it.target != null }
        val prev = HashMap<String, Pair<String, String>>()
        var frontier = start.toList(); val seen = start.toMutableSet()
        repeat(maxSteps) {
            val next = mutableListOf<String>()
            for (id in frontier) for (f in edges) {
                val other = when (id) { f.source -> f.target!!; f.target -> f.source; else -> continue }
                if (!seen.add(other)) continue
                prev[other] = id to verb(f.type, false)
                if (other in goal) {
                    val steps = mutableListOf<Pair<Entity, String>>()
                    var cur = other
                    // A fact can name an entity memory dropped (no name): then there is no path to show.
                    while (cur !in start) { val (p, how) = prev.getValue(cur); steps += (entity(cur) ?: return null) to how; cur = p }
                    steps += (entity(cur) ?: return null) to ""
                    return steps.reversed()
                }
                next += other
            }
            frontier = next
        }
        return null
    }

    companion object {
        private val NOTE = Regex("note-(\\d+)")

        /** Returns the graph in relate-memory's graph data [g] ("entities" and "facts"). Unreadable entries are left out. */
        fun parse(g: JsonObject): MemoryGraph {
            fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
            fun day(s: String?) = s?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
            val entities = (g["entities"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { e ->
                val id = e.str("id") ?: return@mapNotNull null
                Entity(id, e.str("name") ?: return@mapNotNull null, e.str("type").orEmpty(),
                    (e["aliases"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank) },
                    (e["you"] as? JsonPrimitive)?.booleanOrNull == true)
            }
            val facts = (g["facts"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { f ->
                Fact(f.str("id") ?: return@mapNotNull null, f.str("type").orEmpty(), f.str("source") ?: return@mapNotNull null,
                    f.str("target"), f.str("value"), day(f.str("validFrom")) ?: day(f.str("saidAt")),
                    f.str("validUntil") == null && f.str("ended") == null && f.str("replacedBy") == null, f.str("replacedBy"),
                    f.str("quote"), f.str("chat")?.let { NOTE.find(it)?.groupValues?.get(1)?.toLongOrNull() })
            }
            return MemoryGraph(entities, facts)
        }

        /**
         * Returns a fact type as words: "RESIDES_AT" → "lives at", "PARTICIPATED_IN" → "took part in"; [you] picks
         * the form for "You" ("You live at"). Unknown types are their own words, e.g. "FRIEND_OF" → "friend of".
         */
        fun verb(type: String, you: Boolean = false): String = when (type.uppercase()) {
            "RESIDES_AT", "LIVES_IN", "LIVES_AT" -> if (you) "live at" else "lives at"
            "WORKS_AT", "EMPLOYED_BY" -> if (you) "work at" else "works at"
            "KNOWS" -> if (you) "know" else "knows"
            "LIKES" -> if (you) "like" else "likes"
            "USES" -> if (you) "use" else "uses"
            "OWNS" -> if (you) "own" else "owns"
            "PLANS_TO_VISIT" -> if (you) "plan to visit" else "plans to visit"
            "PARTICIPATED_IN" -> "took part in"
            "LOCATED_AT" -> "at"
            "OCCURRED_AT" -> "happened at"
            "HEADQUARTERS_AT" -> "based at"
            "RELATED_TO" -> "linked to"
            else -> type.lowercase().replace('_', ' ')
        }

        // A relation word learned as a person ("sister") names nobody.
        private fun generic(n: String) = ' ' !in n.trim() && app.kept.core.privacy.Redactor.isGeneric(n.trim())
    }
}
