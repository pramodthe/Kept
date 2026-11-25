package app.kept.extract

/**
 * How a fact's summary reads to the user. Older extractions wrote "the writer" for the user, and a note with nothing
 * in it sometimes produced a fact like "No specific event mentioned." Pure, so it is unit-tested.
 */
object FactText {
    private val EMPTY = Regex("\\b(?:no specific \\w+(?: \\w+)? mentioned|nothing (?:specific|notable|in particular)|not specified|" +
        "does not know something|no (?:details|information) (?:given|provided))\\b", RegexOption.IGNORE_CASE)

    /** A fact that says nothing about anyone's life; not shown and not sent. */
    fun isEmpty(summary: String) = summary.isBlank() || EMPTY.containsMatchIn(summary)

    /** "the writer" / "the user" → "you", at the start → "You"; "writer's" → "your". */
    fun clean(summary: String): String = summary.trim()
        .replace(Regex("^(?:the )?(?:writer|user|author|narrator)'s\\b", RegexOption.IGNORE_CASE), "Your")
        .replace(Regex("\\b(?:the )?(?:writer|user|author|narrator)'s\\b", RegexOption.IGNORE_CASE), "your")
        .replace(Regex("^(?:the )?(?:writer|user|author|narrator)\\b", RegexOption.IGNORE_CASE), "You")
        .replace(Regex("\\bthe (?:writer|user|author|narrator)\\b", RegexOption.IGNORE_CASE), "you")
        .replace(Regex("\\bYou (does|has|is|was|wants|needs|knows|feels|thinks|plans|says)\\b")) { m ->
            "You " + when (m.groupValues[1]) { "does" -> "do"; "has" -> "have"; "is" -> "are"; "was" -> "were"; else -> m.groupValues[1].removeSuffix("s") }
        }

    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }.toSet()

    /** True when the quote says what the summary already says (most of its words are in the summary): show one, not both. */
    fun quoteAddsNothing(summary: String, quote: String): Boolean {
        val q = words(quote); if (q.isEmpty()) return true
        return q.count { it in words(summary) } >= (q.size * 0.6)
    }
}
