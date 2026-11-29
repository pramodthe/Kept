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

    @Test fun afterThreeRoundsNoToolsAreOffered() {
        val tool = com.google.adk.kt.types.Tool(functionDeclarations = listOf(com.google.adk.kt.types.FunctionDeclaration(name = "search_memory", description = "Search memory.")))
        val request = LlmRequest(contents = listOf(user("a")), config = com.google.adk.kt.types.GenerateContentConfig(tools = listOf(tool)))
        assertEquals(request, AdkMemoryAgent.limited(request, AdkMemoryAgent.MAX_ROUNDS))
        val last = AdkMemoryAgent.limited(request, AdkMemoryAgent.MAX_ROUNDS + 1)
        assertEquals(emptyList<com.google.adk.kt.types.Tool>(), last.config.tools.orEmpty())
        assertEquals(com.google.adk.kt.types.FunctionCallingConfigMode.NONE, last.config.toolConfig?.functionCallingConfig?.mode)
    }

    @Test fun aTurnIsLearnedFromOnlyWhenItTellsSomething() {
        listOf("Who is Daniel?", "Hi what is my name", "What did I buy at Argos? And how much?", "Tell me about Priya", "Thanks!")
            .forEach { assertEquals(it, false, AdkMemoryAgent.tells(it)) }
        listOf("I moved to Osaka last week. Where do I live now?", "Remember that Anna lives in Lisbon", "My sister is called Anna")
            .forEach { assertEquals(it, true, AdkMemoryAgent.tells(it)) }
    }
}
