package app.kept.ui.a2ui

import app.kept.AppGraph
import app.kept.data.FactSource
import app.kept.graph.Ontology
import app.kept.graph.Relation
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Compiles A2UI v0.9 messages from the context graph (design.md §14.1). A surface plan says *which* card to show;
 * every value on it is bound here from Cypher/Room queries — nothing a model wrote is displayed as a fact.
 */
class SurfaceCompiler(private val g: AppGraph) {

    /** A person card: who they are to you, stats, typed relationships, recent memories, and how you're connected. */
    suspend fun person(entityId: Long, withPrep: Boolean = true): List<String> {
        val e = g.db.memory().entity(entityId) ?: return emptyList()
        val rels = g.contextGraph.relations(entityId)
        val facts = g.db.memory().factsForEntity(entityId)
        val self = g.db.graph().selfEntity()
        val toYou = rels.firstOrNull { it.otherId == self?.id }
        val subtitle = Regex("\"relationship\"\\s*:\\s*\"([^\"]+)\"").find(e.attributesJson)?.groupValues?.get(1)
            ?: toYou?.let { pill(it).first }
            ?: Ontology.Cls.of(e.type)?.table ?: e.type
        val path = if (self != null && self.id != entityId) g.contextGraph.pathBetween(self.id, entityId) else emptyList()
        val sid = "person-$entityId"
        val children = listOf("card") + (if (path.size > 2) listOf("path") else emptyList()) + (if (withPrep) listOf("prep") else emptyList())
        val components = mutableListOf(
            component("root", "Column") { put("children", ids(children)) },
            component("card", "PersonCard") {
                put("name", bound("/name")); put("subtitle", bound("/subtitle"))
                put("stats", bound("/stats")); put("tags", bound("/tags")); put("items", bound("/items"))
            },
        )
        if (path.size > 2) components += component("path", "PathView") {
            put("title", "How you know ${e.canonicalName}"); put("meta", "${path.size - 1} steps"); put("steps", bound("/path"))
        }
        if (withPrep) components += component("prep", "Button") {
            put("label", "Prepare me for ${e.canonicalName}"); put("emphasis", "primary")
            putJsonObject("action") { putJsonObject("event") { put("name", "prepare"); putJsonObject("context") { put("entityId", entityId) } } }
        }
        val data = buildJsonObject {
            put("name", e.canonicalName); put("subtitle", subtitle)
            put("stats", JsonArray(listOf(
                stat("Known since", month(e.firstSeen)),
                stat("Memories", facts.size.toString()),
                stat("Last seen", ago(e.lastSeen)),
            )))
            put("tags", JsonArray(rels.take(6).map { r ->
                val (label, name) = pill(r); buildJsonObject { put("label", label); put("name", name) }
            }))
            put("items", rows(facts.take(4)) { put("text", it.summary) })
            put("path", steps(path))
        }
        return surface(sid, components, data)
    }

    /** How two entities are connected (typed shortest path). */
    suspend fun path(a: Long, b: Long): List<String> {
        val ea = g.db.memory().entity(a) ?: return emptyList(); val eb = g.db.memory().entity(b) ?: return emptyList()
        val p = g.contextGraph.pathBetween(a, b)
        val title = if (p.size > 1) "${ea.canonicalName} → ${eb.canonicalName}" else "No connection found"
        return surface("path-$a-$b", listOf(
            component("root", "PathView") { put("title", title); put("meta", bound("/meta")); put("steps", bound("/steps")) },
        ), buildJsonObject { put("steps", steps(p)); put("meta", if (p.size > 1) "${p.size - 1} steps" else "") })
    }

    /** Open promises (Commitment facts), optionally only those involving one person. */
    suspend fun promises(personId: Long? = null): List<String> {
        val facts = if (personId != null) g.db.memory().factsForEntity(personId).filter { it.type == "Commitment" }
            else g.db.retrieval().factsOfType("Commitment", 8)
        val who = personId?.let { g.db.memory().entity(it)?.canonicalName }
        return surface("promises-${personId ?: "all"}", listOf(
            component("root", "PromiseList") { put("title", bound("/title")); put("meta", bound("/meta")); put("items", bound("/items")) },
        ), buildJsonObject {
            put("title", if (who != null) "Open with $who" else "You said you'd…")
            put("meta", "${facts.size.coerceAtMost(8)} open")
            put("items", rows(facts.take(8)) { put("text", it.summary.trimEnd('.')) })
        })
    }

    /** Spending in a period (default: last 90 days, else the most recent purchases). Amounts are parsed from the facts. */
    suspend fun money(start: LocalDate?, end: LocalDate?, today: LocalDate = LocalDate.now()): List<String> {
        val from = start ?: today.minusDays(90); val to = end ?: today
        var facts = g.db.retrieval().factsInRange(from.toString(), to.toString()).filter { it.type == "Purchase" }
        var meta = if (start == null) "Last 90 days" else "${day(from.toString())} – ${day(to.toString())}"
        if (facts.isEmpty() && start == null) { facts = g.db.retrieval().factsOfType("Purchase", 8); meta = "Recent" }
        // Money in (invoices, payments received) is not spending; the same purchase recorded twice (receipt photo +
        // typed note) has the same amount within two days — count it once.
        val priced = facts.filterNot { INCOME.containsMatchIn(it.summary) }
            .mapNotNull { f -> amount(f.summary)?.let { f to it } }
            .sortedBy { it.first.factDate ?: it.first.noteDate }
            .fold(mutableListOf<Pair<FactSource, Double>>()) { acc, x ->
                val d = LocalDate.parse((x.first.factDate ?: x.first.noteDate).take(10))
                if (acc.none { it.second == x.second && kotlin.math.abs(LocalDate.parse((it.first.factDate ?: it.first.noteDate).take(10)).toEpochDay() - d.toEpochDay()) <= 2 }) acc += x
                acc
            }.sortedByDescending { it.first.factDate ?: it.first.noteDate }
        val sum = priced.sumOf { it.second }
        return surface("money-$from-$to", listOf(
            component("root", "MoneySummary") {
                put("title", "Spending"); put("meta", bound("/meta")); put("hero", bound("/hero")); put("stats", bound("/stats")); put("items", bound("/items"))
            },
        ), buildJsonObject {
            put("meta", meta); put("hero", gbp(sum))
            put("stats", JsonArray(listOf(
                stat("Purchases", priced.size.toString()),
                stat("Largest", priced.maxOfOrNull { it.second }?.let(::gbp) ?: "—"),
                stat("Average", if (priced.isEmpty()) "—" else gbp(sum / priced.size)),
            )))
            put("items", rows(priced.map { it.first }) { f ->
                put("amount", gbp(priced.first { it.first == f }.second)); put("text", stripAmount(f.summary))
            })
        })
    }

    /** What happened in a period, optionally around one person. */
    suspend fun timeline(start: LocalDate, end: LocalDate, personId: Long? = null): List<String> {
        val facts = g.db.retrieval().factsInRange(start.toString(), end.toString())
            .let { fs -> if (personId == null) fs else { val mine = g.db.memory().factsForEntity(personId).map { it.id }.toSet(); fs.filter { it.id in mine } } }
            .filter { it.type != "Feeling" }.take(12)
        return surface("timeline-$start-$end-${personId ?: "all"}", listOf(
            component("root", "Timeline") { put("title", bound("/title")); put("meta", bound("/meta")); put("items", bound("/items")) },
        ), buildJsonObject {
            put("title", if (facts.isEmpty()) "Nothing recorded" else "What happened")
            put("meta", if (start == end) day(start.toString()) else "${day(start.toString())} – ${day(end.toString())}")
            put("items", rows(facts) { put("text", it.summary.trimEnd('.')) })
        })
    }

    // ------------------------------------------------------------------ formatting

    /** A relationship as a pill, from this person's side: ("Sister", "Rosa"), ("Friend", "Priya"), ("Manager", "Tom"). */
    private fun pill(r: Relation): Pair<String, String> {
        val label = when (r.predicate) {
            "family_of" -> r.qualifier ?: "family"
            "friend_of" -> "friend"
            "colleague_of" -> "colleague"
            "partner_of" -> "partner"
            "ex_partner_of" -> "ex"
            "manages" -> if (r.outgoing) "manages" else "manager"
            "works_at" -> if (r.outgoing) "works at" else "colleague"
            "client_of" -> if (r.outgoing) "client of" else "client"
            "lives_in" -> if (r.outgoing) "lives in" else "home of"
            "owns" -> if (r.outgoing) "owns" else "owned by"
            else -> r.predicate.replace('_', ' ')
        }
        // Incoming edges name the other person's role ("Rosa is his sister" → "Sister · Rosa"); an outgoing edge to
        // the user reads from the user's side ("Mum is your mother" → "Your mother").
        if (r.other == "You" && r.outgoing) return "Your ${if (r.predicate == "family_of") label else label.removeSuffix(" of")}" to ""
        return label.replaceFirstChar { it.uppercase() } to r.other
    }

    private fun steps(p: List<app.kept.graph.PathStep>) = JsonArray(p.map { s ->
        buildJsonObject { put("name", s.label); s.via?.let { put("edge", it.replace('_', ' ')) } }
    })

    private fun stat(label: String, value: String) = buildJsonObject { put("label", label); put("value", value) }

    private fun day(iso: String): String = runCatching { LocalDate.parse(iso.take(10)).format(DAY) }.getOrDefault(iso)
    private fun month(iso: String): String = runCatching { LocalDate.parse(iso.take(10)).format(MONTH) }.getOrDefault(iso)
    private fun ago(iso: String): String = runCatching {
        val d = ChronoUnit.DAYS.between(LocalDate.parse(iso.take(10)), LocalDate.now())
        when { d <= 0 -> "Today"; d == 1L -> "Yesterday"; d < 14 -> "$d days ago"; d < 60 -> "${d / 7} weeks ago"; else -> month(iso) }
    }.getOrDefault(iso)

    private fun gbp(v: Double) = if (v % 1.0 == 0.0) "£%,.0f".format(v) else "£%,.2f".format(v)

    private fun amount(text: String): Double? =
        Regex("£\\s?(\\d+(?:\\.\\d{1,2})?)|(\\d+(?:\\.\\d{1,2})?)\\s?(?:pounds|GBP)", RegexOption.IGNORE_CASE).find(text)
            ?.let { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toDoubleOrNull() }

    /** "Purchased a new kettle for 32 pounds." → "Purchased a new kettle" (the amount is shown in its own column). */
    private fun stripAmount(s: String) = s.replace(Regex("\\s*(for|at|of|costing)?\\s*(£\\s?\\d+(\\.\\d{1,2})?|\\d+(\\.\\d{1,2})?\\s?(pounds|GBP))( each)?", RegexOption.IGNORE_CASE), "")
        .trim().trimEnd('.', ',').ifBlank { s }

    private fun rows(facts: List<FactSource>, extra: JsonObjectBuilder.(FactSource) -> Unit) =
        JsonArray(facts.map { f -> buildJsonObject { put("date", day(f.factDate ?: f.noteDate)); put("note", f.noteId); put("fact", f.id); extra(f) } })

    private fun surface(sid: String, components: List<JsonObject>, data: JsonObject): List<String> = listOf(
        msg("createSurface") { put("surfaceId", sid); put("catalogId", KeptCatalog.ID) },
        msg("updateComponents") { put("surfaceId", sid); put("components", JsonArray(components)) },
        msg("updateDataModel") { put("surfaceId", sid); put("value", data) },
    )

    private fun msg(kind: String, body: JsonObjectBuilder.() -> Unit): String =
        buildJsonObject { put("version", "v0.9"); put(kind, buildJsonObject(body)) }.toString()

    private fun component(id: String, type: String, props: JsonObjectBuilder.() -> Unit): JsonObject =
        buildJsonObject { put("id", id); put("component", type); props() }

    private fun bound(path: String) = buildJsonObject { put("path", path) }
    private fun ids(list: List<String>) = JsonArray(list.map { JsonPrimitive(it) })

    private companion object {
        val INCOME = Regex("\\b(invoice[sd]?|received|earned|paid me|refund(ed)?|income|salary)\\b", RegexOption.IGNORE_CASE)
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.UK)
        val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.UK)
    }
}
