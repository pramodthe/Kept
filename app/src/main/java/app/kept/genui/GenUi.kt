package app.kept.genui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * One component of a card.
 *
 * @property id Unique within its screen, e.g. "p0".
 * @property component A name from Kept's A2UI catalogue, e.g. "LabReport".
 * @property path The record it shows, e.g. "d.lab"; null for a Heading.
 * @property title An optional short title; for a Heading, its text.
 */
data class Part(val id: String, val component: String, val path: String?, val title: String?)

/**
 * Turns the parts of a card and their data into A2UI v0.9 messages for Kept's component catalogue.
 *
 * The phone owns the data and lays the card out itself: a part only refers to a record in a [Dataset]. Used for
 * health, lab-report and medicine cards ([HealthSurface], [LabSurface], [MedSurface]).
 */
object GenUiEngine {
    /** A card ready to draw: its A2UI messages, in order. */
    data class Screen(val messages: List<String>)

    /**
     * Builds the A2UI messages for a card: the parts stacked in a column, top to bottom.
     *
     * @param parts The components to show, e.g. listOf(Part("p0", "LabReport", "d.lab", null)).
     * @param d The records the parts refer to.
     * @return Three messages: createSurface, updateDataModel (the data, before the components), updateComponents.
     */
    fun compile(parts: List<Part>, d: Dataset): List<String> {
        val sid = "genui-${System.nanoTime()}"
        val comps = mutableListOf<JsonObject>(buildJsonObject {
            put("id", "root"); put("component", "Column"); put("children", JsonArray(parts.map { JsonPrimitive(it.id) }))
        })
        parts.forEach { p ->
            comps += buildJsonObject {
                put("id", p.id); put("component", p.component)
                p.path?.let { put("data", buildJsonObject { put("path", "/" + it.removePrefix("d.").replace('.', '/')) }) }
                p.title?.let { put("title", it) }
            }
        }
        fun msg(kind: String, body: JsonObject) = buildJsonObject { put("version", "v0.9"); put(kind, body) }.toString()
        return listOf(
            msg("createSurface", buildJsonObject { put("surfaceId", sid); put("catalogId", app.kept.genui.KeptCatalog.ID) }),
            msg("updateDataModel", buildJsonObject { put("surfaceId", sid); put("value", d.root) }),
            msg("updateComponents", buildJsonObject { put("surfaceId", sid); put("components", JsonArray(comps)) }),
        )
    }
}
