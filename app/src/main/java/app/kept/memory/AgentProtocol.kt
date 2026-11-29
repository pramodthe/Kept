package app.kept.memory

import io.github.pramodthe.relatememory.providers.AssistantReply
import io.github.pramodthe.relatememory.providers.ChatMessage
import io.github.pramodthe.relatememory.providers.ToolCallRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Tool calling written as plain text, so one sealed prompt in and one reply out is all a model needs.
 *
 * The memory library's agent keeps a chat (system, user, tool requests, tool results) and asks the model what to do
 * next. Here that chat becomes one prompt, and the model replies with a small JSON object: a tool to run, or the
 * answer. Kept can then hide the names in the whole prompt in one go before it leaves the phone. Pure, so it is
 * unit-tested.
 */
object AgentProtocol {
    /** The most characters of one tool result shown to the model; the rest is cut. */
    const val MAX_RESULT_CHARS = 2_500

    /**
     * Writes the chat so far as one prompt that asks for the next step.
     *
     * @param messages The chat: system prompts, the user's message, and any tool requests with their results.
     * @param tools The tools on offer, in the OpenAI format the memory library uses.
     * @param note An extra line for the model, e.g. how hidden names are written; empty for none.
     * @return The prompt. It ends by asking for `{"tool": …, "arguments": {…}}` or `{"answer": …}`.
     */
    fun prompt(messages: List<ChatMessage>, tools: List<JsonObject>, note: String = ""): String = buildString {
        append(messages.filter { it.role == "system" && it.toolCallId == null }.take(1).joinToString("\n\n") { it.content.trim() })
        append("\n\n## Memory tools\n")
        tools.forEach { t ->
            val f = t["function"]?.jsonObject ?: return@forEach
            val params = f["parameters"]?.jsonObject
            val required = params?.get("required")?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty().toSet()
            val args = params?.get("properties")?.jsonObject?.keys.orEmpty().joinToString(", ") { if (it in required) it else "$it?" }
            append("- ${f["name"]?.jsonPrimitive?.content}($args): ${f["description"]?.jsonPrimitive?.content?.replace('\n', ' ')}\n")
        }
        if (note.isNotBlank()) append('\n').append(note.trim()).append('\n')
        append("\n## The conversation\n")
        messages.drop(1).let { rest -> if (messages.firstOrNull()?.role == "system") rest else messages }.forEach { m ->
            when {
                m.role == "user" -> append("User: ${m.content.trim()}\n")
                m.role == "assistant" && m.toolCalls.isNotEmpty() -> m.toolCalls.forEach { append("You asked for: ${it.name}(${it.arguments})\n") }
                m.role == "assistant" -> if (m.content.isNotBlank()) append("You: ${m.content.trim()}\n")
                m.role == "tool" -> append("Result: ${m.content.trim().take(MAX_RESULT_CHARS)}\n")
                else -> append("Note: ${m.content.trim()}\n")
            }
        }
        messages.lastOrNull { it.role == "user" }?.let { append("\n## The question to answer now\n${it.content.trim()}\n") }
        append("""
            |
            |## Your next step
            |Work only on the question to answer now. Earlier messages, and memory above, are background: a question
            |there that seems unanswered is not yours to answer.
            |Reply with one JSON object and nothing else.
            |- To look something up first: {"tool": "<one of the tools above>", "arguments": {<its arguments>}}
            |- When you can answer the user: {"answer": "<your reply to the user, in plain sentences>"}
            |Look things up before saying you don't know: a question about the user themselves starts with
            |get_entity_relations for "user", then the same tool on a name in the result to follow one more step.
        """.trimMargin())
    }

    /**
     * Reads the model's reply.
     *
     * @param reply What the model wrote, e.g. `{"tool": "find_entities", "arguments": {"query": "Granvia"}}`,
     *     with or without a code fence around it.
     * @param callId The id to give a tool request, e.g. "call_3".
     * @return A tool request, or the answer as text. A reply that is not the JSON asked for is taken as the answer
     *     as it stands.
     */
    fun parse(reply: String, callId: String): AssistantReply {
        val text = reply.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val obj = runCatching { Json.parseToJsonElement(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1)).jsonObject }.getOrNull()
            ?: return AssistantReply(text)
        (obj["tool"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }?.let { tool ->
            val arguments = (obj["arguments"] as? JsonObject ?: JsonObject(emptyMap())).toString()
            return AssistantReply(null, listOf(ToolCallRequest(callId, tool, arguments)))
        }
        return AssistantReply((obj["answer"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: text)
    }
}
