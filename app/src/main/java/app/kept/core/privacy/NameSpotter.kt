package app.kept.core.privacy

/**
 * Finds the names in a new text before it can go to the cloud, so each one is replaced by a token first.
 *
 * Two sources: the names Gemini Nano lists on the phone, and a rule that catches every capitalised word inside a
 * sentence, in case Nano misses one. A name the rule over-catches ("Monday" is excluded, an unusual capitalised word
 * is not) only costs the cloud a little context; a name that is missed would leave the phone.
 */
object NameSpotter {
    /** One name found in a text. [type] is "person", "place", "org" or "name" (unknown kind). */
    data class Name(val text: String, val type: String)

    private val WORD = Regex("[\\p{L}][\\p{L}\\p{N}'’\\-]*")
    private val SENTENCE_END = setOf('.', '!', '?', ':', ';', '\n')
    /** Capitalised words that are not names: the writer, days, months and common abbreviations. */
    private val NOT_NAMES = setOf(
        "i", "i'm", "i’m", "i've", "i’ve", "i'll", "i’ll", "i'd", "i’d", "ok", "tv", "am", "pm", "gp", "nhs", "uk", "usa", "us",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december",
        "christmas", "easter", "mr", "mrs", "ms", "dr", "prof",
    )
    /** Ordinary words, written in capitals or not ("IN", "OF", "The"): never a name on their own. */
    private val QUESTION_WORDS = setOf("which", "what", "where", "who", "whom", "whose", "when", "why", "how")
    private val ORDINARY = setOf(
        "a", "an", "the", "and", "or", "but", "nor", "so", "yet", "of", "in", "on", "at", "to", "by", "for", "from", "with",
        "into", "onto", "over", "under", "about", "after", "before", "as", "is", "are", "was", "were", "be", "been", "it",
        "its", "this", "that", "these", "those", "there", "here", "not", "no", "yes", "all", "any", "some", "each", "now",
        "then", "than", "if", "when", "where", "who", "what", "which", "why", "how", "do", "does", "did", "has", "have",
        "had", "he", "she", "they", "them", "his", "her", "their", "our", "your", "you", "we", "me", "my", "up", "down",
        "out", "off", "via", "per",
    )

    /**
     * Returns true if [text] can be a name: two letters or more, not an ordinary word such as "in" or "The" on its own,
     * and no ordinary word written in capitals inside it ("IN Japan"). For names learned earlier, e.g. words picked
     * up from a fact label like "LOCATED_IN".
     */
    fun canBeName(text: String): Boolean {
        val t = text.trim()
        if (t.length < 2 || t.lowercase() in ORDINARY) return false
        // "Which country", "What time": a question's opening words are never a name.
        if (t.substringBefore(' ').lowercase() in QUESTION_WORDS) return false
        // "IN Japan": an ordinary word in capitals came from a label or a shouted word, not from a name.
        return t.split(Regex("\\s+")).none { w -> w.length >= 2 && w == w.uppercase() && w.lowercase() in ORDINARY }
    }

    /**
     * Returns the capitalised words and runs of words that stand inside a sentence, e.g. "Hotel Granvia" and "Anna"
     * in "My sister Anna booked the Hotel Granvia". Each once, in order, typed "name".
     *
     * A capitalised word that opens a sentence is taken only when it continues into a run ("Kyoto Station is big" gives
     * "Kyoto Station"), because any sentence starts with a capital. Countries written as abbreviations (UK, USA) and
     * days and months are left out. Empty if there are none.
     */
    fun capitalised(text: String): List<Name> {
        val out = LinkedHashSet<String>()
        val run = mutableListOf<String>()
        var runOpensSentence = false
        var lastEnd = 0
        fun flush() {
            // A lone word that opens a sentence is just a sentence start; a run of two or more is a name.
            if (run.isNotEmpty() && !(runOpensSentence && run.size == 1)) out += run.joinToString(" ")
            run.clear()
        }
        for (m in WORD.findAll(text)) {
            val gap = text.substring(lastEnd, m.range.first)
            val opens = lastEnd == 0 || gap.any { it in SENTENCE_END }
            val word = m.value.removeSuffix("'s").removeSuffix("’s")
            // Part of an identifier such as a fact label ("LOCATED_IN") is not a name.
            val inLabel = text.getOrNull(m.range.first - 1) == '_' || text.getOrNull(m.range.last + 1) == '_'
            val capital = word.first().isUpperCase() && word.lowercase() !in NOT_NAMES && word.length >= 2 &&
                word.lowercase() !in ORDINARY && !inLabel
            // A run continues only across plain spaces: "Anna, Tom" are two names.
            if (run.isNotEmpty() && (gap.any { !it.isWhitespace() } || !capital)) flush()
            if (capital) {
                if (run.isEmpty()) runOpensSentence = opens
                run += word
            }
            lastEnd = m.range.last + 1
        }
        flush()
        return out.map { Name(it, "name") }
    }

    /**
     * Merges the names a model listed with the rule's, keeping the model's type where both found the same name.
     *
     * @param listed What Gemini Nano returned, as (name, kind) pairs, e.g. ("Anna", "person"). A name that is not in
     *     [text], is "user" or the writer, or is shorter than two letters is dropped; so is an ordinary lower-case
     *     word ("sister", "peanuts"), which Nano sometimes lists.
     * @return Every name to hide in [text], longest first. Empty if there are none.
     */
    fun merge(text: String, listed: List<Pair<String, String>>): List<Name> {
        val byKey = LinkedHashMap<String, Name>()
        for ((raw, kind) in listed) {
            val name = raw.trim().trim('"', '\'', '.', ',')
            if (!canBeName(name) || name.lowercase() in SELF || !text.contains(name, ignoreCase = true)) continue
            val type = when (kind.trim().lowercase()) {
                "person", "people" -> "person"; "place", "location" -> "place"; "org", "organisation", "organization", "company" -> "org"
                else -> "name"
            }
            // Nano also lists ordinary words ("sister", "peanuts"). A name written without a capital or a digit is kept
            // only when Nano called it a person, place or organisation and no word of it is a generic one.
            val written = text.substring(text.indexOf(name, ignoreCase = true)).take(name.length)
            val marked = written.any { it.isUpperCase() || it.isDigit() }
            if (!marked && (type == "name" || written.split(' ').any { Redactor.isGeneric(it) })) continue
            byKey.putIfAbsent(name.lowercase(), Name(written, type))
        }
        capitalised(text).forEach { byKey.putIfAbsent(it.text.lowercase(), it) }
        return byKey.values.sortedByDescending { it.text.length }
    }

    private val SELF = setOf("user", "i", "me", "my", "myself", "we", "us")
}
