package app.kept.memory

import app.kept.core.ai.AiClient
import app.kept.core.ai.AiException
import app.kept.core.ai.AiFailure
import app.kept.core.data.LedgerDao
import app.kept.core.data.LedgerItem
import app.kept.core.privacy.CloudPayload
import app.kept.core.privacy.ConsentLevel
import app.kept.core.privacy.NameSpotter
import app.kept.core.privacy.ScopeEntity
import app.kept.memory.MemExtraction
import io.github.pramodthe.relatememory.providers.AssistantReply
import io.github.pramodthe.relatememory.providers.ChatMessage
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.LLMException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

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
 * @param agent True for the model that drives Ask's memory agent: every cloud call it makes then goes through
 *     [HealthGuard] and the names checked in [prepare]. Give the agent its own instance, so its failures and the
 *     extraction queue's are not mixed up.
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
    private val agent: Boolean = false,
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
        val route = if (kotlin.coroutines.coroutineContext[OnDeviceOnly] != null) Where.ON_DEVICE else where()
        // The memory agent: every cloud call (a step choosing a tool, the answer after the last round, a summary of
        // the chat) leaves out what came from health notes. On the phone the tools are left out and the model answers
        // from what it was given: Gemini Nano has no tool calling.
        if (agent && route == Where.CLOUD && !extraction) {
            val safe = messages.map { m -> m.copy(content = guard.strip(m.content)) }
            return if (!tools.isNullOrEmpty()) agentStep(safe, tools)
                else AssistantReply(send(safe.joinToString("\n\n") { m -> if (m.role == "system") m.content else "${m.role}: ${m.content}" }, json = false))
        }
        val reply = when (route) {
            Where.ON_DEVICE -> onDevice(system, text, extraction)
            Where.CLOUD -> inCloud(system, text, extraction)
        }
        return AssistantReply(reply)
    }

    private suspend fun onDevice(system: String, text: String, extraction: Boolean): String = patiently {
        val out = if (extraction) JSON.encodeToString(MemExtraction.serializer(), ai.memoryExtract("$system\n\n## The message\n$text").value)
            else ai.onDeviceText(if (system.isEmpty()) text else "$system\n\n$text").value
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
                // So the library's evidence check sees the message's own words.
                return if (extraction) NamesBack.restore(out, payload.map.tokens, payload.text.substringAfterLast("## The message\n"), text)
                    else NamesBack.restore(out, payload.map.tokens)
            } catch (e: AiException) {
                lastFailure = e.failure
                android.util.Log.w("KeptMemory", "cloud Gemini call failed: ${e.message?.take(400)}")
                if (e.failure == AiFailure.QUOTA && waits < patience) { waits++; delay(30_000L * waits); continue }
                ledger.fail(id, ai.lastCloudModel.ifBlank { ai.cloudModel })
                throw LLMException("Cloud Gemini: ${e.failure.name.lowercase().replace('_', ' ')}", e)
            }
        }
    }

    /**
     * Gets ready for one agent turn: lists the names in the question on the phone, so they are hidden in every cloud
     * call of the turn, and sets what must be left out because it came from health notes.
     *
     * Call it before starting the turn: if the phone can't check the question (Gemini Nano busy, or Kept not on
     * screen), this fails before anything is saved or sent.
     *
     * @param question What the user asked, e.g. "What did Anna recommend?".
     * @param health What to leave out of the turn's cloud calls (see [HealthGuard.load]).
     * @throws LLMException If the question can't be checked on the phone.
     */
    suspend fun prepare(question: String, health: HealthGuard) {
        guard = health
        val listed = try {
            patiently { ai.spotNames(question).value.names.map { it.name to it.kind } }
        } catch (e: AiException) {
            throw LLMException("Gemini Nano couldn't check the question: ${e.failure.name.lowercase().replace('_', ' ')}", e)
        }
        names.add(NameSpotter.merge(question, listed))
    }

    // One step of the memory agent: the whole chat as one prompt; the reply is a tool to run or the answer.
    private suspend fun agentStep(messages: List<ChatMessage>, tools: List<JsonObject>): AssistantReply {
        val prompt = AgentProtocol.prompt(messages, tools, TOKEN_NOTE + " Use the tokens as they are in tool arguments too.")
        return AgentProtocol.parse(send(prompt, json = true), "call_${++steps}")
    }

    // Sends one prompt of the agent to cloud Gemini with every known name hidden, and lists it in the ledger. The
    // names go back on the phone, so a tool runs with the real name and the answer reads naturally.
    private suspend fun send(prompt: String, json: Boolean): String {
        val now = System.currentTimeMillis()
        val payload = when (val o = CloudPayload.seal(prompt, scope() + names.scope(), ConsentLevel.ANSWER_FALLBACK, maxChars = AGENT_MAX_CHARS)) {
            is CloudPayload.Outcome.Sealed -> o.payload
            is CloudPayload.Outcome.Blocked -> {
                ledger.insert(LedgerItem(at = now, feature = AGENT_FEATURE, consentLevel = "-", model = ai.cloudModel, payloadText = "",
                    payloadBytes = o.redactedPreview.length, responseBytes = 0, assertionReportJson = o.report.toJson(), status = "blocked"))
                throw LLMException("Kept stopped this before sending: ${o.report.failures.joinToString()}")
            }
        }
        val id = ledger.insert(LedgerItem(at = now, feature = AGENT_FEATURE, consentLevel = "answer_fallback", model = ai.cloudModel,
            payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0, assertionReportJson = payload.report.toJson(), status = "pending"))
        try {
            val out = ai.cloudText(payload, cloudModel(), quick = true, json = json).value
            ledger.finalize(id, "sent", payload.text, out.length, ai.lastCloudModel)
            lastModel = ai.lastCloudModel
            return NamesBack.restore(out, payload.map.tokens)
        } catch (e: AiException) {
            lastFailure = e.failure
            android.util.Log.w("KeptMemory", "cloud Gemini call failed: ${e.message?.take(400)}")
            ledger.fail(id, ai.lastCloudModel.ifBlank { ai.cloudModel })
            throw LLMException("Cloud Gemini: ${e.failure.name.lowercase().replace('_', ' ')}", e)
        }
    }

    // What the current agent turn must leave out (set by prepare).
    @Volatile private var guard: HealthGuard = HealthGuard.WORDS_ONLY
    @Volatile private var steps = 0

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

    private companion object {
        private const val FEATURE = "memory"
        private const val AGENT_FEATURE = "ask"
        // The agent's prompt carries its instructions, the memory block and up to three tool results.
        private const val AGENT_MAX_CHARS = 24_000
        private val JSON = Json { encodeDefaults = true }
        private const val TOKEN_NOTE = "Names in the text below are hidden as tokens such as [PERSON_1] or [PLACE_2]. " +
            "A token is that entity's name: write it exactly as it appears, with its square brackets, and never guess the real name."
    }
}
