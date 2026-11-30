package app.kept.memory

import android.util.Log
import app.kept.core.privacy.HealthWords
import app.kept.memory.adk.AdkMemoryAgent
import app.kept.retrieval.AskAgent
import app.kept.retrieval.AskEngine
import app.kept.retrieval.ToolUse
import io.github.pramodthe.relatememory.agent.Agent
import kotlinx.coroutines.CancellationException

/**
 * Answers Ask's memory questions.
 *
 * Two ways:
 * - in the cloud, with tools: a Google ADK agent with relate-memory as its memory ([AdkMemoryAgent]). Cloud Gemini
 *   sees every name hidden and nothing from health sources; the turn is saved and learned from, and recorded as a
 *   reasoning trace.
 * - on the phone, without tools: Gemini Nano answers from what memory picked (relate-memory's own agent). Used for a
 *   question that mentions health, when the user keeps everything on the phone, and when the cloud agent failed or
 *   found nothing (it can't see health sources, so the phone's model gets a turn with everything memory has). Its
 *   turns are saved, not learned from.
 *
 * @param cloud The cloud agent.
 * @param phone The model for the phone agent: a [KeptChatModel] that always runs on the phone.
 * @param names Checks a question's names on the phone before it goes to the cloud (see [KeptChatModel.checkNames]).
 * @param healthSessions Returns the memory conversations of sources about health, whose words must not reach the cloud.
 * @param inCloud Read on every question: true if the user lets Kept use cloud Gemini with names hidden.
 */
class MemoryAgent(
    private val memory: KeptMemory,
    private val cloud: AdkMemoryAgent,
    private val phone: KeptChatModel,
    private val names: KeptChatModel,
    private val healthSessions: suspend () -> List<String>,
    /** The memory session the chat writes to now (see MemoryPrefs.chatSession). */
    private val session: () -> String = { KeptMemory.CHAT },
    private val inCloud: () -> Boolean,
) : AskAgent {
    /**
     * Answers [question] from memory, e.g. "Which country do I live in?".
     *
     * @return The answer with its trace id and the tool calls that found it (empty on the phone).
     * @throws io.github.pramodthe.relatememory.providers.LLMException If no model could answer. If the phone couldn't
     *     check the question's names, nothing was saved; after that point the question is saved, with a failed trace.
     */
    override suspend fun ask(question: String): AskAgent.Reply {
        val q = question.trim()
        if (inCloud() && !HealthWords.matches(q)) {
            // The answer is most likely in a health note, which the cloud never sees: it would only search in vain.
            if (privateEvidence(q)) {
                Log.i(KeptMemory.TAG, "the closest matches are health sources: answering on the phone from the notes")
                return AskAgent.Reply("", null, emptyList(), onPhone = true, seconds = 0.0)
            }
            val reply = try {
                inTheCloud(q)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(KeptMemory.TAG, "cloud agent failed; the phone's model answers instead", e)
                null
            }
            if (reply != null && !AskEngine.declined(reply.text)) return reply
            // Found nothing: the turn leaves the chat, and the notes answer (the phone's small model, with the same
            // memory minus nothing the cloud couldn't see, has never found more). Failed: the phone's model answers.
            if (reply != null) { discard(reply.savedIds); return reply.copy(savedIds = emptyList()) }
            dropUnanswered(q)
        }
        val reply = try {
            run(q, phone, tools = false)
        } catch (e: Exception) {
            if (e !is CancellationException) dropUnanswered(q)
            throw e
        }
        // Found nothing either: the turn leaves memory's chat, so "I don't have that" never comes back as context.
        if (AskEngine.declined(reply.text)) discard(reply.savedIds)
        return reply
    }

    /**
     * Records the user's verdict on an answer, so similar questions can reuse a confirmed answer and skip a wrong one.
     *
     * @param traceId From the answer's [AskAgent.Reply.traceId].
     * @param verdict "up", "down", or null to clear it.
     * @return After a "down": the stored facts the answer relied on, each with whether it is still current. Null
     *     otherwise; empty if it relied on none.
     */
    suspend fun feedback(traceId: String, verdict: String?): List<Pair<String, Boolean>>? = memory.use { m ->
        m.setFeedback(KeptMemory.USER, traceId, verdict)
        if (verdict == "down") m.client.reasoning.factsUsed(KeptMemory.USER, traceId) else null
    }

    /**
     * Returns true if [text] touches the user's health as their notes show it: a health word, a name only health
     * notes mention (a medicine such as "Keppra"), a line from a health note, or a question whose closest memories
     * come from health notes. For features that would send [text] to the cloud. Searches memory each time.
     */
    suspend fun aboutHealth(text: String): Boolean {
        if (app.kept.core.privacy.HealthWords.matches(text)) return true
        val guard = runCatching { memory.use { m -> HealthGuard.load(m, healthSessions()) } }.getOrDefault(HealthGuard.WORDS_ONLY)
        return guard.strip(text).isBlank() || privateEvidence(text)
    }

    // True if one of the messages closest to the question comes from a health source (searched on the phone).
    private suspend fun privateEvidence(question: String): Boolean = runCatching {
        val health = healthSessions().toSet()
        health.isNotEmpty() && memory.use { m -> m.search(question, KeptMemory.USER, limit = PRIVATE_CHECK) }
            .messages.take(PRIVATE_CHECK).any { it.sessionId in health }
    }.onFailure { Log.w(KeptMemory.TAG, "couldn't check for health matches", it) }.getOrDefault(false)

    /**
     * Something the user told Kept in the chat ("My sister Anna lives in Melbourne"): Kept replies, the turn is saved in
     * the chat session, and memory learns from that chat message, so each fact links to the message that stated it.
     * About health, it stays on the phone: Gemini Nano replies and learns there.
     *
     * @return The reply, with the ids of the facts learned ([AskAgent.Reply.learned]; empty if nothing new).
     * @throws io.github.pramodthe.relatememory.providers.LLMException If no model could reply.
     */
    suspend fun tell(text: String): AskAgent.Reply {
        val q = text.trim()
        if (inCloud() && !aboutHealth(q)) {
            val reply = runCatching { inTheCloud(q, learn = true) }
                .onFailure { if (it is CancellationException) throw it; Log.w(KeptMemory.TAG, "cloud agent failed to take what was told; the phone learns it", it) }
                .getOrNull()
            if (reply != null) return reply
            dropUnanswered(q)
        }
        return run(q, phone, tools = false, learn = true)
    }

    private suspend fun inTheCloud(question: String, learn: Boolean = false): AskAgent.Reply {
        // Before anything is saved or sent: what came from health sources is known, and the phone has checked the names.
        val health = runCatching { memory.use { m -> HealthGuard.load(m, healthSessions()) } }
            .onFailure { Log.w(KeptMemory.TAG, "couldn't read the health notes; leaving out health words only", it) }
            .getOrDefault(HealthGuard.WORDS_ONLY)
        names.checkNames(question)
        return cloud.ask(question, health, session(), learn)
    }

    private suspend fun run(question: String, llm: KeptChatModel, tools: Boolean, learn: Boolean = false): AskAgent.Reply = memory.use { m ->
        val started = System.nanoTime()
        // [learn]: the user told Kept something, so the agent writes long-term memory from this turn; a question doesn't.
        val turn = Agent(m.client, llm, userId = KeptMemory.USER, useTools = tools, writeMemory = learn)
            .handleTurn(session(), question)
        val seconds = (System.nanoTime() - started) / 1e9
        val saved = m.client.shortTerm.getLast(KeptMemory.USER, session(), 2)
            .filter { (it.role == "user" && it.content == question) || (it.role == "assistant" && it.content == turn.reply) }
        Log.i(KeptMemory.TAG, "agent (${if (tools) "cloud" else "phone"}, %.1f s): ${turn.toolCalls.size} tool call(s)".format(seconds) +
            turn.toolCalls.joinToString("") { "; ${it.name}(${it.arguments.take(60)}) -> ${if (it.found) "found" else "nothing"}" })
        AskAgent.Reply(turn.reply.trim(), turn.traceId, turn.toolCalls.map { ToolUse(it.step, it.name, it.arguments, it.result, it.found) },
            onPhone = !tools, seconds = seconds, savedIds = saved.map { it.id }, learned = turn.memoryUpdate?.relations?.mapNotNull { it.id }.orEmpty())
    }

    // Removes a turn that found nothing (its question and answer) from the chat: a later turn would read the question as
    // still waiting for an answer, and answer it instead of its own.
    private suspend fun discard(ids: List<String>) {
        if (ids.isEmpty()) return
        runCatching { memory.use { m -> ids.forEach { m.client.shortTerm.deleteMessage(KeptMemory.USER, it) } } }
            .onFailure { Log.w(KeptMemory.TAG, "couldn't remove an unanswered turn", it) }
    }

    // After a failed turn: removes its question if nothing answered it (the library saves the question first).
    private suspend fun dropUnanswered(question: String) {
        val last = runCatching { memory.use { m -> m.client.shortTerm.getLast(KeptMemory.USER, session(), 1) } }.getOrNull()
        last?.lastOrNull()?.takeIf { it.role == "user" && it.content == question }?.let { discard(listOf(it.id)) }
    }

    private companion object {
        // How many of the closest messages are checked for health sources.
        const val PRIVATE_CHECK = 3
    }
}
