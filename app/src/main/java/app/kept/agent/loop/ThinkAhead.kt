package app.kept.agent.loop

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Think ahead: Kept looks at each new thing the user adds (a reminder, an appointment in a document, a note about
 * something coming up) and asks itself whether there is one thing they'll probably need to do or know before it that
 * nobody wrote down, like fasting before a blood test (agent-v2.md §3.9).
 *
 * The principle: **noticing is the model's to do on its own; acting needs the user's tap.** The model decides by
 * itself whether anything is worth saying (most of the time nothing is); what it says is a question, and the only
 * thing it can offer is a reminder the user confirms in Ask.
 *
 * These are the plain parts, tested on the JVM: which items to think about, the instruction the model gets, and
 * reading its answer. [LoopRunner] seals the instruction (names become tokens), sends it to cloud Gemini (Gemini 4
 * Hydrogen by default) and records it in the ledger.
 */
object ThinkAhead {
    /** One thing to think about. [key] is stable for the item; [at] is when it happens, if known. */
    data class Item(val key: String, val what: String, val at: LocalDateTime?, val describe: String)

    /** What the model said: a [question] and [why], or nothing ([say] false); optionally a reminder to offer. */
    data class Thought(val say: Boolean, val question: String = "", val why: String = "", val remindTitle: String? = null,
                       val remindAt: LocalDateTime? = null)

    /** How far ahead an item may be and still be thought about. */
    const val DAYS_AHEAD = 30L
    /** The most items one plan sends to think about (each is one cloud request). */
    const val MAX_PER_PLAN = 5

    private val WHEN = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy 'at' HH:mm", Locale.UK)

    /** A reminder (an open to-do with a time). */
    data class Todo(val id: Long, val text: String, val dueAt: LocalDateTime?)
    /** An appointment a document mentions, with the start of the document's text. */
    data class DocAppointment(val noteId: Long, val what: String, val at: LocalDateTime, val type: String?, val title: String?, val text: String)
    /** A note the user wrote, and the future time it mentions (null if none). */
    data class Note(val id: Long, val text: String, val written: LocalDateTime, val mentions: LocalDateTime?)

    /**
     * Returns the items worth thinking about now: reminders and document appointments in the next [DAYS_AHEAD] days,
     * and notes from the last 3 days that mention a time ahead. Items already thought about, reminders Kept itself
     * suggested ([ownTitles]), and anything past are left out.
     *
     * @param thought Keys of items already thought about.
     * @param ownTitles Titles of reminders Think ahead offered (lower case), so Kept never thinks about its own suggestions.
     * @param limit The most items returned, e.g. [MAX_PER_PLAN].
     * @return At most [limit] items, soonest first. Empty if nothing new is ahead.
     */
    fun items(todos: List<Todo>, docs: List<DocAppointment>, notes: List<Note>, now: LocalDateTime,
              thought: Set<String>, ownTitles: Set<String>, limit: Int = MAX_PER_PLAN): List<Item> {
        val until = now.plusDays(DAYS_AHEAD)
        fun ahead(t: LocalDateTime?) = t != null && t.isAfter(now) && t.isBefore(until)
        val fromTodos = todos.filter { ahead(it.dueAt) && it.text.trim().lowercase() !in ownTitles }.map { t ->
            Item("todo:${t.id}:${t.dueAt}", t.text.trim(), t.dueAt, "A reminder they set: \"${t.text.trim()}\", on ${t.dueAt!!.format(WHEN)}.")
        }
        val fromDocs = docs.filter { ahead(it.at) }.map { d ->
            Item("appt:${d.noteId}:${d.at}", d.what, d.at,
                "An appointment in a document they kept (${d.type ?: "document"}${d.title?.let { ", \"$it\"" } ?: ""}): \"${d.what}\" on ${d.at.format(WHEN)}. " +
                    "The document says:\n\"\"\"\n${d.text.trim().take(DOC_CHARS)}\n\"\"\"")
        }
        val fromNotes = notes.filter { ahead(it.mentions) && it.written.isAfter(now.minusDays(3)) }.map { n ->
            Item("note:${n.id}:${n.text.hashCode()}", n.text.trim().take(60), n.mentions,
                "A note they wrote on ${n.written.format(WHEN)}:\n\"\"\"\n${n.text.trim().take(NOTE_CHARS)}\n\"\"\"")
        }
        return (fromTodos + fromDocs + fromNotes).filter { it.key !in thought }.distinctBy { it.key }
            .sortedBy { it.at }.take(limit)
    }

    private const val DOC_CHARS = 900
    private const val NOTE_CHARS = 700

    /**
     * Returns the instruction for the model about [item], at [now]. The caller seals it before it leaves the phone.
     */
    fun prompt(item: Item, now: LocalDateTime, zone: String): String = """
        You help one person get ready for what's coming. Below is one thing they just added to their assistant.

        Decide whether there is ONE thing they will probably need to do or know BEFORE it that is easy to forget and that
        the item does not already say. For example: a blood test may need fasting; a flight needs a valid passport and
        online check-in; a birthday needs a present; an exam needs ID; a dinner booking may need confirming.

        Rules:
        - Most things need nothing. If there's nothing useful and non-obvious, or the item already covers it, say nothing.
        - Ask, don't tell: one short question to them, e.g. "Did the clinic say to fast before it?". No medical, legal
          or financial advice beyond asking.
        - Words in square brackets like [PERSON_1] are names hidden for privacy: don't guess who they are. In your
          question, say it in plain words ("the blood test", "the clinic", "your friend") rather than repeating them.
        - If a reminder would help, give a short title for it and a time before the item, after now.

        Answer with JSON only:
        {"say": true or false, "question": "...", "why": "one short sentence", "remind_title": "..." or null,
         "remind_at": "YYYY-MM-DDTHH:MM" or null}

        Now: ${now.format(WHEN)} ($zone).
        The thing: ${item.describe}
    """.trimIndent()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val TOKEN = Regex("\\[[A-Z]+_\\d+]")

    /**
     * Returns the hidden-name tokens in [answer] that weren't in what was [sent], e.g. "[ORG_9]". Kept drops a question
     * that has one rather than guess which name it means. Empty if every token was sent.
     */
    fun unknownTokens(answer: String, sent: String): Set<String> =
        TOKEN.findAll(answer).map { it.value }.filter { it !in sent }.toSet()

    /**
     * Reads the model's answer about [item].
     *
     * @return The thought; [Thought.say] false for "nothing", for an empty question, or for an answer that isn't JSON.
     *   A reminder time that isn't after [now] and before the item is dropped (the question stays).
     */
    fun parse(text: String, item: Item, now: LocalDateTime): Thought {
        val body = text.substringAfter('{', "").substringBeforeLast('}', "").let { if (it.isBlank()) return Thought(false) else "{$it}" }
        val o = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return Thought(false)
        fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotBlank() && it != "null" }
        val say = (o["say"] as? JsonPrimitive)?.booleanOrNull ?: false
        val question = s("question")
        if (!say || question == null) return Thought(false)
        val at = s("remind_at")?.let { runCatching { LocalDateTime.parse(it.take(16)) }.getOrNull() }
            ?.takeIf { it.isAfter(now) && (item.at == null || it.isBefore(item.at)) }
        val title = s("remind_title")?.take(80)
        return Thought(true, question.take(200), s("why")?.take(200).orEmpty(), title.takeIf { at != null }, at.takeIf { title != null })
    }
}
