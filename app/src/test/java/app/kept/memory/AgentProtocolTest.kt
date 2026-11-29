package app.kept.memory

import io.github.pramodthe.relatememory.providers.ChatMessage
import io.github.pramodthe.relatememory.providers.ToolCallRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tool calling as text: the prompt the model gets and how its reply is read. */
class AgentProtocolTest {
    private val tool = Json.parseToJsonElement("""{"type":"function","function":{"name":"get_entity_relations","description":"Known facts about one entity.",
        "parameters":{"type":"object","properties":{"name":{"type":"string"}},"required":["name"]}}}""").jsonObject

    @Test fun thePromptShowsTheToolsAndTheChatSoFar() {
        val p = AgentProtocol.prompt(listOf(
            ChatMessage("system", "You are a helpful assistant."),
            ChatMessage("user", "Which country do I live in?"),
            ChatMessage("assistant", "", toolCalls = listOf(ToolCallRequest("call_1", "get_entity_relations", """{"name":"user"}"""))),
            ChatMessage("tool", "user RESIDES_AT Tokyo", toolCallId = "call_1"),
        ), listOf(tool), "Names are hidden as tokens.")
        assertTrue(p.startsWith("You are a helpful assistant."))
        assertTrue(p, "- get_entity_relations(name): Known facts about one entity." in p)
        assertTrue("Names are hidden as tokens." in p)
        assertTrue("User: Which country do I live in?" in p)
        assertTrue("""You asked for: get_entity_relations({"name":"user"})""" in p)
        assertTrue("Result: user RESIDES_AT Tokyo" in p)
        assertTrue("## The question to answer now\nWhich country do I live in?" in p)
        assertTrue(p.trimEnd().endsWith("to follow one more step."))
    }

    @Test fun aToolRequestIsRead() {
        val r = AgentProtocol.parse("```json\n{\"tool\": \"get_entity_relations\", \"arguments\": {\"name\": \"Tokyo\"}}\n```", "call_2")
        assertNull(r.content)
        assertEquals(listOf(ToolCallRequest("call_2", "get_entity_relations", """{"name":"Tokyo"}""")), r.toolCalls)
    }

    @Test fun anAnswerIsReadAndPlainTextIsTakenAsTheAnswer() {
        assertEquals("You live in Japan.", AgentProtocol.parse("""{"answer": "You live in Japan."}""", "call_1").content)
        assertEquals(emptyList<ToolCallRequest>(), AgentProtocol.parse("""{"answer": "Hi"}""", "call_1").toolCalls)
        assertEquals("You live in Japan.", AgentProtocol.parse("You live in Japan.", "call_1").content)
    }

    @Test fun nullIsNeitherAToolNorAnAnswer() {
        assertEquals("You live in Japan.", AgentProtocol.parse("""{"tool": null, "answer": "You live in Japan."}""", "call_1").content)
        assertEquals(emptyList<ToolCallRequest>(), AgentProtocol.parse("""{"tool": null, "answer": "Hi"}""", "call_1").toolCalls)
        assertEquals("""{"answer": null}""", AgentProtocol.parse("""{"answer": null}""", "call_1").content)
    }
}
