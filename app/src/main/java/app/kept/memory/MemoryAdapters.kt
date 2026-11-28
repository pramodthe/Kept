package app.kept.memory

import app.kept.ai.AiClient
import app.kept.ai.AiException
import app.kept.ai.AiFailure
import app.kept.ai.MemExtraction
import app.kept.data.LedgerDao
import app.kept.data.LedgerItem
import app.kept.privacy.CloudPayload
import app.kept.privacy.ConsentLevel
import app.kept.privacy.NameSpotter
import app.kept.privacy.ScopeEntity
import app.kept.retrieval.GemmaEmbedder
import io.github.pramodthe.relatememory.providers.AssistantReply
import io.github.pramodthe.relatememory.providers.ChatMessage
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.Embedder
import io.github.pramodthe.relatememory.providers.LLMException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Kept's EmbeddingGemma (on the phone, 256 numbers per text) as the memory library's embedder.
 *
 * A memory file is tied to this embedder's [name] and size. Every text is embedded as a document, also a question:
 * the library has one method for both, while EmbeddingGemma has a separate prompt for questions.
 *
 * @param gemma Kept's embedder; its model file must be on the phone (downloaded at onboarding).
 */
class GemmaMemoryEmbedder(private val gemma: GemmaEmbedder) : Embedder {
    /** "embeddinggemma-300m@256". */
    override val name: String = gemma.modelId

    /** Returns 256. */
    override suspend fun dimensions(): Int = gemma.dims

    /**
     * Returns the vectors of [texts], e.g. listOf("I live in Hove"), in the same order, each of length 1. Empty in,
     * empty out.
     *
     * @throws LLMException If the embedding model is not on the phone yet.
     */
    override suspend fun embedMany(texts: List<String>): List<List<Double>> {
        if (texts.isEmpty()) return emptyList()
        if (!gemma.isAvailable()) throw LLMException("EmbeddingGemma is not on this phone yet")
        return texts.map { t -> gemma.embedDocument(t.ifBlank { " " }).map { it.toDouble() } }
    }
}

/**
 * Kept's models as the memory library's LLM: Gemini Nano on the phone, or cloud Gemini with names hidden.
 *
 * The library calls this once per message to extract facts, and for summaries. On the phone, extraction uses
 * structured output (Nano writes free JSON badly) and the result is handed back as the JSON the library reads. In the
 * cloud, Gemini Nano first lists the names in the new message on the phone (a rule catches capitalised words it
 * misses); then the prompt is sealed (every known name replaced by a token, leak checks) and recorded in the privacy
 * ledger, and the names are put back on the phone before the library sees the answer. If the phone can't check a
 * message for names, the message is not sent. A call made inside [OnDeviceOnly] never goes to the cloud. No tool calling: `tools` are ignored, so use
 * memory with `getContext`, not the tool-calling agent.
 *
 * @param scope The names to hide before a cloud call (the people, places and things Kept knows).
 * @param names Remembers the names found in new messages, so they stay hidden in later requests.
 * @param where Read on every call: the user's choice of extractor, e.g. `{ Where.ON_DEVICE }`.
 * @param patience How many long waits (30 s, 60 s, …) to sit through when Nano is busy or out of quota before giving
 *     up, e.g. 0 for a call the user is waiting on, 6 for a batch.
 * @param cloudModel The cloud model for memory's calls, e.g. `{ "gemini-3.8-flash" }`; null uses the app's usual one.
 * @param trace Debug only: log what each cloud request carried besides the fixed instructions. Never set in the app.
 */
class KeptChatModel(
    private val ai: AiClient,
    private val ledger: LedgerDao,
    private val scope: suspend () -> List<ScopeEntity>,
    private val names: NameBook = InMemoryNameBook(),
    private val where: () -> Where = { Where.ON_DEVICE },
    private val patience: Int = 0,
    private val trace: Boolean = false,
    private val cloudModel: () -> String? = { null },
) : ChatModel {
    /** Where memory's LLM calls run. */
    enum class Where { ON_DEVICE, CLOUD }

    /** Why the last call failed (null if it worked), so a job queue can decide when to try again. */
    @Volatile var lastFailure: AiFailure? = null
        private set

    /** The model that answered the last call, e.g. "gemini-nano" or "gemini-3.8-flash"; "" before the first call. */
    @Volatile var lastModel: String = ""
        private set

    /**
     * Returns the model's reply text for [messages], e.g. the extraction prompt (system) and one message (user).
     *
     * @param tools Ignored: neither route uses tool calling here.
     * @param temperature 0.0 with the extraction prompt selects structured extraction on the phone.
     * @return The reply; its `toolCalls` are always empty.
     * @throws LLMException When the model can't answer (busy, out of quota, unavailable, blocked before sending);
     *     the library then skips this message's facts and reports why.
     */
    override suspend fun complete(messages: List<ChatMessage>, tools: List<JsonObject>?, temperature: Double?): AssistantReply {
        val system = messages.filter { it.role == "system" }.joinToString("\n\n") { it.content }
        val rest = messages.filter { it.role != "system" }
        val text = if (rest.size == 1) rest[0].content else rest.joinToString("\n") { "${it.role}: ${it.content}" }
        // The library's extraction call: its prompt (which spells out the JSON answer) and one message, at temperature 0.
        val extraction = temperature == 0.0 && rest.size == 1 && "\"relations\"" in system && "\"entities\"" in system
        lastFailure = null
        val reply = when (if (kotlin.coroutines.coroutineContext[OnDeviceOnly] != null) Where.ON_DEVICE else where()) {
            Where.ON_DEVICE -> onDevice(system, text, extraction)
            Where.CLOUD -> inCloud(system, text, extraction)
        }
        return AssistantReply(reply)
    }

    private suspend fun onDevice(system: String, text: String, extraction: Boolean): String = patiently {
        val out = if (extraction) JSON.encodeToString(MemExtraction.serializer(), ai.memoryExtract("$system\n\n## The message\n$text").value)
            else ai.general(if (system.isEmpty()) text else "$system\n\n$text").value
        lastModel = ai.onDeviceModelName()
        out
    }

    private suspend fun inCloud(system: String, text: String, extraction: Boolean): String {
        val prompt = if (extraction) "$system\n\n$TOKEN_NOTE\n\n## The message\n$text" else if (system.isEmpty()) text else "$system\n\n$text"
        // The new text is checked for names on the phone first; if that can't be done, nothing is sent.
        val listed = patiently { ai.spotNames(text).value.names.map { it.name to it.kind } }
        // Names found in earlier messages come back in later prompts (as earlier messages and known facts), so every
        // name ever found is hidden, not only this message's.
        names.add(NameSpotter.merge(text, listed))
        val hidden = names.scope()
        val now = System.currentTimeMillis()
        val payload = when (val o = CloudPayload.seal(prompt, scope() + hidden, ConsentLevel.ONE_ITEM)) {
            is CloudPayload.Outcome.Sealed -> o.payload
            is CloudPayload.Outcome.Blocked -> {
                ledger.insert(LedgerItem(at = now, feature = FEATURE, consentLevel = "-", model = ai.cloudModel, payloadText = "",
                    payloadBytes = o.redactedPreview.length, responseBytes = 0, assertionReportJson = o.report.toJson(), status = "blocked"))
                throw LLMException("Kept stopped this before sending: ${o.report.failures.joinToString()}")
            }
        }
        val id = ledger.insert(LedgerItem(at = now, feature = FEATURE, consentLevel = "one_item", model = ai.cloudModel,
            payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0, assertionReportJson = payload.report.toJson(), status = "pending"))
        android.util.Log.i("KeptMemory", "cloud request: ${payload.map.size} name(s) hidden")
        if (trace) android.util.Log.i("KeptMemory", "sent (${payload.map.size} tokens): " +
            payload.text.substringAfterLast("If there is nothing:").substringAfter('\n').replace('\n', ' ').take(1500))
        // The cloud has a per-minute limit of its own: wait it out like Nano's, when the caller has the patience.
        var waits = 0
        while (true) {
            try {
                val out = ai.cloudText(payload, cloudModel(), quick = extraction).value
                ledger.finalize(id, "sent", payload.text, out.length, ai.lastCloudModel)
                lastModel = ai.lastCloudModel
                return namesBack(out, payload.map.tokens)   // so the library's evidence check sees the message's own words
            } catch (e: AiException) {
                lastFailure = e.failure
                android.util.Log.w("KeptMemory", "cloud Gemini call failed: ${e.message?.take(400)}")
                if (e.failure == AiFailure.QUOTA && waits < patience) { waits++; delay(30_000L * waits); continue }
                ledger.fail(id, ai.lastCloudModel.ifBlank { ai.cloudModel })
                throw LLMException("Cloud Gemini: ${e.failure.name.lowercase().replace('_', ' ')}", e)
            }
        }
    }

    // AiClient already retries short blips (a few seconds). Busy or out of quota beyond that is a rate limit that
    // clears in minutes: wait it out only when the caller said it has the patience.
    private suspend fun <T> patiently(block: suspend () -> T): T {
        var waits = 0
        while (true) {
            try {
                return block()
            } catch (e: AiException) {
                lastFailure = e.failure
                android.util.Log.w("KeptMemory", "Gemini Nano call failed: ${e.message?.take(400)}")
                val clears = e.failure == AiFailure.BUSY || e.failure == AiFailure.QUOTA
                if (!clears || waits >= patience) throw LLMException("Gemini Nano: ${e.failure.name.lowercase().replace('_', ' ')}", e)
                waits++
                delay(30_000L * waits)
            }
        }
    }

    companion object {
        private const val FEATURE = "memory"
        private val JSON = Json { encodeDefaults = true }
        private const val TOKEN_NOTE = "Names in the text below are hidden as tokens such as [PERSON_1] or [PLACE_2]. " +
            "A token is that entity's name: write it exactly as it appears, with its square brackets, and never guess the real name."
        private val TOKEN = Regex("\\[?\\b([A-Z]+_\\d+)\\b]?")

        /**
         * Puts the real names back into a cloud reply, also where the model dropped a token's brackets.
         *
         * @param reply The cloud model's text, e.g. `{"name": "PERSON_1"}` or "[PLACE_2] is nice".
         * @param tokens The request's own table, token to name, e.g. "[PERSON_1]" to "Anna".
         * @return The reply with every known token replaced by its name; unknown tokens are left as they are.
         */
        internal fun namesBack(reply: String, tokens: Map<String, String>): String =
            TOKEN.replace(reply) { m -> tokens["[${m.groupValues[1]}]"] ?: m.value }
    }
}

/**
 * Put this in the coroutine context of a memory call to keep it on the phone whatever the user's setting, e.g.
 * `withContext(OnDeviceOnly()) { writer.write(session, messages) }` for a note about health.
 */
class OnDeviceOnly : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<OnDeviceOnly>
}
