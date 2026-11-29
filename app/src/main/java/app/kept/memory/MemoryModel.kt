package app.kept.memory

import android.os.SystemClock
import app.kept.core.ai.AiClient
import app.kept.core.ai.AiResult
import app.kept.core.ai.fillPrompt

// What memory sends to Gemini Nano: extraction (the library's prompt) and finding names before a cloud call.

/** Memory's own prompt (extraction uses the memory library's prompt). */
object MemoryPrompts {
    /** Lists the names in a text, so they can be replaced by tokens before the text goes to the cloud. */
    fun spotNames(text: String): String = fillPrompt("""
        List every proper name in the text below: people, places, organisations (companies, shops, schools, clinics), and other named things (products, pets, events).
        Copy each name exactly as it is written. Include every name, even one mentioned in passing.
        Do not list ordinary words, dates, amounts, or the writer ("I", "me", "my").

        Text: {{text}}
    """, "text" to text)
}

/**
 * Memory extraction with Gemini Nano (raw message text, so ONLY_ON_DEVICE), as structured output.
 *
 * @param prompt The memory library's extraction prompt followed by the message.
 * @return What Nano found, in the library's answer shape; empty lists if it found nothing.
 * @throws app.kept.core.ai.AiException If Nano is busy, out of quota, unavailable or refuses, after short retries.
 */
suspend fun AiClient.memoryExtract(prompt: String): AiResult<MemExtraction> {
    val t0 = SystemClock.elapsedRealtime()
    // At temperature 0 a safety refusal (ErrorCode 11) comes back the same every time: retrying only spends quota.
    return onDevice(AiClient.Nano.EXACT, AiClient.Retry.BUSY) { m ->
        val r = m.generateObject(MemExtraction.firebaseAISchema(), prompt)
        AiResult(r.getObject() ?: MemExtraction(), AiClient.sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
    }
}

/**
 * Lists the names in a text with Gemini Nano (raw text, so ONLY_ON_DEVICE), before the text is redacted for the cloud.
 *
 * @param text The new text, e.g. "My sister Anna lives in Hove."
 * @return The names Nano found with their kind (person, place, org, other); empty if it found none.
 * @throws app.kept.core.ai.AiException If Nano is busy, out of quota, unavailable or refuses, after short retries.
 */
suspend fun AiClient.spotNames(text: String): AiResult<SpottedNames> {
    val t0 = SystemClock.elapsedRealtime()
    return onDevice(AiClient.Nano.EXACT, AiClient.Retry.BUSY) { m ->
        val r = m.generateObject(SpottedNames.firebaseAISchema(), MemoryPrompts.spotNames(text))
        AiResult(r.getObject() ?: SpottedNames(), AiClient.sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
    }
}
