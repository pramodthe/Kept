package app.kept.agent

import app.kept.ai.AiClient
import app.kept.ai.AiException
import app.kept.ai.Prompts
import app.kept.data.KeptDatabase
import app.kept.data.LedgerItem
import app.kept.privacy.CloudPayload
import app.kept.privacy.ConsentLevel
import app.kept.privacy.Redactor
import app.kept.privacy.Rehydrator
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The general agent (spec/agent-architecture.md §3.3): everyday questions that are not about the user's notes.
 * Gemini Nano answers on the phone; cloud Gemini only when the user taps for it, over a redacted, logged payload.
 * It never sees the user's notes.
 */
class GeneralAgent(private val db: KeptDatabase, private val ai: AiClient) {
    sealed interface Reply {
        data class Text(val text: String, val cloud: Boolean) : Reply
        data class Failed(val reason: String) : Reply
    }

    private fun today() = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK))

    /** Last two exchanges, so "and in French?" works. */
    private fun history(h: List<Pair<String, String>>) = h.takeLast(2).joinToString("\n") { (q, a) -> "User: $q\nKept: ${a.take(400)}" }

    suspend fun answer(message: String, recent: List<Pair<String, String>> = emptyList()): Reply = try {
        val r = ai.general(Prompts.general(message, today(), history(recent)))
        if (r.value.isBlank()) Reply.Failed("Gemini Nano didn't answer") else Reply.Text(r.value, cloud = false)
    } catch (e: AiException) { Reply.Failed("Gemini Nano is ${e.failure.name.lowercase().replace('_', ' ')} right now") }

    suspend fun answerInCloud(message: String, recent: List<Pair<String, String>> = emptyList()): Reply {
        val scope = Redactor.scopeFrom(db.retrieval().aliases())
        val outcome = CloudPayload.seal(Prompts.general(message, today(), history(recent)), scope, ConsentLevel.ONE_ITEM)
        val payload = (outcome as? CloudPayload.Outcome.Sealed)?.payload ?: run {
            val b = outcome as CloudPayload.Outcome.Blocked
            db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "general", consentLevel = "-", model = ai.cloudModel, payloadText = "",
                payloadBytes = b.redactedPreview.length, responseBytes = 0, assertionReportJson = b.report.toJson(), status = "blocked"))
            return Reply.Failed("Blocked before sending: ${b.report.failures.joinToString()}")
        }
        val id = db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "general", consentLevel = "one_item", model = ai.cloudModel,
            payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0, assertionReportJson = payload.report.toJson(), status = "pending"))
        return try {
            val r = ai.generalCloud(payload)
            db.ledger().finalize(id, "sent", payload.text, r.value.length, ai.lastCloudModel)
            Reply.Text(Rehydrator.apply(r.value, payload.map), cloud = true)
        } catch (e: AiException) {
            db.ledger().finalize(id, "failed", "", 0, ai.cloudModel)
            Reply.Failed("Gemini in the cloud is ${e.failure.name.lowercase().replace('_', ' ')}")
        }
    }
}
