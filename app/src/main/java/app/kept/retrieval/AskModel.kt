package app.kept.retrieval

import android.os.SystemClock
import app.kept.core.ai.AiClient
import app.kept.core.ai.AiResult
import app.kept.core.ai.fillPrompt
import app.kept.core.privacy.CloudPayload
import com.google.firebase.ai.annotations.Generable
import com.google.firebase.ai.annotations.Guide
import kotlinx.serialization.Serializable

// What Ask sends to Gemini: reading the question, and answering it from numbered sources.

/** Ask's prompts, versioned (design.md §6.5). */
object AskPrompts {
    const val PARSE_VERSION = "parse.v1"

    fun parse(today: String, question: String): String = fillPrompt("""
        Today is $today. Read the user's question about their own diary and fill the fields.
        Resolve relative times ("last month", "in September", "this week") to dates using today.
        Leave timeStart and timeEnd null when the question does not mention a time.

        Question: {{question}}
    """, "question" to question)

    const val ANSWER_VERSION = "answer.v10"
    const val NOT_FOUND = "NOT_FOUND"

    /**
     * Answer prompt (design.md §6.5). Sources and question are already redacted: people and places appear
     * as tokens like [PERSON_1]; the answer must keep those tokens unchanged so they can be restored on-device.
     */
    fun answer(today: String, question: String, sources: String, context: String = ""): String = fillPrompt("""
        You answer questions about the user's own diary using ONLY the numbered sources below. Today is $today.
        Rules:
        - Use only facts stated in the sources. Never guess or add outside knowledge.
        - Cite every claim with its source number in square brackets, like [1] or [2][3].
        - Tokens such as [PERSON_n], [PLACE_n] or [PHONE_n] (n is a number) stand for real names and details hidden for privacy.
          Treat them as the real value, use them in your answer, and copy them exactly as written.
        - "You" in a source means the user.
        - Answer in 1 to 3 short sentences, addressed to the user as "you". Give the answer only.
        - If the sources do not answer the question, reply exactly: $NOT_FOUND

        {{context}}Sources:
        {{sources}}

        Question: {{question}}
    """, "sources" to sources, "question" to question, "context" to context)
}

@Serializable
@Generable(description = "A structured reading of the user's question about their own diary")
data class ParsedQuery(
    @Guide(description = "Names of people, places, organizations or things in the question, exactly as written")
    val entities: List<String> = emptyList(),
    @Guide(description = "Start of the time range the question asks about, as YYYY-MM-DD, or null if none")
    val timeStart: String? = null,
    @Guide(description = "End of the time range the question asks about, as YYYY-MM-DD, or null if none")
    val timeEnd: String? = null,
    @Guide(description = "One of: recall_fact, recall_decision, people, commitments, money, period_summary")
    val intent: String = "recall_fact",
    @Guide(description = "2 to 6 important search words from the question, lowercase")
    val keywords: List<String> = emptyList(),
) {
    companion object
}

/** Question → ParsedQuery. Raw question text, so ONLY_ON_DEVICE (design.md §6.1). */
suspend fun AiClient.parse(today: String, question: String): AiResult<ParsedQuery> {
    val t0 = SystemClock.elapsedRealtime()
    return onDevice(retry = AiClient.Retry.NONE) { m ->
        val r = m.generateObject(ParsedQuery.firebaseAISchema(), AskPrompts.parse(today, question))
        AiResult(r.getObject() ?: ParsedQuery(), AiClient.sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
    }
}

/**
 * Answer over numbered sources. The route can fall back to the cloud, so it only accepts a [CloudPayload]
 * (redacted + leak-checked); there is no overload that takes raw text.
 */
suspend fun AiClient.answer(payload: CloudPayload): AiResult<String> {
    val t0 = SystemClock.elapsedRealtime()
    return onDevice(AiClient.Nano.PREFER_ON_DEVICE, firstWaitMs = 2_000) { m ->
        val r = m.generateContent(payload.text)
        AiResult(r.text?.trim().orEmpty(), AiClient.sourceOf(r.inferenceSource), SystemClock.elapsedRealtime() - t0)
    }
}
