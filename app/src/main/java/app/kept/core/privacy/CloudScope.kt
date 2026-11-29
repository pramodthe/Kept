package app.kept.core.privacy

/**
 * The names to hide before anything goes to the cloud: every person, place and organisation Kept's memory knows,
 * and every name found in the user's notes.
 *
 * One place for every cloud feature to ask, so none of them keeps its own idea of what a name is. The app sets
 * [source] at start-up (from memory); until then, and in unit tests, there are no names.
 */
object CloudScope {
    /** Where the names come from. Set once by the app. */
    @Volatile var source: suspend () -> List<ScopeEntity> = { emptyList() }

    /**
     * Returns the names to hide right now, longest first.
     *
     * @throws Exception If memory can't be read. Callers must then not send: an empty list would mean sending names
     *     as they are.
     */
    suspend fun current(): List<ScopeEntity> = source()

    /**
     * Builds the list from the names found in notes and the entities in memory.
     *
     * @param spotted Names found in the user's words, e.g. NameSpotter.Name("Hove", "place").
     * @param entities Memory's entities as (name, stored type, aliases), e.g. ("Anna", "PERSON", ["sister"]).
     * @return One entry per name (first spelling wins), longest first. People, places and organisations always; an
     *     event or thing only if it is written with a capital or a digit ("Dyson", not "peanuts"). An alias that is
     *     an ordinary word ("sister") is left out, so the word itself stays readable.
     */
    fun build(spotted: List<NameSpotter.Name>, entities: List<Triple<String, String, List<String>>>): List<ScopeEntity> {
        val byKey = LinkedHashMap<String, ScopeEntity>()
        fun proper(s: String) = s.any { it.isUpperCase() || it.isDigit() }
        for ((name, stored, aliases) in entities) {
            if (!NameSpotter.canBeName(name)) continue
            val type = when (stored.uppercase()) { "PERSON" -> "person"; "LOCATION" -> "place"; "ORGANIZATION" -> "org"; else -> "thing" }
            if (name.length < 2 || name.equals("user", true) || (type == "thing" && !proper(name))) continue
            val kept = aliases.map { it.trim() }.filter { NameSpotter.canBeName(it) && proper(it) && !Redactor.isGeneric(it) }
            byKey.putIfAbsent(name.lowercase(), ScopeEntity(0, type, name, (listOf(name) + kept).distinct()))
        }
        // A word learned as a name by mistake ("in", "of") would hide that word everywhere: never a name.
        for (n in spotted) if (NameSpotter.canBeName(n.text)) byKey.putIfAbsent(n.text.lowercase(), ScopeEntity(0, n.type, n.text, listOf(n.text)))
        return byKey.values.sortedByDescending { it.canonical.length }.mapIndexed { i, e -> e.copy(id = -1L - i) }
    }
}
