package app.kept.memory

import android.content.Context
import android.util.Log
import io.github.pramodthe.relatememory.ontology.Ontology
import io.github.pramodthe.relatememory.ontology.parseOntology

/**
 * Kept's ontology: what memory may store. It is relate-memory's "personal" ontology plus what a second brain needs to
 * know about the user themself (their name, work, field, studies, interests and goals), so "I'm an engineer" or "my
 * dream is to work for Google" become facts. The file is `assets/memory/kept-ontology.yaml`.
 */
object KeptOntology {
    const val ASSET = "memory/kept-ontology.yaml"

    /**
     * Returns Kept's ontology, read from the app's assets.
     *
     * @return The ontology; null if the file can't be read or parsed (then memory uses the library's own).
     */
    fun load(context: Context): Ontology? = runCatching { parse(context.assets.open(ASSET).bufferedReader().use { it.readText() }) }
        .onFailure { Log.w(KeptMemory.TAG, "Kept's ontology couldn't be read; memory uses the library's", it) }.getOrNull()

    /** Returns the ontology in [yaml]. Throws if it isn't a valid ontology. */
    fun parse(yaml: String): Ontology = parseOntology(yaml)
}
