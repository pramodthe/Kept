package app.kept.genui

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How a person reads in Kept: the one letter on their disc, the plain line under their name, and their memories
 * worded for their own card. Pure, so it is unit-tested.
 */
object PersonText {
    private val TITLES = setOf("dr", "mr", "mrs", "ms", "miss", "mx", "prof", "sir", "dame", "rev", "fr", "auntie", "aunt", "uncle")
    private val MONTH = DateTimeFormatter.ofPattern("MMMM", Locale.UK)
    private val MONTH_YEAR = DateTimeFormatter.ofPattern("MMM yyyy", Locale.UK)
    private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.UK)

    /** The letter on a person's disc: "Dr. Okafor" → "O", "Priya" → "P"; a title alone keeps its own letter. */
    fun initial(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val w = words.firstOrNull { it.trimEnd('.').lowercase() !in TITLES } ?: words.firstOrNull() ?: return "?"
        return w.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: w.take(1)
    }

    /**
     * How long they've been in your notes, honestly: "In 3 of your notes since August". Not "known since": the first
     * note about someone isn't when you met them.
     */
    fun line(notes: Int, first: LocalDate?, today: LocalDate = LocalDate.now()): String? {
        if (notes <= 0) return null
        if (notes == 1) return first?.let { "In one of your notes, ${it.format(DAY)}" } ?: "In one of your notes"
        val since = first?.let { if (it.year == today.year) it.format(MONTH) else it.format(MONTH_YEAR) }
        return "In $notes of your notes" + (since?.let { " since $it" } ?: "")
    }

    private val EMPTY_END = Regex("\\s+(?:occurred|took place|was held)\\.?$", RegexOption.IGNORE_CASE)

    /** A memory on its person's own card: their name is the card, so "Appointment with Dr. Okafor occurred" → "Appointment". */
    fun tidy(text: String, name: String): String {
        val withName = Regex("\\s+with\\s+" + Regex.escape(name) + "(?=$|[\\s,.;:])", RegexOption.IGNORE_CASE)
        val out = text.replace(withName, "").replace(EMPTY_END, "").trim()
        return out.ifBlank { text }.replaceFirstChar { it.uppercase() }
    }
}
