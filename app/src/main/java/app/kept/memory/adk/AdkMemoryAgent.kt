package app.kept.memory.adk

import android.util.Log
import app.kept.memory.HealthGuard
import app.kept.memory.KeptMemory
import app.kept.retrieval.AskAgent
import app.kept.retrieval.ToolUse
import com.google.adk.kt.agents.LlmAgent
import com.google.adk.kt.agents.RunConfig
import com.google.adk.kt.agents.ToolExecutionMode
import com.google.adk.kt.callbacks.AfterAgentCallback
import com.google.adk.kt.callbacks.BeforeModelCallback
import com.google.adk.kt.callbacks.CallbackChoice
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.Model
import com.google.adk.kt.runners.InMemoryRunner
import com.google.adk.kt.tools.BaseTool
import com.google.adk.kt.tools.PreloadMemoryTool
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FunctionCallingConfig
import com.google.adk.kt.types.FunctionCallingConfigMode
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.ToolConfig
import io.github.pramodthe.relatememory.adk.RelateMemoryService
import io.github.pramodthe.relatememory.adk.RememberedTurn
import io.github.pramodthe.relatememory.providers.LLMException

/**
 * Ask's memory agent: a Google ADK agent with relate-memory as its memory (relate-memory's RelateMemoryService).
 *
 * Each turn, what memory knows about the question goes into the prompt (ADK's PreloadMemoryTool: matching facts and
 * preferences, how similar questions were answered, earlier messages and the user's sources, each named, e.g. note
 * "Kyoto trip"); the model may look further with memory's tools and Kept's own [otherTools]; then the turn is saved,
 * learned from (so "I moved to Osaka" said here updates the graph), and recorded as a reasoning trace.
 *
 * Limits, so a request stays small and a confused model can't loop: the model sees at most the last [HISTORY_TURNS]
 * turns of the chat (older ones come back through memory's search), and after [MAX_ROUNDS] rounds of tool calls it
 * must answer. The conversation summary tool is left out: it would call memory's own model outside the privacy wrapper.
 *
 * Every call to the cloud goes through [model], which hides names and leaves out health (see PrivateModel).
 *
 * @param memory The memory file.
 * @param model The cloud model for one turn, given what that turn must leave out.
 * @param otherTools Kept's own tools for the agent, e.g. finding documents.
 */
class AdkMemoryAgent(
    private val memory: KeptMemory,
    private val model: (HealthGuard) -> Model,
    private val otherTools: () -> List<BaseTool> = { emptyList() },
) {
    /**
     * Answers [question] from memory, then saves and learns from the turn.
     *
     * @param question What the user asked, e.g. "Which hotel did my sister recommend?". Its names must already be in the
     *     name book, so they are hidden in every call.
     * @param health What came from health sources, left out of every cloud call.
     * @return The answer, its trace id (for 👍/👎), the tool calls and the ids of the saved messages.
     * @throws LLMException If the model couldn't answer.
     */
    suspend fun ask(question: String, health: HealthGuard): AskAgent.Reply = memory.use { m ->
        val started = System.nanoTime()
        // One memory across apps, so the agent's memory user is Kept's user: the one every source is saved under.
        val service = RelateMemoryService(m, shareAcrossApps = true)
        check(service.memoryUserId(APP, KeptMemory.USER) == KeptMemory.USER) { "the agent would read another memory user" }
        var remembered: RememberedTurn? = null
        var rounds = 0
        val agent = LlmAgent(
            name = AGENT,
            model = model(health),
            instruction = service.agentInstruction(INSTRUCTION),
            tools = listOf(PreloadMemoryTool()) + service.tools(includeSummary = false) + otherTools(),
            afterAgentCallbacks = listOf(AfterAgentCallback { context ->
                remembered = service.remember(context)
                CallbackChoice.Continue(Unit)
            }),
            beforeModelCallbacks = listOf(BeforeModelCallback { _, request ->
                rounds++
                CallbackChoice.Continue(limited(recent(request), rounds))
            }),
        )
        var reply = ""
        InMemoryRunner(agent, appName = APP, memoryService = service).use { runner ->
            // The chat's earlier turns, from memory (ADK's in-memory sessions don't outlive the process).
            service.openSession(runner.sessionService, APP, KeptMemory.USER, KeptMemory.CHAT, AGENT)
            runner.runAsync(
                userId = KeptMemory.USER, sessionId = KeptMemory.CHAT,
                newMessage = Content(role = "user", parts = listOf(Part(text = question))),
                // Memory's tools keep per-call state, so a round's calls run one after another.
                runConfig = RunConfig(maxLlmCalls = MAX_ROUNDS + 2, toolExecutionMode = ToolExecutionMode.SEQUENTIAL),
            ).collect { e ->
                e.errorMessage?.let { throw LLMException("ADK: ${e.errorCode ?: "error"}: ${it.take(200)}") }
                if (e.isFinalResponse) e.contentText().takeIf { it.isNotBlank() }?.let { reply = it }
            }
        }
        val turn = remembered
        val seconds = (System.nanoTime() - started) / 1e9
        if (reply.isBlank()) throw LLMException("The memory agent gave no answer")
        Log.i(KeptMemory.TAG, "agent (cloud, ADK, %.1f s): ${turn?.calls?.size ?: 0} tool call(s)".format(seconds) +
            turn?.calls.orEmpty().joinToString("") { "; ${it.name}(${it.arguments.take(60)}) -> ${if (it.found) "found" else "nothing"}" } +
            "; learned ${turn?.saved?.update?.relations?.size ?: 0} fact(s)")
        AskAgent.Reply(reply.trim(), turn?.traceId, turn?.calls.orEmpty().map { ToolUse(it.step, it.name, it.arguments, it.result, it.found) },
            onPhone = false, seconds = seconds, savedIds = turn?.saved?.messages?.map { it.id }.orEmpty())
    }

    companion object {
        /** The ADK app name; with one memory across apps it doesn't change the memory user. */
        const val APP = "kept"
        private const val AGENT = "kept"
        // The chat turns the model sees, besides the question; older ones come back through memory's search.
        const val HISTORY_TURNS = 6
        // As relate-memory's own agent: three rounds of tool calls, then an answer.
        const val MAX_ROUNDS = 3
        private const val INSTRUCTION = "You are Kept, a private assistant that remembers the user's life: their notes, " +
            "documents, calendar and chats. Answer briefly, in plain sentences. Names are hidden as tokens such as [PERSON_1] " +
            "or [PLACE_2]: a token is that entity's name, so write it exactly as it appears, with its square brackets, in tool " +
            "arguments and in your answer, and never guess the real name. If memory doesn't say, say you don't know."
        private const val OUT_OF_ROUNDS = "You have used all your tool calls. Answer now from what the tools returned and what memory showed."

        /**
         * Keeps only the last [HISTORY_TURNS] turns of the chat in a request, besides the current one (a turn starts with
         * a message the user typed; tool calls and results belong to their turn).
         */
        fun recent(request: LlmRequest): LlmRequest {
            val starts = request.contents.withIndex().filter { (_, c) -> c.role == "user" && c.parts.any { it.text != null && it.functionResponse == null } }.map { it.index }
            if (starts.size <= HISTORY_TURNS + 1) return request
            return request.copy(contents = request.contents.drop(starts[starts.size - HISTORY_TURNS - 1]))
        }

        // After MAX_ROUNDS rounds of tool calls the model must answer: tool calling off, and a note saying so.
        private fun limited(request: LlmRequest, round: Int): LlmRequest {
            if (round <= MAX_ROUNDS) return request
            return request.copy(config = request.config.copy(
                toolConfig = ToolConfig(FunctionCallingConfig(mode = FunctionCallingConfigMode.NONE)),
                systemInstruction = (request.config.systemInstruction ?: Content()).let { it.copy(parts = it.parts + Part(text = OUT_OF_ROUNDS)) },
            ))
        }
    }
}
