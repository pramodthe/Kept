package app.kept.extract

import app.kept.ai.Extraction
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Turns raw model output into grounded facts (R5, design.md §6). Pure Kotlin so it is unit-testable.
 *
 * Every accepted fact must point at a span of the note: exact substring first, then a tolerant match
 * (case/punctuation/whitespace-insensitive, mapped back to original offsets). Facts that cannot be
 * located are dropped — the app never shows a fact it cannot cite.
 */
object Validator {

    val FACT_TYPES = listOf("Event", "Decision", "Commitment", "Instruction", "Feeling", "Observation", "Purchase")

    /** Words the model tends to emit as "entities" that are not people, places, orgs or named things. */
    private val ENTITY_STOPLIST = setOf(
        "sleep", "seizure", "seizures", "work", "home", "today", "tonight", "tomorrow", "yesterday", "morning",
        "afternoon", "evening", "night", "week", "weekend", "month", "year", "time", "day", "dose", "medication",
        "meds", "job", "money", "stress", "tired", "headache", "lunch", "dinner", "breakfast", "coffee", "walk",
        "meeting", "call", "email", "message", "text", "appointment", "note", "diary", "i", "me", "my", "we", "us",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october",
        "november", "december",
    )

    data class Span(val start: Int, val end: Int, val exact: Boolean)

    data class ValidFact(
        val type: String,
        val summary: String,
        val entities: List<String>,
        val span: Span,
        val quote: String,
        val date: String?,
        val due: String?,
        val reason: String?,
        val confidence: String,
        val needsReview: Boolean,
    )

    data class ValidEntity(val name: String, val type: String, val relationship: String?)

    data class Result(val facts: List<ValidFact>, val entities: List<ValidEntity>, val dropped: List<String>)

    fun validate(noteText: String, noteDate: String, x: Extraction): Result {
        val dropped = mutableListOf<String>()
        val typeByName = x.entities.associateBy({ norm(it.name) }, { it.type })

        val entities = x.entities
            .filter { e -> keepEntity(e.name, noteText).also { if (!it) dropped += "entity:${e.name}" } }
            .distinctBy { norm(it.name) }
            .map { ValidEntity(it.name.trim(), normalizeEntityType(it.type), it.relationship?.takeIf { r -> r.isNotBlank() }) }

        val seen = mutableSetOf<String>()
        val facts = x.facts.mapNotNull { f ->
            val span = locate(noteText, f.quote)
            if (span == null) { dropped += "fact(unlocatable):${f.summary}"; return@mapNotNull null }
            val key = norm(f.summary)
            if (key.isBlank() || !seen.add(key)) { dropped += "fact(duplicate):${f.summary}"; return@mapNotNull null }
            val factEntities = f.entities.filter { keepEntity(it, noteText) }.map { it.trim() }.distinctBy { norm(it) }
            var confidence = when (f.confidence.lowercase()) { "high" -> "high"; "low" -> "low"; else -> "medium" }
            if (!span.exact && confidence == "high") confidence = "medium"
            ValidFact(
                type = normalizeFactType(f.type),
                summary = f.summary.trim(),
                entities = factEntities,
                span = span,
                quote = noteText.substring(span.start, span.end),
                date = sanitizeDate(f.date, noteDate),
                due = f.due?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
                    ?.let { sanitizeDate(it, noteDate, allowFuture = true) ?: it.take(40) },
                reason = f.reason?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) },
                confidence = confidence,
                needsReview = confidence == "low",
            )
        }
        // Keep fact-only entities too (model sometimes lists them only inside facts).
        val known = entities.map { norm(it.name) }.toMutableSet()
        val extra = facts.flatMap { it.entities }.filter { known.add(norm(it)) }
            .map { ValidEntity(it, normalizeEntityType(typeByName[norm(it)] ?: "thing"), null) }
        return Result(facts, entities + extra, dropped)
    }

    // ---------- grounding ----------

    fun locate(text: String, quote: String): Span? {
        val q = quote.trim().trim('"', '\'', '“', '”')
        if (q.length < 3) return null
        val i = text.indexOf(q)
        if (i >= 0) return Span(i, i + q.length, exact = true)
        // Tolerant: compare on a normalised projection and map indices back.
        val (proj, map) = project(text)
        val pq = project(q).first.trim()
        if (pq.length < 3) return null
        val j = proj.indexOf(pq)
        if (j < 0) return null
        return Span(map[j], map[j + pq.length - 1] + 1, exact = false)
    }

    /** Lowercase, letters/digits/£$€ only, runs of anything else collapse to one space. Returns text + index map. */
    private fun project(s: String): Pair<String, IntArray> {
        val sb = StringBuilder(); val idx = ArrayList<Int>(s.length)
        var lastSpace = true
        s.forEachIndexed { i, c ->
            if (c.isLetterOrDigit() || c == '£' || c == '$' || c == '€') { sb.append(c.lowercaseChar()); idx += i; lastSpace = false }
            else if (!lastSpace) { sb.append(' '); idx += i; lastSpace = true }
        }
        return sb.toString() to idx.toIntArray()
    }

    private fun keepEntity(name: String, noteText: String): Boolean {
        val n = norm(name)
        if (n.length < 2 || n in ENTITY_STOPLIST) return false
        return project(noteText).first.contains(project(name).first.trim())
    }

    // ---------- normalisation ----------

    fun normalizeFactType(t: String): String =
        FACT_TYPES.firstOrNull { it.equals(t.trim(), ignoreCase = true) } ?: "Observation"

    fun normalizeEntityType(t: String): String = when (t.trim().lowercase()) {
        "person", "people", "friend", "family", "doctor", "colleague" -> "person"
        "place", "location", "city", "venue" -> "place"
        "organization", "organisation", "company", "org", "employer", "business", "shop", "store" -> "org"
        "medication", "medicine", "drug", "healthitem", "health item", "health", "condition" -> "health"
        "project", "work" -> "project"
        "topic" -> "topic"
        else -> "thing"
    }

    private fun sanitizeDate(d: String?, noteDate: String, allowFuture: Boolean = false): String? {
        if (d.isNullOrBlank()) return null
        return try {
            val date = LocalDate.parse(d.trim().take(10))
            val base = LocalDate.parse(noteDate)
            val ok = !date.isBefore(base.minusYears(3)) && !date.isAfter(base.plusYears(if (allowFuture) 2 else 0).plusDays(1))
            if (ok) date.toString() else null
        } catch (_: DateTimeParseException) { null }
    }

    fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()
}
