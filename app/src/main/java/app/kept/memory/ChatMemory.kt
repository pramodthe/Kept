package app.kept.memory

import app.kept.retrieval.AskMemory
import io.github.pramodthe.relatememory.ChatTurn
import io.github.pramodthe.relatememory.agent.ToolCall
import io.github.pramodthe.relatememory.memory.Message
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * What memory does for one Ask turn: recall before the answer, a record of how it was answered after.
 *
 * Kept's models can't call tools on the phone, so Kept runs memory's own read tools itself (find the entities the
 * question names with their facts, and search every conversation by meaning) and gives the results to the model.
 * Because the calls are real tool calls, memory can record which facts an answer relied on, and show them after a
 * thumbs-down. No model call is made here, and nothing leaves the phone.
 */
class ChatMemory(private val memory: KeptMemory, private val index: MemoryIndexDao) : AskMemory {
    private class Recalled(override val block: String, val question: Message, val calls: List<ToolCall>, val startedAt: OffsetDateTime) : AskMemory.Recall

    /**
     * Saves the question to the "chat" conversation and returns what memory knows that bears on it.
     *
     * @param question The user's message, e.g. "Where does Anna live now?".
     * @return The memory block for the prompt: known facts, matching past messages (marked when out of date), the
     *     user's preferences, similar past questions and the recent chat. Its text is empty if memory has nothing.
     */
    override suspend fun recall(question: String): AskMemory.Recall = memory.use { m ->
        val startedAt = OffsetDateTime.now(ZoneOffset.UTC)
        val saved = m.add(listOf(ChatTurn("user", question.trim())), KeptMemory.USER, MemoryIngest.CHAT_SESSION, extract = false).messages.first()
        index.put(MemoryMessage(saved.id, MemoryIngest.CHAT_SESSION, MemoryMessage.CHAT, null, 0, "", false, MemoryMessage.SAVED, createdAt = System.currentTimeMillis()))
        val kit = m.tools(KeptMemory.USER, MemoryIngest.CHAT_SESSION, skipMessageIds = setOf(saved.id))
        val calls = listOf(
            kit.run("find_entities", buildJsonObject { put("query", question) }.toString()),
            kit.run("search_memory", buildJsonObject { put("query", question); put("all_sessions", true) }.toString()),
        )
        val conversation = m.client.getContext(KeptMemory.USER, MemoryIngest.CHAT_SESSION, question, maxTokens = CHAT_TOKENS)
        val block = buildString {
            // Plain headings, not XML-style tags: the model tends to echo tags such as [known_facts] in its answer.
            calls[0].takeIf { it.found }?.let { append("Facts Kept knows:\n").append(it.result.take(FACTS_CHARS)).append('\n') }
            calls[1].takeIf { it.found }?.let { append("Earlier messages:\n").append(it.result.take(MESSAGES_CHARS)).append('\n') }
            append(conversation.take(CHAT_CHARS))
        }.trim()
        Recalled(block, saved, calls, startedAt)
    }

    /**
     * Saves Kept's reply and records how the turn was answered, so similar questions can reuse it.
     *
     * @param recall What [recall] returned for this turn.
     * @param reply The answer shown, e.g. "Anna now lives in Lewes."; blank saves no reply.
     * @param answered False if Kept found no answer.
     * @return The trace id, to give to [feedback]; null if [recall] is not one of ours.
     */
    override suspend fun record(recall: AskMemory.Recall, reply: String, answered: Boolean): String? {
        val r = recall as? Recalled ?: return null
        return memory.use { m ->
            if (reply.isNotBlank()) {
                val saved = m.add(listOf(ChatTurn("assistant", reply.trim())), KeptMemory.USER, MemoryIngest.CHAT_SESSION, extract = false).messages.first()
                index.put(MemoryMessage(saved.id, MemoryIngest.CHAT_SESSION, MemoryMessage.CHAT, null, 1, "", false, MemoryMessage.SAVED, createdAt = System.currentTimeMillis()))
            }
            m.recordTurn(KeptMemory.USER, MemoryIngest.CHAT_SESSION, r.question, reply, r.calls, r.startedAt, success = answered)
        }
    }

    /**
     * Marks an answer right or wrong.
     *
     * @param traceId From [record].
     * @param verdict "up", "down", or null to clear it.
     * @return After a "down": the stored facts the answer relied on, each with whether it is still current, so the
     *     user can see which one was wrong. Null otherwise; empty if it relied on none.
     */
    suspend fun feedback(traceId: String, verdict: String?): List<Pair<String, Boolean>>? = memory.use { m ->
        m.setFeedback(KeptMemory.USER, traceId, verdict)
        if (verdict == "down") m.client.reasoning.factsUsed(KeptMemory.USER, traceId) else null
    }

    private companion object {
        const val CHAT_TOKENS = 250
        const val FACTS_CHARS = 700
        const val MESSAGES_CHARS = 900
        const val CHAT_CHARS = 1_400
    }
}
