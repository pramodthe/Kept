package app.kept.memory

import app.kept.core.privacy.NameSpotter

/**
 * "Who is Priya?", answered on the phone straight from the context graph: what memory knows about that person, each
 * fact with the exact words it came from. No model and no network, so it is instant, works offline and sends nothing.
 *
 * Only questions about a person memory knows come here; anything else (or a name memory doesn't know) goes to the
 * memory agent as before.
 */
object WhoIs {
    private val ASKS = Regex("^\\s*(?:who(?:'s| is| was)|whos|tell me about)\\s+(.+?)\\s*\\??\\s*$", RegexOption.IGNORE_CASE)

    /**
     * Returns the name [question] asks about, e.g. "Priya" for "Who is Priya?"; null if it isn't a who-is question.
     * "Who is my sister?" gives "my sister", which matches only if memory knows that alias.
     */
    fun asks(question: String): String? =
        ASKS.find(question.replace('’', '\''))?.groupValues?.get(1)?.trim()?.trimEnd('?', '.', '!')?.takeIf { it.isNotBlank() && it.length <= 40 }

    /**
     * Returns [name] as it should read: a person or place learned from a voice note in lower case ("aunt carol") gets
     * capitals ("Aunt Carol"); anything else is kept as stored.
     */
    fun display(name: String, type: String?): String =
        if (type in setOf("PERSON", "LOCATION") && name == name.lowercase()) name.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        else name

    /** A person in memory: [name] as stored, and what else they are called. */
    data class Person(val name: String, val aliases: List<String>)

    /** One fact: "[source] [type] [target]", with the [quote] it came from. */
    data class Fact(val source: String, val type: String, val target: String, val quote: String?)

    /**
     * Returns the people in [people] that [asked] names: by name or alias, ignoring case, or by the name a learned
     * sentence opener hides ("Paid Priya" is Priya).
     */
    fun matches(asked: String, people: List<Person>): List<Person> {
        val a = asked.trim().removePrefix("the ").lowercase()
        return people.filter { p ->
            p.name.equals(a, true) || p.aliases.any { it.equals(a, true) } || NameSpotter.tidy(p.name, "person")?.equals(a, true) == true
        }
    }

    /**
     * Returns the answer, e.g. "Priya: your best friend.\n• Priya knows you: “Priya is my best friend”".
     *
     * @param asked The name as asked, e.g. "Priya".
     * @param who The matching people, from [matches]; their facts are listed together.
     * @param facts Every current fact in memory.
     * @return The answer; null if memory knows nothing about them (then the memory agent answers instead).
     */
    fun answer(asked: String, who: List<Person>, facts: List<Fact>): String? {
        val names = who.map { it.name.lowercase() }.toSet()
        // A relation word learned as a person ("sister") names nobody: its facts say nothing.
        fun nobody(n: String) = ' ' !in n.trim() && app.kept.core.privacy.Redactor.isGeneric(n.trim())
        val about = facts.filter { (it.source.lowercase() in names || it.target.lowercase() in names) && !nobody(it.source) && !nobody(it.target) }
            // Facts with the person as subject first, then facts with a quote.
            .sortedWith(compareBy({ it.source.lowercase() !in names }, { it.quote.isNullOrBlank() }))
        if (about.isEmpty()) return null
        val display = who.firstOrNull { it.name.equals(asked, true) }?.name ?: NameSpotter.tidy(who.first().name, "person") ?: who.first().name
        val also = who.flatMap { it.aliases }.map { it.trim() }.filter { it.isNotBlank() && !it.equals(display, true) }.distinctBy { it.lowercase() }
        val head = display + if (also.isNotEmpty()) ": your ${also.take(2).joinToString(", ")}." else "."
        // One line per fact as it reads ("Priya" and "Paid Priya" are both Priya), the quoted one kept when there are two.
        val rendered = about.map { f -> "${person(f.source, names, display)} ${verb(f.type)} ${person(f.target, names, display)}" to f.quote?.trim()?.takeIf { it.isNotBlank() } }
            .groupBy { it.first.lowercase() }.values.map { same -> same.firstOrNull { it.second != null } ?: same.first() }
        if (rendered.isEmpty()) return null
        val lines = rendered.take(MAX).joinToString("\n") { (sentence, quote) ->
            "• " + sentence + (quote?.let { q -> ": “${q.take(90)}${if (q.length > 90) "…" else ""}”" } ?: "")
        }
        val more = if (rendered.size > MAX) "\n…and ${rendered.size - MAX} more in Memory." else ""
        return "$head\n$lines$more"
    }

    private const val MAX = 6

    // The user is "you"; the person asked about goes by the name as asked ("Priya", not "Paid Priya").
    private fun person(name: String, asked: Set<String>, display: String) = when {
        name.equals("user", true) -> "you"
        name.lowercase() in asked -> display
        else -> name
    }

    // "SIBLING_OF" → "sibling of", "RESIDES_AT" → "lives at".
    private fun verb(type: String) = when (type.uppercase()) {
        "RESIDES_AT", "LIVES_IN", "LIVES_AT" -> "lives at"
        "WORKS_AT", "EMPLOYED_BY" -> "works at"
        "KNOWS" -> "knows"
        else -> type.lowercase().replace('_', ' ')
    }
}
