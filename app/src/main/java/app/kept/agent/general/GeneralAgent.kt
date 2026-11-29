package app.kept.agent.general

import app.kept.agent.RouterRules
import app.kept.ai.Prompts
import app.kept.core.ai.AiClient
import app.kept.core.ai.AiException
import app.kept.core.ai.WebSource
import app.kept.core.data.KeptDatabase
import app.kept.core.data.LedgerItem
import app.kept.core.privacy.CloudPayload
import app.kept.core.privacy.ConsentLevel
import app.kept.core.privacy.Redactor
import app.kept.core.privacy.Rehydrator
import app.kept.core.time.WorldClock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The general agent (spec/agent-architecture.md §3.3): everyday questions that are not about the user's notes.
 * Two tools, so it doesn't just say "I can't see live data":
 *  - the phone's clock ([WorldClock]): the time and date here or anywhere, no model, nothing sent;
 *  - Google Search (cloud Gemini with grounding, on tap): the redacted question, shown before it goes, with the sources.
 * Otherwise Gemini Nano answers on the phone. It never sees the user's notes.
 */
class GeneralAgent(private val db: KeptDatabase, private val ai: AiClient) {
    sealed interface Reply {
        /** [by]: "clock" (worked out on the phone), "nano". */
        data class Text(val text: String, val cloud: Boolean, val by: String = if (cloud) "cloud" else "nano") : Reply
        /** Needs today's information: nothing was asked of Gemini Nano, the card offers the web search. */
        data object NeedsWeb : Reply
        data class Web(val text: String, val sources: List<WebSource>, val queries: List<String>, val widget: String?) : Reply
        /** [quota]: the project's Google Search quota is used up; the card offers the search in the browser instead. */
        data class Failed(val reason: String, val quota: Boolean = false) : Reply
    }

    /** What a web search will send: the question as it leaves the phone, and names from the user's notes it hides. */
    data class WebPlan(val question: String, val hidden: List<Pair<Long, String>>, val outcome: CloudPayload.Outcome)

    private fun now() = ZonedDateTime.now()
    private fun today(n: ZonedDateTime = now()) = n.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, h:mm a", Locale.UK))

    /** Last two exchanges, so "and in French?" or "and tomorrow?" works. */
    private fun history(h: List<Pair<String, String>>) = h.takeLast(2).joinToString("\n") { (q, a) -> "User: $q\nKept: ${a.take(400)}" }

    suspend fun answer(message: String, recent: List<Pair<String, String>> = emptyList(), webAvailable: Boolean = false, h24: Boolean = false): Reply {
        WorldClock.answer(message, now(), h24)?.let { return Reply.Text(it.text, cloud = false, by = "clock") }
        if (webAvailable && RouterRules.needsWeb(message)) return Reply.NeedsWeb
        return try {
            val r = ai.general(Prompts.general(message, today(), history(recent)))
            if (r.value.isBlank()) Reply.Failed("Gemini Nano didn't answer") else Reply.Text(r.value, cloud = false)
        } catch (e: AiException) { Reply.Failed("Gemini Nano is ${e.failure.name.lowercase().replace('_', ' ')} right now") }
    }

    /**
     * The search, sealed: names Kept knows become tokens unless the user chose to include them ([include] entity ids).
     * Nothing is sent here; the card shows [WebPlan.question] and the user taps Search.
     */
    suspend fun webPlan(message: String, recent: List<Pair<String, String>> = emptyList(), include: Set<Long> = emptySet()): WebPlan {
        val all = app.kept.core.privacy.CloudScope.current()
        val scope = all.filter { it.id !in include }
        val n = now()
        val prompt = Prompts.webSearch(message, today(n), n.zone.id, history(recent))
        val outcome = CloudPayload.seal(prompt, scope, ConsentLevel.ONE_ITEM)
        val shown = Redactor.redact(message, scope).text
        val hidden = all.filter { e -> e.id !in include && (e.aliases + e.canonical).any { a ->
            a.length >= 2 && Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(a) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).containsMatchIn(message) } }
            .map { it.id to it.canonical }
        return WebPlan(shown, hidden, outcome)
    }

    suspend fun search(plan: WebPlan): Reply {
        val payload = (plan.outcome as? CloudPayload.Outcome.Sealed)?.payload ?: run {
            val b = plan.outcome as CloudPayload.Outcome.Blocked
            db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "web_search", consentLevel = "-", model = ai.cloudModel, payloadText = "",
                payloadBytes = b.redactedPreview.length, responseBytes = 0, assertionReportJson = b.report.toJson(), status = "blocked"))
            return Reply.Failed("Kept stopped this search before sending: ${b.report.failures.joinToString()}")
        }
        val id = db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "web_search", consentLevel = "one_item", model = ai.cloudModel,
            payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0, assertionReportJson = payload.report.toJson(), status = "pending"))
        return try {
            val r = ai.webSearch(payload).value
            db.ledger().finalize(id, "sent", payload.text, r.text.length, ai.lastCloudModel)
            if (r.text.isBlank()) Reply.Failed("Gemini didn't find an answer")
            else Reply.Web(Rehydrator.apply(WebText.cited(WebText.plain(r.text), r.supports), payload.map), r.sources, r.queries, r.widget)
        } catch (e: AiException) {
            db.ledger().fail(id, ai.cloudModel)
            if (e.failure == app.kept.core.ai.AiFailure.QUOTA)
                Reply.Failed("Gemini's web search has used up its quota on this app's Google AI plan, so it didn't run", quota = true)
            else Reply.Failed("Gemini's web search didn't work just now (${e.failure.name.lowercase().replace('_', ' ')})")
        }
    }
}

/** Pure text helpers for grounded answers (unit-tested). */
object WebText {
    /** Markdown the model sometimes adds anyway: bold, headings, list markers. */
    fun plain(s: String): String = s.replace(Regex("\\*\\*(.+?)\\*\\*"), "$1").replace(Regex("(?m)^#{1,6}\\s*"), "")
        .replace(Regex("(?m)^\\s*[*-]\\s+"), "• ").trim()

    /**
     * Each sentence a source supports gets its number after it ("… 18°C [1]"), the inline link Google asks for.
     * [supports]: the supported text → indices into the sources list. Text not found as written is left unmarked.
     */
    fun cited(text: String, supports: List<Pair<String, List<Int>>>): String {
        var out = text
        val done = HashSet<String>()
        for ((seg, idx) in supports.sortedByDescending { it.first.length }) {
            val s = plain(seg).trim()
            if (s.length < 4 || idx.isEmpty() || !done.add(s)) continue
            val at = out.indexOf(s).takeIf { it >= 0 } ?: continue
            val end = at + s.length
            if (Regex("^\\s?\\[\\d").containsMatchIn(out.substring(end))) continue
            out = out.substring(0, end) + " " + idx.distinct().sorted().take(3).joinToString("") { "[${it + 1}]" } + out.substring(end)
        }
        return out
    }
}
