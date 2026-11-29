package app.kept.memory.adk

import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FunctionCall
import com.google.adk.kt.types.FunctionResponse
import com.google.adk.kt.types.Part
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the ADK memory agent sends of the chat: the last turns only. */
class AdkMemoryAgentTest {
    private fun user(text: String) = Content(role = "user", parts = listOf(Part(text = text)))
    private fun model(text: String) = Content(role = "model", parts = listOf(Part(text = text)))

    @Test fun onlyTheLastTurnsGoToTheModel() {
        val earlier = (1..10).flatMap { listOf(user("question $it"), model("answer $it")) }
        // The current turn, with a tool call and its result (a result is not a new turn).
        val current = listOf(user("question now"),
            Content(role = "model", parts = listOf(Part(functionCall = FunctionCall("search_memory", mapOf("query" to "x"))))),
            Content(role = "user", parts = listOf(Part(functionResponse = FunctionResponse("search_memory", mapOf("result" to "y"))))))
        val sent = AdkMemoryAgent.recent(LlmRequest(contents = earlier + current)).contents
        val questions = sent.mapNotNull { c -> c.parts.firstNotNullOfOrNull { it.text }?.takeIf { c.role == "user" } }
        assertEquals((5..10).map { "question $it" } + "question now", questions)
        assertEquals("the current turn's tool call and result stay", current, sent.takeLast(3))
    }

    @Test fun aShortChatIsSentWhole() {
        val chat = listOf(user("a"), model("b"), user("c"))
        assertEquals(chat, AdkMemoryAgent.recent(LlmRequest(contents = chat)).contents)
    }
}
