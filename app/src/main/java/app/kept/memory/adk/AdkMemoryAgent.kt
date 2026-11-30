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
import com.google.adk.kt.callbacks.CallbackChoice
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import com.google.adk.kt.runners.InMemoryRunner
import com.google.adk.kt.tools.BaseTool
import com.google.adk.kt.tools.PreloadMemoryTool
import com.google.adk.kt.tools.ToolContext
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FunctionCallingConfig
import com.google.adk.kt.types.FunctionCallingConfigMode
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.ThinkingConfig
import com.google.adk.kt.types.ThinkingLevel
import com.google.adk.kt.types.ToolConfig
import io.github.pramodthe.relatememory.adk.RelateMemoryService
import io.github.pramodthe.relatememory.adk.RememberedTurn
import io.github.pramodthe.relatememory.providers.LLMException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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
    suspend fun ask(question: String, health: HealthGuard, session: String = KeptMemory.CHAT, learn: Boolean = false): AskAgent.Reply = memory.use { m ->
        val started = System.nanoTime()
        // One memory across apps, so the agent's memory user is Kept's user: the one every source is saved under.
        // A plain question teaches nothing new; learning from it would cost two model calls before the answer shows.
        // Ten matches up front (the library's default is five): most questions are then answered without a tool round.
        // [learn]: the user told Kept something, so memory learns from this turn's messages (relate-memory's own flow:
        // each fact links to the chat message that stated it). A question teaches nothing, and learning would cost two
        // model calls before the answer shows.
        val service = RelateMemoryService(m, shareAcrossApps = true, learn = learn, searchLimit = SEARCH_LIMIT)
        check(service.memoryUserId(APP, KeptMemory.USER) == KeptMemory.USER) { "the agent would read another memory user" }
        var remembered: RememberedTurn? = null
        val agent = LlmAgent(
            name = AGENT,
            // The limits are applied in the model itself: ADK doesn't use a request changed by a before-model callback.
            model = Limited(model(health)),
            instruction = service.agentInstruction(INSTRUCTION),
            tools = (listOf(PreloadMemoryTool()) + service.tools(includeSummary = false) + otherTools()).map(::Timed),
            afterAgentCallbacks = listOf(AfterAgentCallback { context ->
                remembered = service.remember(context)
                CallbackChoice.Continue(Unit)
            }),
        )
        var reply = ""
        InMemoryRunner(agent, appName = APP, memoryService = service).use { runner ->
            // The chat's earlier turns, from memory (ADK's in-memory sessions don't outlive the process).
            service.openSession(runner.sessionService, APP, KeptMemory.USER, session, AGENT)
            runner.runAsync(
                userId = KeptMemory.USER, sessionId = session,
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
        // The chat shows plain text: Markdown's bold and headings would show as "**" and "#".
        AskAgent.Reply(plain(reply), turn?.traceId, turn?.calls.orEmpty().map { ToolUse(it.step, it.name, it.arguments, it.result, it.found) },
            onPhone = false, seconds = seconds, savedIds = turn?.saved?.messages?.map { it.id }.orEmpty(),
            learned = turn?.saved?.update?.relations?.mapNotNull { it.id }.orEmpty())
    }

    /**
     * The agent's model with Kept's limits on every request: only the last [HISTORY_TURNS] turns, no tools after
     * [MAX_ROUNDS] rounds of tool calls, and little thinking. One per turn: it counts that turn's model calls.
     */
    internal class Limited(private val inner: Model) : Model {
        private var calls = 0
        override val name: String get() = inner.name
        override val capabilities get() = inner.capabilities
        override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> {
            val call = ++calls
            val replies = inner.generateContent(quick(limited(recent(request), call)), stream)
            if (call <= MAX_ROUNDS) return replies
            // Out of rounds, the model may still ask for a tool (none is offered): the turn ends as "not found" instead.
            return replies.map { r ->
                if (r.content?.parts.orEmpty().none { it.functionCall != null }) r
                else r.copy(content = Content(role = "model", parts = listOf(Part(text = NOT_FOUND))))
            }
        }
    }

    /** A tool that logs how long it takes: its run, and what it adds to each request (the memory preload). */
    private class Timed(private val tool: BaseTool) : BaseTool(tool.name, tool.description) {
        override fun declaration() = tool.declaration()
        override suspend fun run(context: ToolContext, args: Map<String, Any?>): Any = timed("tool ${tool.name}") { tool.run(context, args) }
        override suspend fun processLlmRequest(context: ToolContext, request: LlmRequest): LlmRequest =
            timed("${tool.name} on the request") { tool.processLlmRequest(context, request) }

        private inline fun <T> timed(what: String, block: () -> T): T {
            val start = System.nanoTime()
            try { return block() } finally { Log.i(KeptMemory.TAG, "%s: %.1f s".format(what, (System.nanoTime() - start) / 1e9)) }
        }
    }

    companion object {
        /** The ADK app name; with one memory across apps it doesn't change the memory user. */
        const val APP = "kept"
        private const val AGENT = "kept"
        // The chat turns the model sees, besides the question; older ones come back through memory's search.
        const val HISTORY_TURNS = 6
        // As relate-memory's own agent: three rounds of tool calls, then an answer.
        const val MAX_ROUNDS = 3
        // How many memory matches go into each request before any tool call.
        const val SEARCH_LIMIT = 10
        private const val INSTRUCTION = "You are Kept, a private assistant that remembers the user's life: their notes, " +
            "documents, calendar and chats. Answer briefly, in plain sentences. Names are hidden as tokens such as [PERSON_1] " +
            "or [PLACE_2]: a token is that entity's name, so write it exactly as it appears, with its square brackets, in tool " +
            "arguments and in your answer, and never guess the real name. If memory doesn't say, say you don't know. " +
            "When the user tells you something rather than asking (about themselves, their plans, people, their day), it is " +
            "being added to their memory: reply like a friend would, in one or two short sentences that show you understood " +
            "what matters to them, and you may ask one natural follow-up question. Don't say you don't know when nothing " +
            "was asked. Write plain text, without Markdown."
        // What a turn that ran out of rounds answers; Ask then answers from the notes.
        private const val NOT_FOUND = "I don't know."
        private const val OUT_OF_ROUNDS = "You have used all your tool calls. Answer now from what the tools returned and what memory showed."

        /**
         * Returns true if [message] tells Kept something: a sentence that is not a question, e.g. "I moved to Osaka last
         * week. Where do I live now?". "Who is Daniel?" and "Hi, what is my name" tell nothing.
         *
         * @param message What the user wrote.
         * @return True if the turn may teach memory something, so it is learned from.
         */
        fun tells(message: String): Boolean = message.trim().split(SENTENCE).any { sentence ->
            val s = sentence.trim()
            val words = s.lowercase().split(Regex("[^\\p{L}']+")).filter { it.isNotEmpty() }.dropWhile { it in GREETINGS }
            words.isNotEmpty() && !s.endsWith("?") && words.first() !in QUESTION_STARTS
        }
        private val SENTENCE = Regex("(?<=[.!?])\\s+|\\n+")
        private val GREETINGS = setOf("hi", "hey", "hello", "ok", "okay", "so", "and", "thanks", "thank", "you", "please", "kept")
        private val QUESTION_STARTS = setOf("what", "what's", "who", "who's", "whom", "whose", "where", "where's", "when", "why", "how",
            "which", "do", "does", "did", "is", "are", "was", "were", "am", "can", "could", "will", "would", "should", "shall",
            "have", "has", "had", "tell", "show", "list", "find", "give")

        // Gemini 3 thinks at length by default (seconds per call); answering from memory needs little of it.
        private fun quick(request: LlmRequest) =
            request.copy(config = request.config.copy(thinkingConfig = ThinkingConfig(thinkingLevel = ThinkingLevel.LOW)))

        // Removes Markdown's bold, italics and heading marks, which the chat would show as they are.
        internal fun plain(text: String) = text.replace("**", "").replace(Regex("(?m)^#{1,6}\\s+"), "").trim()

        /**
         * Keeps only the last [HISTORY_TURNS] turns of the chat in a request, besides the current one (a turn starts with
         * a message the user typed; tool calls and results belong to their turn).
         */
        fun recent(request: LlmRequest): LlmRequest {
            val starts = request.contents.withIndex().filter { (_, c) -> c.role == "user" && c.parts.any { it.text != null && it.functionResponse == null } }.map { it.index }
            if (starts.size <= HISTORY_TURNS + 1) return request
            return request.copy(contents = request.contents.drop(starts[starts.size - HISTORY_TURNS - 1]))
        }

        /**
         * After [MAX_ROUNDS] rounds of tool calls the model must answer: no tools are offered any more, tool calling is
         * off, and a note says so. (Turning tool calling off alone isn't enough: the Firebase model ignores it.)
         *
         * @param round The model call about to be made, counting from 1.
         * @return [request] unchanged up to round [MAX_ROUNDS]; after that, the request without tools.
         */
        fun limited(request: LlmRequest, round: Int): LlmRequest {
            if (round <= MAX_ROUNDS) return request
            return request.copy(config = request.config.copy(
                tools = emptyList(),
                toolConfig = ToolConfig(FunctionCallingConfig(mode = FunctionCallingConfigMode.NONE)),
                systemInstruction = (request.config.systemInstruction ?: Content()).let { it.copy(parts = it.parts + Part(text = OUT_OF_ROUNDS)) },
            ))
        }
    }
}
