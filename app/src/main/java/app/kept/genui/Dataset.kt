package app.kept.genui

import kotlinx.serialization.json.JsonObject

/**
 * The data a card shows: a JSON object with one record per key, e.g. `{"lab": {...}}`. A component refers to a
 * record as `d.<key>`, e.g. "d.lab".
 */
class Dataset(val root: JsonObject)
