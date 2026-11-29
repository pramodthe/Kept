package app.kept.agent.tasks

import app.kept.core.ai.AiClient
import app.kept.core.ai.AiException
import app.kept.core.data.KeptDatabase
import app.kept.core.data.LedgerItem
import app.kept.core.privacy.CloudPayload
import app.kept.core.privacy.ConsentLevel
import app.kept.core.privacy.Rehydrator

/**
 * Runs a [TextTask] on a text: Gemini Nano on the phone first; cloud Gemini only when the user taps for it, with the
 * names in their notes hidden before it goes and put back on the phone after, and the request in the privacy ledger.
 */
class TextTaskAgent(private val db: KeptDatabase, private val ai: AiClient) {
    sealed interface Result {
        /** [cloud]: written by cloud Gemini (names hidden, then restored here); otherwise by Gemini Nano on the phone. */
        data class Done(val text: String, val cloud: Boolean) : Result
        /** Nano can't do it here; [why] says so, and the card offers the cloud. */
        data class NeedsCloud(val why: String) : Result
        data class Failed(val why: String) : Result
    }

    /** On the phone. Too long for Nano, or Nano failed or came back empty → [Result.NeedsCloud]. */
    suspend fun onDevice(r: TextTask.Request, text: String): Result {
        if (text.length > TextTask.NANO_MAX_CHARS) return Result.NeedsCloud("This is too long for Gemini Nano on the phone.")
        return try {
            val out = TextTask.clean(ai.onDeviceText(TextTask.prompt(r, text)).value)
            if (out.isBlank()) Result.NeedsCloud("Gemini Nano didn't manage this on the phone.") else Result.Done(out, cloud = false)
        } catch (e: AiException) {
            Result.NeedsCloud("Gemini Nano couldn't do this on the phone just now.")
        } catch (e: Exception) {
            Result.NeedsCloud("Gemini Nano isn't available on this phone right now.")
        }
    }

    /** In the cloud, after the user tapped: sealed (names hidden, leak checks), ledgered, then names put back. */
    suspend fun inCloud(r: TextTask.Request, text: String): Result {
        val scope = app.kept.core.privacy.CloudScope.current()
        val outcome = CloudPayload.seal(TextTask.prompt(r, text), scope, ConsentLevel.ONE_ITEM)
        val payload = (outcome as? CloudPayload.Outcome.Sealed)?.payload ?: run {
            val b = outcome as CloudPayload.Outcome.Blocked
            db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "text_task", consentLevel = "-", model = ai.cloudModel, payloadText = "",
                payloadBytes = b.redactedPreview.length, responseBytes = 0, assertionReportJson = b.report.toJson(), status = "blocked"))
            return Result.Failed("Kept stopped this before sending: ${b.report.failures.joinToString()}")
        }
        val id = db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "text_task", consentLevel = "one_item", model = ai.cloudModel,
            payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0, assertionReportJson = payload.report.toJson(), status = "pending"))
        return try {
            val out = ai.cloudText(payload).value
            db.ledger().finalize(id, "sent", payload.text, out.length, ai.lastCloudModel)
            val back = TextTask.clean(Rehydrator.apply(out, payload.map))
            if (back.isBlank()) Result.Failed("Cloud Gemini came back empty") else Result.Done(back, cloud = true)
        } catch (e: AiException) {
            db.ledger().fail(id, ai.lastCloudModel.ifBlank { ai.cloudModel })
            Result.Failed(if (e.failure == app.kept.core.ai.AiFailure.QUOTA) "Cloud Gemini's free quota is used up for now" else "Cloud Gemini couldn't do it just now")
        }
    }
}
