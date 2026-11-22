package app.kept.ui.a2ui

import app.kept.AppGraph
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Compiles A2UI v0.9 messages from the context graph (design.md §14.1). A surface plan says *which* card to show;
 * every value on it is bound here from Cypher/Room queries — nothing a model wrote is displayed as a fact.
 */
class SurfaceCompiler(private val g: AppGraph) {

    /** A person card: relationships from the graph, recent facts, how they connect to you, and actions. */
    suspend fun person(entityId: Long): List<String> {
        val e = g.db.memory().entity(entityId) ?: return emptyList()
        val sid = "person-$entityId"
        val rels = g.contextGraph.relations(entityId).map { r -> phrase(r) }
        val facts = g.db.memory().factsForEntity(entityId).take(5).map { f -> "${f.factDate ?: f.noteDate} · ${f.summary}" }
        val self = g.db.graph().selfEntity()
        val path = if (self != null && self.id != entityId) g.contextGraph.pathBetween(self.id, entityId) else emptyList()
        val steps = path.flatMapIndexed { i, s -> if (i == 0) listOf(s.label) else listOf((s.via ?: "via").replace('_', ' '), s.label) }
        val subtitle = Regex("\"relationship\"\\s*:\\s*\"([^\"]+)\"").find(e.attributesJson)?.groupValues?.get(1)
            ?: rels.firstOrNull { it.contains("You") }?.let { "Connected to you: $it" } ?: e.type

        val components = buildJsonArray {
            val rootChildren = listOf("card") + (if (steps.size > 1) listOf("path-title", "path") else emptyList()) + "prep"
            add(component("root", "Column") { put("children", ids(rootChildren)) })
            add(component("card", "PersonCard") {
                put("name", bound("/name")); put("subtitle", bound("/subtitle"))
                put("relations", bound("/relations")); put("facts", bound("/facts"))
            })
            if (steps.size > 1) {
                add(component("path-title", "Text") { put("text", "How you're connected"); put("variant", "caption") })
                add(component("path", "PathView") { put("steps", bound("/path")) })
            }
            add(component("prep", "Button") {
                put("label", "Prepare me for ${e.canonicalName}")
                putJsonObject("action") { putJsonObject("event") { put("name", "prepare"); putJsonObject("context") { put("entityId", entityId) } } }
            })
        }
        val data = buildJsonObject {
            put("name", e.canonicalName); put("subtitle", subtitle)
            put("relations", strings(rels)); put("facts", strings(facts)); put("path", strings(steps))
        }
        return listOf(
            msg("createSurface") { put("surfaceId", sid); put("catalogId", KeptCatalog.ID) },
            msg("updateComponents") { put("surfaceId", sid); put("components", components) },
            msg("updateDataModel") { put("surfaceId", sid); put("value", data) },
        )
    }

    /** "sister: Rosa", "friend of Priya", "works at Halcyon", "manager: Tom" — read from this person's side. */
    private fun phrase(r: app.kept.graph.Relation): String {
        val p = r.predicate.replace('_', ' ')
        return when {
            r.predicate == "family_of" && r.qualifier != null -> if (r.outgoing) "${r.qualifier} of ${r.other}" else "${r.qualifier}: ${r.other}"
            r.predicate == "manages" -> if (r.outgoing) "manages ${r.other}" else "manager: ${r.other}"
            r.predicate in app.kept.graph.Ontology.SYMMETRIC || r.outgoing -> "$p ${r.other}"
            else -> "${r.other} ($p)"
        }
    }

    private fun msg(kind: String, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): String =
        buildJsonObject { put("version", "v0.9"); put(kind, buildJsonObject(body)) }.toString()

    private fun component(id: String, type: String, props: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonObject =
        buildJsonObject { put("id", id); put("component", type); props() }

    private fun bound(path: String) = buildJsonObject { put("path", path) }
    private fun ids(list: List<String>) = JsonArray(list.map { JsonPrimitive(it) })
    private fun strings(list: List<String>) = JsonArray(list.map { JsonPrimitive(it) })
}
