package app.kept.agent.general

import android.os.SystemClock
import app.kept.core.ai.AiClient
import app.kept.core.ai.AiException
import app.kept.core.ai.AiResult
import app.kept.core.ai.Source
import app.kept.core.ai.fillPrompt
import app.kept.core.privacy.CloudPayload
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend

// What the general agent sends to Gemini: everyday questions on the phone, and web search in the cloud.

/** The general agent's prompts, versioned. */
object GeneralPrompts {
    const val GENERAL_VERSION = "general.v1"

    /** The general agent: everyday questions, not about the user's notes (spec/agent-architecture.md §3.3). */
    fun general(message: String, today: String, history: String): String = fillPrompt("""
        You are Kept, a friendly assistant on the user's phone. Today is {{today}}.
        Answer the user's message directly and briefly: at most 120 words, plain sentences, no headings.
        This reply does not use the user's notes. Never invent facts about the user or the people they know; if they ask about their own life, say you can look it up in their notes.
        For health questions give general information only and suggest asking a doctor or pharmacist about their own situation.
        You cannot see live data (weather, news, prices, opening hours); if asked, say briefly that Kept can search the web for it. If you don't know, say so.
        {{history}}
        User: {{message}}
        Kept:
    """, "message" to message, "today" to today, "history" to history)

    const val WEB_VERSION = "web.v1"

    /** Web search (cloud Gemini grounded on Google Search): the user's question, redacted, plus the date and their time zone. */
    fun webSearch(message: String, today: String, zone: String, history: String): String = fillPrompt("""
        You are Kept, a friendly assistant on the user's phone. It is {{today}} in the user's time zone ({{zone}}).
        Search Google and answer with current, accurate information. Answer directly and briefly: at most 120 words, plain
        sentences, no headings, no markdown, no lists unless they ask for one. Use the user's time zone for times and
        dates unless they name another place. Some names appear as tokens like [PLACE_1] or [PERSON_1]: keep them exactly
        as written and never guess what they stand for; if the answer depends on one, say what you'd need to know.
        {{history}}
        User: {{message}}
        Kept:
    """, "message" to message, "today" to today, "zone" to zone, "history" to history)
}

/** One web page Google Search grounded an answer on. [uri] opens it (a Google redirect to the page). */
data class WebSource(val title: String, val uri: String?, val domain: String?)

/** A grounded answer: text, sources, which sentence each source supports (segment text → source indices), the widget. */
data class WebGrounded(val text: String, val sources: List<WebSource>, val supports: List<Pair<String, List<Int>>>,
                       val queries: List<String>, val widget: String?)

/**
 * Web search (Firebase AI Logic grounding with Google Search, ONLY_IN_CLOUD) over a sealed, redacted payload; the user
 * tapped for it. Returns the answer with what Google requires an app to show: the sources, which sentence each one
 * supports, and the Search suggestions widget.
 */
suspend fun AiClient.webSearch(payload: CloudPayload): AiResult<WebGrounded> {
    val t0 = SystemClock.elapsedRealtime()
    suspend fun run(modelName: String) = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
        modelName = modelName, tools = listOf(com.google.firebase.ai.type.Tool.googleSearch()),
    ).generateContent(payload.text)
    try {
        // Search quota is per model on the Gemini API: when the main model's is used up (or it's busy), try the fallback.
        val r = cloudWithFallback({ e ->
            val m = e.message.orEmpty().lowercase()
            android.util.Log.w("KeptWeb", "$cloudModel: ${e.javaClass.simpleName}: ${m.take(200)}")
            e is com.google.firebase.ai.type.QuotaExceededException || "quota" in m || "high demand" in m || "overloaded" in m || "unavailable" in m || "503" in m
        }) { run(it) }
        val g = r.candidates.firstOrNull()?.groundingMetadata
        return AiResult(WebGrounded(
            text = r.text?.trim().orEmpty(),
            sources = g?.groundingChunks.orEmpty().map { c -> WebSource(c.web?.title ?: c.web?.domain ?: "Source", c.web?.uri, c.web?.domain) },
            supports = g?.groundingSupports.orEmpty().mapNotNull { s -> s.segment.text.takeIf { it.isNotBlank() }?.let { it to s.groundingChunkIndices } },
            queries = g?.webSearchQueries.orEmpty(),
            widget = g?.searchEntryPoint?.renderedContent,
        ), Source.IN_CLOUD, SystemClock.elapsedRealtime() - t0)
    } catch (e: AiException) { throw e } catch (e: Exception) {
        android.util.Log.w("KeptWeb", "web search failed: ${e.javaClass.simpleName}: ${e.message?.take(400)}")
        throw AiException(AiClient.classify(e), e)
    }
}
