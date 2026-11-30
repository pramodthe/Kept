package app.kept.chat

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.text.format.DateFormat
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kept.AppGraph
import app.kept.agent.Intent
import app.kept.agent.Router
import app.kept.agent.RouterRules
import app.kept.agent.device.DeviceCall
import app.kept.agent.device.DevicePlan
import app.kept.agent.device.DeviceResult
import app.kept.agent.device.DeviceRules
import app.kept.agent.device.DeviceTool
import app.kept.agent.device.DeviceValidator
import app.kept.agent.device.Engine
import app.kept.agent.device.Tier
import app.kept.agent.device.Understanding
import app.kept.agent.general.GeneralAgent
import app.kept.agent.tasks.Agent
import app.kept.agent.tasks.AgentOutcome
import app.kept.agent.tasks.PlanArgs
import app.kept.agent.tasks.TextTask
import app.kept.agent.tasks.TextTaskAgent
import app.kept.agent.tasks.Tool
import app.kept.capture.PhotoSort
import app.kept.core.time.WorldClock
import app.kept.genui.Brief
import app.kept.genui.GenUiEngine
import app.kept.genui.HealthSurface
import app.kept.genui.LabSurface
import app.kept.genui.MedSurface
import app.kept.health.Health
import app.kept.health.HealthMath
import app.kept.health.HealthRequest
import app.kept.health.HealthRules
import app.kept.health.LabParser
import app.kept.health.LabRules
import app.kept.health.MedRules
import app.kept.retrieval.AskOutcome
import app.kept.retrieval.Focus
import app.kept.retrieval.FoundDoc
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** Something the chat needs the screen to do: open another page, open the camera, or ask for a permission. */
sealed interface ChatEvent {
    data object OpenHealth : ChatEvent
    data object OpenActions : ChatEvent
    data object OpenCamera : ChatEvent
    data object AskNotificationPermission : ChatEvent
}

/**
 * The assistant's conversation: takes each message, photo or document, hands it to the right agent, and fills in
 * Kept's side of the turn as the work finishes.
 *
 * Order for a typed message: a text task on a pinned note ("summarise it"), medicines, lab reports, then the router
 * picks the device, health, save, general, to-do or memory agent. Anything that needs the screen comes back as a
 * [ChatEvent] in [requests]. The turns are the one app-wide [Conversation], saved on the phone by [ConversationStore].
 *
 * @param graph The app's services.
 */
class ChatViewModel(private val graph: AppGraph) : ViewModel() {
    /** The conversation, oldest first. */
    val turns: SnapshotStateList<Turn> get() = Conversation.turns

    /** The note the user pinned: questions are answered from it first. Null when nothing is pinned. */
    var focus by mutableStateOf<Focus?>(null)
        private set

    /** Example questions for an empty conversation, one per kind of help. */
    var starters by mutableStateOf(emptyList<String>())
        private set

    private val events = Channel<ChatEvent>(Channel.BUFFERED)

    /** What the screen must do for the chat; collect it while the screen is shown. */
    val requests: Flow<ChatEvent> = events.receiveAsFlow()

    /** True while the newest turn is still being answered; nothing new is accepted until it's done. */
    val busy: Boolean get() = turns.lastOrNull()?.busy == true

    /** True if cloud Gemini can be offered (a Firebase project is set up). */
    val canUseCloud: Boolean get() = graph.device.canUseCloud

    init {
        // The saved conversation comes back the first time the chat opens, and is saved as it goes.
        ConversationStore.start(graph.context, graph.scope)
        viewModelScope.launch {
            val person = graph.noteMemory.people().firstOrNull()
            starters = listOfNotNull(person?.let { "Who is $it?" }, "What do I need to do this week?", "Find my latest receipt",
                "How many calories have I had today?", "What time is it in Tokyo?", "Plan dinner with ${person ?: "a friend"} next Friday")
        }
    }

    // ------------------------------------------------------------------ messages

    /**
     * Answers a typed or spoken message: works out what the user wants and hands it to the right agent.
     *
     * @param text What the user wrote, e.g. "Which hotel did my sister recommend?".
     * @param force Send it to this agent without asking the router, e.g. Intent.MEMORY for "Search my notes".
     * @param allowSave False after "I was asking": a statement is then answered, not kept as a note.
     * @return False if nothing was started: the text is blank, or the last turn is still busy.
     */
    fun ask(text: String, force: Intent? = null, allowSave: Boolean = true): Boolean {
        val question = text.trim()
        if (question.isBlank() || busy) return false
        // A short reply to the device agent's question finishes that request ("Set an alarm" → "What time?" → "6:30").
        val waiting = turns.lastOrNull()?.device?.takeIf { it.understanding is Understanding.Clarify && it.result == null }
        val answersDevice = force == null && waiting != null && question.split(Regex("\\s+")).size <= 8 && !question.endsWith("?") &&
            DeviceRules.parse(question) == null && !Agent.looksLikeAction(question) && !app.kept.agent.Agenda.asks(question)
        val forced = force ?: Intent.DEVICE.takeIf { answersDevice }
        // A date or time right after a to-do preview that has none ("Set a reminder to visit the doctor" → "4 December")
        // dates that preview: the request is planned again with it, and the first preview is replaced.
        val untimed = turns.lastOrNull()?.takeIf { t -> t.done == null && (t.agent as? app.kept.agent.tasks.AgentOutcome.Preview)
            ?.let { it.tool == app.kept.agent.tasks.Tool.ADD_ACTION && it.args.dueAt == null } == true }
        val datesTodo = force == null && !answersDevice && untimed != null && question.split(Regex("\\s+")).size <= 6 &&
            !question.endsWith("?") && app.kept.core.time.DateResolver.resolve(question) != null
        val request = if (answersDevice) "${waiting!!.request} $question" else question
        val turn = Turn(question)
        // The question this reply answers: if the device agent asks it again, it stops asking (see device()).
        if (answersDevice) turn.answersQuestion = (waiting!!.understanding as? Understanding.Clarify)?.question
        turns += turn
        launch(turn) {
            turn.status = "Working out what you need, on this phone"
            val pin = focus
            if (datesTodo) {
                untimed!!.agent = null
                untimed.done = "Replaced below, with the date."
                keptAction(turn, "${untimed.question} $question")
                return@launch
            }
            val handled = forced == null && (lookTomorrow(turn) || prepareFor(turn) || agenda(turn) || whoIs(turn) || form(turn) ||
                textTask(turn, pin) || medicines(turn) || labs(turn))
            if (!handled) route(turn, request, forced, allowSave, pin)
        }
        return true
    }

    // "Show my reminders", "upcoming medical reminder": what's coming up, from Kept's own to-dos and documents, on the phone.
    private suspend fun agenda(turn: Turn): Boolean {
        if (!app.kept.agent.Agenda.asks(turn.question)) return false
        Log.i(ROUTER, "\"${turn.question}\" → AGENDA (rules)")
        turn.status = "Looking at your to-dos and documents, on this phone"
        val now = java.time.LocalDateTime.now()
        val items = app.kept.agent.Agenda.items(graph.db.actions().open(), graph.db.docs().stored(), now)
        val g = GeneralTurn(turn.question)
        turn.general = g
        g.reply = GeneralAgent.Reply.Text(app.kept.agent.Agenda.answer(items, now), cloud = false, by = "agenda")
        return true
    }

    // "Is there anything I should sort out before my flight to Lisbon?": Think ahead's agent on that plan, with the
    // context graph (as the loop does for each new item). Only with Think ahead on, which allows its health items.
    private suspend fun prepareFor(turn: Turn): Boolean {
        // Offline, Ask's usual route answers on the phone instead of waiting for a connection timeout.
        if (!app.kept.agent.loop.Loop.thinkEnabled(graph.context) || !app.kept.core.ai.Online.now(graph.context)) return false
        val phrase = app.kept.agent.loop.ThinkAhead.asksBefore(turn.question) ?: return false
        val runner = app.kept.agent.loop.LoopRunner(graph)
        val item = app.kept.agent.loop.ThinkAhead.match(phrase, runner.upcoming()) ?: return false
        turn.status = "Thinking ahead about “${item.what}”, with your memory"
        val r = runCatching { runner.thinkAbout(item, java.time.LocalDateTime.now()) }.getOrNull() ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → THINK_AHEAD (${r.used})")
        val t = r.thought
        val text = if (t.say && !r.guessed) t.question + (t.why.takeIf { it.isNotBlank() }?.let { "\n\n$it" } ?: "") +
            (t.remindTitle?.let { "\n\nIf it helps: say \"remind me to ${it.replaceFirstChar { c -> c.lowercase() }}\"." } ?: "")
            else "Nothing stands out for “${item.what}”: your memory has nothing that needs sorting before it."
        val g = GeneralTurn(turn.question)
        turn.general = g
        g.reply = GeneralAgent.Reply.Text(text, cloud = true, by = "thinkahead")
        return true
    }

    // "Anything I should know before tomorrow?": the evening look-ahead, now. Tomorrow's plans checked against today's
    // weather and news with Google Search; a finding is shown with its sources and Search suggestions, as required.
    private suspend fun lookTomorrow(turn: Turn): Boolean {
        if (!app.kept.agent.loop.Loop.thinkEnabled(graph.context) || !app.kept.agent.loop.ThinkAhead.asksTomorrow(turn.question) ||
            !app.kept.core.ai.Online.now(graph.context)) return false
        val runner = app.kept.agent.loop.LoopRunner(graph)
        val tomorrow = java.time.LocalDate.now().plusDays(1)
        val items = runner.upcoming().filter { it.at?.toLocalDate() == tomorrow }.sortedBy { it.at }
        val g = GeneralTurn(turn.question)
        turn.general = g
        Log.i(ROUTER, "\"${turn.question}\" → LOOK_AHEAD (${items.size} plan(s))")
        if (items.isEmpty()) {
            g.reply = GeneralAgent.Reply.Text("Nothing is planned for tomorrow in your reminders or documents, so there's nothing to look up.",
                cloud = false, by = "agenda")
            return true
        }
        val plans = items.joinToString("; ") { "${it.what} at ${it.at!!.toLocalTime()}" }
        turn.status = "Looking ahead at tomorrow with Google Search"
        val r = runCatching { runner.lookAt(items, java.time.LocalDateTime.now()) }.getOrNull()
        when {
            r?.found != null && r.web != null -> {
                g.reply = GeneralAgent.Reply.Text("Tomorrow: $plans. Kept checked today's weather and news for them and found something " +
                    "worth knowing about “${r.about}”:", cloud = true, by = "lookahead")
                g.web = GeneralAgent.Reply.Web(r.web.text, r.web.sources, r.web.queries, r.web.widget)
            }
            r != null -> g.reply = GeneralAgent.Reply.Text("Tomorrow: $plans. Kept checked today's weather and news for them with Google " +
                "Search: nothing worth knowing.", cloud = true, by = "lookahead")
            else -> g.reply = GeneralAgent.Reply.Text("Tomorrow: $plans. Kept didn't look them up: the privacy check stopped the search.",
                cloud = false, by = "lookahead")
        }
        return true
    }

    // "Who is Priya?": what memory knows about a person, straight from the graph on the phone (no model, nothing sent).
    private suspend fun whoIs(turn: Turn): Boolean {
        val name = app.kept.memory.WhoIs.asks(turn.question) ?: return false
        turn.status = "Looking in your memory, on this phone"
        val profile = graph.noteMemory.whoIs(name) ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → WHO_IS (graph, PersonCard)")
        // The profile card, laid out on the phone from memory (A2UI); its text is what the saved conversation keeps.
        turn.pastReply = app.kept.memory.WhoIs.text(profile)
        turn.pastFoot = "From your memory, on this phone. Nothing was sent."
        turn.screen = GenUiEngine.Screen(app.kept.genui.PersonSurface.messages(profile))
        return true
    }

    // "Plan dinner with Priya on Friday", "log £12 for lunch", "make a note that…": an editable form in a card (R30),
    // laid out on the phone. Nothing happens until the user submits it. Reminders go through the agent first (keptAction).
    private suspend fun form(turn: Turn): Boolean {
        val draft = app.kept.genui.Drafts.of(turn.question, null, java.time.LocalDateTime.now()) ?: return false
        if ("reminder" in draft) return false
        turn.status = "Laying out the form on this phone"
        val (d, sig) = runCatching { withContext(Dispatchers.IO) { app.kept.genui.Gatherer(graph).gather(turn.question) } }
            .onFailure { Log.w(TAG, "gather failed: ${it.javaClass.simpleName}") }.getOrNull() ?: return false
        val r = cardWriter.onPhone(d, sig) ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → FORM ${r.parts.joinToString { it.component }} (phone)")
        turn.screen = r.screen
        turn.pastFoot = "A form laid out on this phone. Nothing happens until you submit it."
        return true
    }

    // A reminder with a time: the agent's plan as an editable form (text, date, time); submitting it is the confirmation.
    private fun reminderForm(turn: Turn, p: AgentOutcome.Preview) =
        showForm(turn, "reminder", buildMap {
            put("text", p.args.text ?: p.summary); p.args.dueAt?.let { put("when", it) }; p.args.personName?.let { put("person", it) }
            p.args.actionId?.let { put("actionId", it.toString()) }
        })

    // Shows one form, filled with [fields] (strings), e.g. ("reminder", {"text": "Call Priya", "when": "2026-12-01T18:00"}).
    private fun showForm(turn: Turn, form: String, fields: Map<String, String>) {
        val component = mapOf("reminder" to "ReminderForm", "event" to "EventForm", "note" to "NoteForm", "expense" to "ExpenseForm").getValue(form)
        val d = app.kept.genui.Dataset(buildJsonObject {
            put("draft", buildJsonObject {
                put(form, buildJsonObject {
                    put("kind", "draft.$form"); put("about", "a $form")
                    fields.forEach { (k, v) -> if (k == "actionId") v.toLongOrNull()?.let { put(k, it) } else put(k, v) }
                })
            })
        })
        turn.screen = GenUiEngine.Screen(GenUiEngine.compile(listOf(app.kept.genui.Part("p0", component, "d.draft.$form", null)), d))
        turn.formSent = false
        turn.pastFoot = "A form laid out on this phone. Nothing happens until you submit it."
    }

    /**
     * The bell on an open to-do in a card: a reminder form for that same to-do, so setting it gives the to-do a time
     * instead of adding a second one.
     */
    fun remindExisting(actionId: Long, text: String) {
        val turn = Turn("Remind me about “$text”")
        turn.busy = false
        turns += turn
        showForm(turn, "reminder", mapOf("text" to text, "actionId" to actionId.toString(),
            "when" to java.time.LocalDateTime.now().plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0).toString()))
    }

    // Generative UI (R30): a card for what a memory question asks (a person, promises, money, what happened, why),
    // laid out on the phone at once, then by cloud Gemini from the data's shape with names hidden, which replaces it.
    private fun designCard(turn: Turn) = launch {
        val (d, sig) = runCatching { withContext(Dispatchers.IO) { app.kept.genui.Gatherer(graph).gather(turn.question) } }
            .onFailure { Log.w(TAG, "gather failed: ${it.javaClass.simpleName}") }.getOrNull() ?: return@launch
        if (!sig.any || d.records().isEmpty()) return@launch
        cardWriter.onPhone(d, sig)?.let { r ->
            if (turn.screen == null) turn.screen = r.screen
            Log.i(ROUTER, "\"${turn.question}\" → CARD ${r.parts.joinToString { it.component }} (phone)")
        }
        // The writer sees the question (names hidden): never one about health, which stays on the phone.
        if (graph.memoryInCloud() && !graph.memoryAgent.aboutHealth(turn.question)) cardWriter.inCloud(turn.question, d, sig)?.let { r ->
            turn.screen = r.screen
            Log.i(ROUTER, "\"${turn.question}\" → CARD ${r.parts.joinToString { it.component }} (cloud)")
        }
    }

    private val cardWriter by lazy { app.kept.genui.GenUiWriter(graph) }

    // Summarise / rewrite / translate / proofread: on the text itself, not on facts remembered about it.
    private suspend fun textTask(turn: Turn, pin: Focus?): Boolean {
        val task = TextTask.parse(turn.question) ?: return false
        val earlier = turns.takeWhile { it !== turn }
        val lastResult = earlier.lastOrNull { it.task?.result is TextTaskAgent.Result.Done }
            ?.let { (it.task!!.result as TextTaskAgent.Result.Done).text }
        // An adjustment ("make it more formal", "now in Japanese") works on what Kept just wrote; a new piece
        // (a summary, "as an email to Tom") is made from the note.
        val justWrote = earlier.lastOrNull { it.marker == null }
            ?.let { (it.task?.result as? TextTaskAgent.Result.Done)?.text }
            ?.takeIf { TextTask.adjusts(task) }
        val pinned = pin?.noteIds?.mapNotNull { graph.db.notes().get(it)?.text?.takeIf(String::isNotBlank) }
            ?.joinToString("\n\n")?.takeIf(String::isNotBlank)
        val (source, of) = task.inline?.let { it to "your text" }
            ?: justWrote?.let { it to "the last result" }
            ?: pinned?.let { it to "this note" }
            ?: lastResult?.let { it to "the last result" }
            ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → TEXT_TASK ${task.kind} on $of")
        val tt = TaskTurn(task, source, of)
        turn.task = tt
        turn.status = "Writing it on this phone with Gemini Nano"
        tt.result = graph.textTask.onDevice(task, source)
        return true
    }

    // Medicines: from the user's prescriptions, read on the phone. The answer is the prescription's own words plus dates.
    private suspend fun medicines(turn: Turn): Boolean {
        val meds = runCatching { graph.medicines.current() }.getOrDefault(emptyList())
        if (meds.isEmpty() || !MedRules.asks(turn.question, meds.map { it.med.name })) return false
        Log.i(ROUTER, "\"${turn.question}\" → MEDICINES")
        turn.pastReply = MedSurface.answer(meds, turn.question)
        turn.pastFoot = "Read from your prescriptions on this phone. Nothing was sent."
        MedSurface.messages(meds)?.let { turn.screen = GenUiEngine.Screen(it) }
        return true
    }

    // Blood tests: the user's own lab reports, read on the phone. A report, one test, or a plain-words explanation.
    private suspend fun labs(turn: Turn): Boolean {
        val q = turn.question
        val reports = runCatching { graph.labs.all() }.getOrDefault(emptyList())
        if (reports.isEmpty()) return false
        val tests = reports.flatMap { it.results }.distinctBy { it.key }.map { it.key to LabRules.names(it) }
        when (val ask = LabRules.parse(q, tests)) {
            null -> return false
            LabRules.Ask.Report -> {
                Log.i(ROUTER, "\"$q\" → LAB report")
                val latest = reports.last()
                val out = latest.results.count { it.status == LabParser.Status.HIGH || it.status == LabParser.Status.LOW }
                turn.pastReply = "Your blood test from ${latest.date.format(DAY_MONTH_YEAR)}: " +
                    if (out == 0) "every result is inside the lab's range."
                    else "$out of ${latest.results.size} results are outside the lab's range. Tap one to see it over time."
                turn.pastFoot = "Read from the report on this phone. Nothing was sent."
                LabSurface.reportMessages(reports)?.let { turn.screen = GenUiEngine.Screen(it) }
            }
            is LabRules.Ask.Test -> {
                Log.i(ROUTER, "\"$q\" → LAB test ${ask.key}")
                turn.pastReply = LabSurface.plainFacts(reports, ask.key)?.removeSuffix(" Ask your doctor what it means for you.")
                turn.pastFoot = "Read from your reports on this phone. Nothing was sent."
                LabSurface.testMessages(reports, ask.key)?.let { turn.screen = GenUiEngine.Screen(it) }
            }
            is LabRules.Ask.Explain -> {
                Log.i(ROUTER, "\"$q\" → LAB explain ${ask.key}")
                turn.status = "Explaining on this phone with Gemini Nano"
                // Only on the phone: a lab result never goes to the cloud. The facts in the prompt come from the report.
                val text = LabSurface.explainPrompt(reports, ask.key)?.let { prompt ->
                    runCatching { TextTask.clean(graph.ai.onDeviceText(prompt).value) }.getOrNull()?.takeIf { it.isNotBlank() }
                }
                turn.pastReply = text ?: LabSurface.plainFacts(reports, ask.key)
                turn.pastFoot = if (text != null) "Explained on this phone by Gemini Nano. Nothing was sent. Kept doesn't diagnose."
                    else "Gemini Nano wasn't available, so these are just the facts from your report."
            }
        }
        return true
    }

    // The router picks the agent. With a note pinned, a statement is kept only when the user says so ("remember…"),
    // and what would go to the general agent goes to memory, which has the pinned note.
    private suspend fun route(turn: Turn, request: String, forced: Intent?, allowSave: Boolean, pin: Focus?) {
        val q = turn.question
        val decided = forced?.let { Router.Decision(it, "user") }
            ?: graph.router.route(q, allowSave && (pin == null || RouterRules.isSave(q)))
        val intent = if (pin != null && forced == null && decided.intent == Intent.GENERAL && !WorldClock.asks(q)) Intent.MEMORY
            else decided.intent
        Log.i(ROUTER, "\"$q\" → $intent (${decided.by})")
        when (intent) {
            Intent.DEVICE -> device(turn, request)
            Intent.HEALTH -> health(turn)
            Intent.SAVE -> save(turn)
            Intent.GENERAL -> general(turn)
            Intent.KEPT_ACTION -> if (!keptAction(turn)) memory(turn, pin)
            // Told, not asked ("My name is Pramod, I'm an engineer"): memory learns it; Kept replies.
            Intent.MEMORY -> if (pin == null && RouterRules.tells(q)) told(turn) else memory(turn, pin)
        }
    }

    private suspend fun device(turn: Turn, request: String) {
        turn.status = "Understanding the request on this phone"
        val all = graph.device.understandAll(request)
        if (all.size == 1) {
            val d = DeviceTurn(request)
            turn.device = d
            var u = withLastAnswer(all[0].second, turn)
            // The reply didn't help ("4 December" to "What time?"): asking the same question again would trap every
            // later message in it. Say what's missing once, and let the next message start fresh.
            if (u is Understanding.Clarify && u.question == turn.answersQuestion)
                u = Understanding.NotUnderstood("I still couldn't tell from that. Say the whole request again with what's missing, " +
                    "for example \"remind me to see the doctor on 4 December at 9am\"")
            show(d, u)
            return
        }
        // Several commands in one message: each gets its own card and runs in order. Harmless steps run at once; after
        // a step opens another app, the rest wait for a tap (Android blocks launches from the background).
        val steps = all.mapIndexed { i, (text, _) -> DeviceTurn(text).also { it.step = "Step ${i + 1} of ${all.size}" } }
        turn.device = steps.first()
        turn.moreDevices += steps.drop(1)
        turn.busy = false
        var leftKept = false
        steps.zip(all).forEach { (d, step) ->
            val u = withLastAnswer(step.second, turn)
            d.understanding = u
            val plan = runsAtOnce(u)
            if (!leftKept && plan != null) {
                runNow(d, plan, fallback = false)
                leftKept = d.result is DeviceResult.Opened || d.result is DeviceResult.OpenCamera
            }
        }
    }

    private suspend fun health(turn: Turn) {
        val req = HealthRules.parse(turn.question) ?: HealthRequest.Ask(turn.question)
        if (req is HealthRequest.Open) {
            events.send(ChatEvent.OpenHealth)
            return
        }
        val h = HealthTurn(req)
        turn.health = h
        when (req) {
            is HealthRequest.Query -> {
                turn.status = "Adding up your logs on this phone"
                h.text = graph.health.answer(req, withCard = HealthSurface.componentFor(req) != null)
                // The matching health card under the answer, laid out on the phone.
                HealthSurface.messages(graph, req)?.let { turn.screen = GenUiEngine.Screen(it) }
            }
            is HealthRequest.Ask -> {
                turn.status = "Reading your health log on this phone"
                h.byModel = true
                h.text = graph.health.chat(turn.question, history(turn))
            }
            is HealthRequest.LogWeight -> {
                h.weightId = graph.health.logWeight(req.kg)
                h.text = "Logged ${HealthMath.fmt(req.kg)} kg for today."
                HealthSurface.messages(graph, req)?.let { turn.screen = GenUiEngine.Screen(it) }
            }
            is HealthRequest.LogFood -> {
                turn.status = "Working out the calories"
                h.day = graph.health.day()
                h.outcome = graph.health.analyzeText(req.food, req.meal)
            }
            else -> {}
        }
    }

    // Told, not asked: kept at once as a note (Undo on the card), organised on the phone like any other.
    private suspend fun save(turn: Turn) {
        val text = Agent.cleanSave(turn.question)
        if (text.isBlank()) {
            turn.agent = AgentOutcome.Clarify("What should I keep?")
            return
        }
        turn.status = "Keeping it on this phone"
        turn.saved = SavedTurn(graph.notes.addText(text, LocalDate.now()), text)
    }

    private suspend fun general(turn: Turn) {
        turn.status = "Thinking on this phone"
        val g = GeneralTurn(turn.question)
        turn.general = g
        g.reply = graph.general.answer(turn.question, history(turn), webAvailable = canUseCloud,
            h24 = DateFormat.is24HourFormat(graph.context))
    }

    // A to-do or reminder: a preview to confirm. False when the agent says it is a question for memory after all.
    private suspend fun keptAction(turn: Turn, request: String = turn.question): Boolean {
        turn.status = "Understanding the request on this phone"
        val a = try {
            graph.agent.plan(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "plan failed", e)
            AgentOutcome.Failed("something went wrong on this phone")
        }
        if (a is AgentOutcome.Navigate && a.tool == Tool.LIST_ACTIONS) {
            events.send(ChatEvent.OpenActions)
            return true
        }
        if (a is AgentOutcome.Navigate) return false
        if (a is AgentOutcome.Preview && a.tool == Tool.ADD_ACTION && a.args.dueAt != null) { reminderForm(turn, a); return true }
        // Gemini Nano wouldn't plan it ("on-device model policy"): a clear "remind me to … at …" still gets its form, read
        // by rules. The form is the confirmation, so nothing happens unless the user checks it and taps Set reminder.
        if (a is AgentOutcome.Failed) app.kept.genui.Drafts.of(request, null, java.time.LocalDateTime.now())?.get("reminder")?.let { r ->
            fun f(k: String) = (r[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
            val text = f("text")?.takeIf { it.isNotBlank() } ?: return@let
            Log.i(ROUTER, "\"$request\" → reminder form from rules (the agent couldn't plan it)")
            reminderForm(turn, AgentOutcome.Preview("rules", Tool.ADD_ACTION, app.kept.agent.tasks.PlanArgs(text = text, dueAt = f("when")), "Remind me to $text", null, "rules"))
            return true
        }
        turn.agent = a
        return true
    }

    /**
     * Something the user told Kept in the chat: memory learns it as a source of its own ("said-<time>", never a note),
     * learned like a note (on the phone if it is about health), and Kept replies as a friend would. What memory learned
     * from it appears under the reply once it is learned.
     */
    private suspend fun told(turn: Turn) {
        val q = turn.question.trim()
        val id = app.kept.memory.sources.SourceSync.SAID + turn.at
        turn.status = "Adding this to your memory"
        Log.i(ROUTER, "\"$q\" → TOLD (memory learns it as $id)")
        val added = runCatching {
            graph.sources.put(app.kept.memory.sources.SourceItem(id = id, text = q, kind = "chat", title = q.take(60),
                createdAt = java.time.OffsetDateTime.now(), onPhoneOnly = app.kept.core.privacy.HealthWords.matches(q)))
        }.onFailure { Log.w(TAG, "couldn't add what was told to memory: ${it.javaClass.simpleName}") }.isSuccess
        if (added) graph.learnSoon()
        turn.status = "Answering"
        val reply = runCatching { graph.memoryAgent.ask(q) }.onFailure { Log.w(TAG, "reply to a told message failed: ${it.javaClass.simpleName}") }
            .getOrNull()?.takeIf { it.text.isNotBlank() && !app.kept.retrieval.AskEngine.declined(it.text) }
        turn.outcome = AskOutcome.Answer(reply?.text ?: "Got it. I'll remember that.",
            if (reply != null && !reply.onPhone) app.kept.core.ai.Source.IN_CLOUD else app.kept.core.ai.Source.ON_DEVICE,
            emptyList(), emptySet(), emptyMap(), 0, traceId = reply?.traceId, calls = reply?.calls.orEmpty(), seconds = reply?.seconds)
        if (added) watchLearning(turn, id) else turn.learning = "Kept couldn't add this to your memory just now."
    }

    // Shows what memory learned from [id] once it has: memory's own facts, read back from its graph.
    private fun watchLearning(turn: Turn, id: String) = launch {
        turn.learning = "Adding to your memory…"
        val until = System.currentTimeMillis() + 3 * 60_000L
        while (System.currentTimeMillis() < until) {
            kotlinx.coroutines.delay(3_000)
            val mg = withContext(Dispatchers.IO) { graph.noteMemory.graph() } ?: continue
            // Facts ("You work as an engineer") and preferences ("wants to work for Google…") learned from this message.
            val facts = mg.facts.filter { it.origin?.endsWith(id) == true }.mapNotNull { mg.sentence(it) } +
                mg.preferences.filter { it.origin?.endsWith(id) == true }.map { it.text }
            if (facts.isNotEmpty()) { turn.learned = facts.distinct(); turn.learning = null; return@launch }
        }
        turn.learning = "Memory hasn't learned anything from this yet. It will try again in the background."
    }

    private suspend fun memory(turn: Turn, pin: Focus?) {
        if (pin == null) designCard(turn)
        turn.outcome = try {
            graph.ask.ask(turn.question, history = history(turn), focus = pin, onParsed = { turn.status = "Answering from your notes" })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "ask failed", e)
            AskOutcome.Failed("", emptyList(), emptyMap())
        }
    }

    // The last two exchanges before [before], for follow-ups ("and what about her?").
    private fun history(before: Turn): List<Pair<String, String>> =
        turns.takeWhile { it !== before }.filter { it.marker == null }.takeLast(2).mapNotNull { tr ->
            val reply = (tr.general?.web as? GeneralAgent.Reply.Web)?.text?.replace(Regex("\\s?\\[\\d+]"), "")
                ?: (tr.general?.reply as? GeneralAgent.Reply.Text)?.text
                ?: (tr.outcome as? AskOutcome.Answer)?.text
                ?: tr.health?.text
                ?: (tr.task?.result as? TextTaskAgent.Result.Done)?.text
                ?: tr.pastReply
            reply?.takeIf { tr.question.isNotBlank() }?.let { tr.question to it }
        }

    // ------------------------------------------------------------------ photos and documents

    /** Sorts a photo on the phone: a meal goes to the health log (calories from Gemini); anything else is kept as a note. */
    fun askPhoto(file: File) {
        val turn = Turn("", photo = file.absolutePath)
        turns += turn
        launch(turn) {
            turn.status = "Looking at your photo on this phone"
            when (PhotoSort.kind(graph.ai, file)) {
                PhotoSort.Kind.MEAL -> mealFromPhoto(turn, file)
                null -> turn.choice = PhotoChoice(file)
                else -> keepPhoto(turn, file, "Sorted by Gemini Nano on this phone. Nothing left it.")
            }
        }
    }

    /** The user said what a photo is, after Gemini Nano couldn't tell. */
    fun pickedPhoto(turn: Turn, choice: PhotoChoice, meal: Boolean) {
        turn.busy = true
        launch(turn) {
            if (meal) mealFromPhoto(turn, choice.file) else keepPhoto(turn, choice.file, "Kept on this phone. Nothing left it.")
        }
    }

    /** Keeps a shared or picked file: an image is sorted like a photo; anything else is kept as a document note. */
    fun askDoc(uri: Uri, mime: String?) {
        if (mime?.startsWith("image/") == true) {
            launch {
                val file = File(photosDir(), "photo-${System.currentTimeMillis()}.jpg")
                val copied = withContext(Dispatchers.IO) {
                    runCatching { graph.context.contentResolver.openInputStream(uri)!!.use { i -> file.outputStream().use { i.copyTo(it) } } }.isSuccess
                }
                if (copied) askPhoto(file)
            }
            return
        }
        val turn = Turn("Added a document")
        turns += turn
        launch(turn) {
            turn.status = "Keeping it on this phone"
            turn.saved = SavedTurn(graph.notes.addFile(uri, mime, LocalDate.now()), "", reading = true)
        }
    }

    private suspend fun keepPhoto(turn: Turn, file: File, sortedBy: String) {
        turn.saved = SavedTurn(graph.notes.addPhotoFile(file, LocalDate.now()), "", file.absolutePath, sortedBy)
    }

    private suspend fun mealFromPhoto(turn: Turn, file: File) {
        val food = PhotoSort.moveTo(file, graph.health.newPhotoFile())
        turn.photo = food.absolutePath
        turn.status = "Working out the calories with Gemini"
        val h = HealthTurn(HealthRequest.LogFood("photo", null))
        h.day = graph.health.day()
        val outcome = graph.health.analyzePhoto(food)
        if (outcome is Health.Outcome.NotFood) {
            // Gemini says it isn't food after all: keep it as a photo instead.
            val back = PhotoSort.moveTo(food, File(photosDir(), food.name.replace("meal-", "photo-")))
            turn.photo = back.absolutePath
            keepPhoto(turn, back, "Not food, so Kept kept it as a photo.")
        } else {
            h.outcome = outcome
            turn.health = h
        }
    }

    private fun photosDir() = File(graph.context.filesDir, "photos").apply { mkdirs() }

    // ------------------------------------------------------------------ Home suggestions and found documents

    /** "Remind me" from a suggestion: the to-do preview, filled in on the phone (no model call). [at] is ISO local. */
    fun remind(text: String, at: String, briefKey: String? = null) {
        val due = runCatching { LocalDateTime.parse(at) }.getOrNull() ?: return
        val task = text.trim().trimEnd('.').replaceFirstChar { it.uppercase() }
        val turn = Turn("Remind me to ${task.replaceFirstChar { it.lowercase() }}")
        turn.busy = false
        turn.briefKey = briefKey
        turns += turn
        turn.agent = AgentOutcome.Preview(UUID.randomUUID().toString(), Tool.ADD_ACTION, PlanArgs(text = task, dueAt = due.toString()),
            "Add to-do: $task", "Reminder " + due.format(REMINDER_AT), "brief")
    }

    /**
     * A look-ahead's finding (agent/loop): what Kept found for tomorrow's plans with Google Search, shown as a web answer
     * with its sources and Google's Search suggestions (which a grounded answer must be shown with). Read from the
     * loop's database on the phone; nothing is sent.
     *
     * @param messageId The check-in message the user tapped.
     */
    fun showLook(messageId: Long) = viewModelScope.launch {
        val m = runCatching { app.kept.agent.loop.Loop.db(graph.context).message(messageId) }.getOrNull() ?: return@launch
        val o = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(m.detail ?: return@launch).jsonObject }.getOrNull() ?: return@launch
        fun str(e: kotlinx.serialization.json.JsonElement?) = (e as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        val sources = (o["sources"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { it as? kotlinx.serialization.json.JsonObject }
            .map { s -> app.kept.agent.general.WebSource(str(s["title"]) ?: "Source", str(s["uri"]), str(s["domain"])) }
        val queries = (o["queries"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { str(it) }
        val turn = Turn("Before tomorrow: ${m.actTitle ?: m.title}")
        turn.busy = false
        turns += turn
        val g = GeneralTurn(turn.question)
        turn.general = g
        g.reply = GeneralAgent.Reply.Text("Kept looked ahead at this with Google Search and found something worth knowing.", cloud = true, by = "lookahead")
        g.web = GeneralAgent.Reply.Web(str(o["text"]).orEmpty(), sources, queries, str(o["widget"]))
        // Shown once, with its sources and Search suggestions; then forgotten (it is never kept longer than needed).
        runCatching { app.kept.agent.loop.Loop.db(graph.context).clearDetail(messageId) }
    }

    /** "Add to calendar": the device agent's calendar event, filled in from a suggestion or a document. [at] is ISO local. */
    fun addEvent(title: String, at: String, briefKey: String? = null) {
        val turn = Turn("Add “$title” to my calendar")
        turn.busy = false
        turn.briefKey = briefKey
        turns += turn
        val d = DeviceTurn(turn.question)
        turn.device = d
        show(d, DeviceValidator.validate(DeviceCall(DeviceTool.CREATE_EVENT, mapOf("title" to title, "datetime" to at), Engine.RULES)))
    }

    /** "Add to calendar" on a found document with an appointment in it. */
    fun addToCalendar(doc: FoundDoc) {
        val at = doc.appointmentAt ?: return
        addEvent(listOfNotNull(doc.appointmentWhat, doc.merchant?.let { "at $it" }).joinToString(" ").ifBlank { doc.title }, at.toString())
    }

    // ------------------------------------------------------------------ actions on a turn

    /** Runs a phone action the user tapped (or a harmless one at once). [fallback]: open the app instead. */
    fun runDevice(d: DeviceTurn, plan: DevicePlan, fallback: Boolean) {
        launch { runNow(d, plan, fallback) }
    }

    /**
     * Runs a phone action once the user answered the permission prompt. Without calendar access, reading the
     * calendar can't work at all; other actions fall back to opening the app.
     */
    fun afterPermission(d: DeviceTurn, plan: DevicePlan, granted: Boolean) {
        if (granted || plan.tool !in CALENDAR_READS) runDevice(d, plan, fallback = !granted)
        else d.result = DeviceResult.Failed("Kept can't read your calendar without calendar access.")
    }

    /** Asks cloud Gemini (names hidden) to understand a phone command the phone couldn't. */
    fun understandInCloud(turn: Turn, d: DeviceTurn) {
        turn.busy = true
        launch(turn) {
            d.understanding = null
            turn.status = "Asking Gemini in the cloud, names hidden"
            show(d, withLastAnswer(graph.device.understandInCloud(d.request), turn))
        }
    }

    /** Undoes a phone action, by its audit id. */
    fun undoDevice(d: DeviceTurn, auditId: Long) {
        launch { graph.agent.undo(auditId).let { ok -> d.undone = ok; d.undoFailed = !ok } }
    }

    /** Runs a to-do or reminder the user confirmed. Asks for the notification permission first if it has a reminder. */
    fun confirm(turn: Turn, preview: AgentOutcome.Preview) {
        launch {
            val needsNotifications = preview.args.dueAt != null &&
                ContextCompat.checkSelfPermission(graph.context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            if (needsNotifications) events.send(ChatEvent.AskNotificationPermission)
            turn.auditId = graph.agent.execute(preview)
            if (turn.auditId != null) briefDone(turn)
        }
    }

    /**
     * Acts on a form in a card (A2UI): the user reviewed the fields and tapped its button, so this is their
     * confirmation. The fields are checked here, on the phone; nothing in the card runs anything itself.
     *
     * A reminder is set like a confirmed one; an event opens the calendar app filled in, to save there; a note is
     * saved; an expense is saved as a note ("Spent £12.50 on lunch."). What happened is shown under the card.
     */
    fun submitForm(turn: Turn, f: Map<String, Any?>) {
        // Once per form: a second tap (after scrolling the card away and back) must not add it again.
        if (turn.formSent) return
        turn.formSent = true
        launch {
            turn.done = runCatching { formAction(turn, f).also { briefDone(turn) } }
                .onFailure { e ->
                    Log.w(ROUTER, "form submit failed: ${e.javaClass.simpleName}")
                    // The form comes back with what the user entered, so they can fix it and submit again.
                    (f["form"] as? String)?.let { form -> showForm(turn, form, f.filterKeys { it != "form" }.mapNotNull { (k, v) -> v?.let { k to it.toString() } }.toMap()) }
                }
                .getOrElse { e -> (e as? FormProblem)?.message ?: "I couldn't do that. Check the fields and try again." }
        }
    }

    /** A form the user can fix: the message says what to change. */
    private class FormProblem(message: String) : Exception(message)

    // What a submitted form does; the text shown under it, or null when a card already says it (a reminder's Done card).
    private suspend fun formAction(turn: Turn, f: Map<String, Any?>): String? {
        fun v(k: String) = f[k]?.toString()?.trim().orEmpty()
        val fmt = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", java.util.Locale.UK)
        return when (v("form")) {
            "reminder" -> {
                require(v("text").isNotBlank()) { "empty reminder" }
                val at = java.time.LocalDateTime.parse(v("when"))
                // As the agent's own check: a reminder in the past would never ring.
                if (!at.isAfter(java.time.LocalDateTime.now())) throw FormProblem("That time has already passed. Pick a later time and tap Set reminder again.")
                v("actionId").toLongOrNull()?.let { id ->
                    val p = AgentOutcome.Preview(java.util.UUID.randomUUID().toString(), Tool.SET_DUE_DATE,
                        app.kept.agent.tasks.PlanArgs(actionId = id, dueAt = at.toString()), "Remind me about “${v("text")}”, ${at.format(fmt)}", null, "genui")
                    turn.auditId = graph.agent.execute(p)
                    turn.agent = p
                    return null
                }
                if (ContextCompat.checkSelfPermission(graph.context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    events.send(ChatEvent.AskNotificationPermission)
                val p = AgentOutcome.Preview(java.util.UUID.randomUUID().toString(), app.kept.agent.tasks.Tool.ADD_ACTION,
                    app.kept.agent.tasks.PlanArgs(text = v("text"), dueAt = at.toString()),
                    "Remind me to ${v("text").let { t -> if (t.getOrNull(1)?.isUpperCase() == true) t else t.replaceFirstChar { it.lowercase() } }}, ${at.format(fmt)}", null, "genui")
                // The usual Done card, with Undo and See to-dos.
                turn.auditId = graph.agent.execute(p)
                turn.agent = p
                null
            }
            "event" -> {
                require(v("title").isNotBlank()) { "empty event" }
                val at = java.time.LocalDateTime.parse(v("when")).atZone(java.time.ZoneId.systemDefault())
                val i = android.content.Intent(android.content.Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
                    .putExtra(android.provider.CalendarContract.Events.TITLE, v("title"))
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, at.toInstant().toEpochMilli())
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, at.plusHours(1).toInstant().toEpochMilli())
                    .putExtra(android.provider.CalendarContract.Events.EVENT_LOCATION, v("place"))
                    .putExtra(android.provider.CalendarContract.Events.DESCRIPTION, if (v("with").isNotBlank()) "With ${v("with")}" else "")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                graph.context.startActivity(i)
                "Opened in your calendar to save: ${v("title")}, ${at.toLocalDateTime().format(fmt)}."
            }
            "note" -> { require(v("text").isNotBlank()) { "empty note" }; graph.notes.addText(v("text"), java.time.LocalDate.now()); "Saved to your notes." }
            "expense" -> {
                val amt = v("amount").removePrefix("£").toDouble()
                require(amt > 0 && v("what").isNotBlank()) { "bad expense" }
                // "Lunch" reads "lunch" inside a sentence; a name or a shop in capitals ("ARGOS", "Fernhill Books") stays.
                val what = v("what").let { w -> if (w.getOrNull(1)?.isUpperCase() == true || ' ' in w && w.split(' ').drop(1).any { it.firstOrNull()?.isUpperCase() == true }) w else w.replaceFirstChar { it.lowercase() } }
                graph.notes.addText("Spent £%.2f on %s.".format(java.util.Locale.UK, amt, what), java.time.LocalDate.parse(v("date")))
                "Logged £%.2f for %s.".format(java.util.Locale.UK, amt, what)
            }
            else -> error("unknown form")
        }
    }

    /** The user cancelled a to-do or reminder: nothing changes. */
    fun cancel(turn: Turn) {
        turn.agent = null
        turn.done = "Cancelled. Nothing was changed."
    }

    /** Undoes a to-do or reminder, by its audit id. */
    fun undo(turn: Turn, auditId: Long) {
        launch { turn.undone = graph.agent.undo(auditId) }
    }

    /**
     * Records the user's thumbs up or down on an answer; tapping the same one again clears it. After a thumbs-down
     * the stored facts the answer relied on are listed on the turn.
     *
     * @param verdict "up" or "down".
     */
    fun feedback(turn: Turn, traceId: String, verdict: String) {
        val next = if (turn.feedback == verdict) null else verdict
        turn.feedback = next
        if (next != "down") turn.factsUsed = null
        launch {
            val used = runCatching { graph.memoryAgent.feedback(traceId, next) }.onFailure { Log.w(TAG, "feedback failed", it) }.getOrNull()
            if (next == "down" && turn.feedback == "down") turn.factsUsed = used.orEmpty()
        }
    }

    /** What a web search for this general question would send, so the user can check it first. */
    suspend fun webPlan(turn: Turn, g: GeneralTurn): GeneralAgent.WebPlan = graph.general.webPlan(g.message, history(turn), g.include)

    /** Runs the web search the user approved. */
    fun searchWeb(g: GeneralTurn, plan: GeneralAgent.WebPlan) {
        launch {
            g.webBusy = true
            g.web = graph.general.search(plan)
            g.webBusy = false
        }
    }

    /** Redoes a text task with cloud Gemini (names hidden) when Gemini Nano couldn't. */
    fun taskInCloud(tt: TaskTurn) {
        launch {
            tt.working = true
            tt.result = graph.textTask.inCloud(tt.request, tt.source)
            tt.working = false
        }
    }

    // ------------------------------------------------------------------ the conversation

    /** Pins a note: questions are answered from it first, and a marker shows where that started. */
    fun pin(f: Focus) {
        focus = f
        turns += Turn("").apply { busy = false; marker = "Asking about this note: " + f.label }
    }

    /** Stops answering from the pinned note. */
    fun unpin() {
        focus = null
    }

    /**
     * Clears the conversation, here and on the phone.
     *
     * @return The turns removed, so they can be brought back with [restore]; null if a turn is still busy.
     */
    fun clear(): List<Turn>? {
        if (busy) return null
        val past = turns.toList()
        ConversationStore.clear(graph.context)
        focus = null
        return past
    }

    /** Brings back turns removed by [clear]. */
    fun restore(past: List<Turn>) {
        turns.addAll(0, past)
    }

    // The conversation is app-wide, so its work runs on the app's scope: a question asked just before the user leaves
    // still gets its answer, and a half-done save or to-do is not cancelled with the screen.
    private fun launch(block: suspend CoroutineScope.() -> Unit) = graph.scope.launch(Dispatchers.Main, block = block)

    // The same, for work that fills in [turn]: the turn stops being busy however the work ends, so the next message
    // is never refused.
    private fun launch(turn: Turn, block: suspend CoroutineScope.() -> Unit) = launch {
        try {
            block()
        } finally {
            turn.busy = false
        }
    }

    private fun show(d: DeviceTurn, u: Understanding) {
        d.understanding = u
        // Harmless, reversible, read-only steps (T0) run at once; T1 waits for a tap; T2 opens the app on a tap.
        runsAtOnce(u)?.let { runDevice(d, it, fallback = false) }
    }

    // "Share that", "copy that": the text is Kept's last answer before this turn.
    private fun withLastAnswer(u: Understanding, turn: Turn): Understanding {
        val plan = (u as? Understanding.Ready)?.plan?.takeIf { it.text["text"] == DeviceValidator.LAST } ?: return u
        val last = history(turn).lastOrNull()?.second?.replace(Regex("\\s?\\[\\d+]"), "")?.trim() ?: return u
        return Understanding.Ready(plan.copy(text = plan.text + ("text" to last), detail = "“${last.take(80)}${if (last.length > 80) "…" else ""}”"))
    }

    private fun runsAtOnce(u: Understanding?): DevicePlan? =
        (u as? Understanding.Ready)?.plan?.takeIf { it.tier == Tier.T0 && !it.asReminder }

    private suspend fun runNow(d: DeviceTurn, plan: DevicePlan, fallback: Boolean) {
        d.working = true
        val (result, audit) = runCatching { graph.device.run(plan, fallback) }.getOrElse {
            Log.w(TAG, "device action failed", it)
            DeviceResult.Failed("I couldn't do that just now. Try again in a moment.") to null
        }
        d.working = false
        d.result = result
        d.auditId = audit
        if (result is DeviceResult.Done || result is DeviceResult.Opened) turns.firstOrNull { it.device === d }?.let(::briefDone)
        if (result is DeviceResult.OpenCamera) events.send(ChatEvent.OpenCamera)
    }

    // A Home suggestion acted on here is done once the user confirms it (not when they tapped it on Home).
    private fun briefDone(turn: Turn) {
        turn.briefKey?.let { Brief(graph, graph.context).mark(it, "done") }
        turn.briefKey = null
    }

    private companion object {
        const val TAG = "Kept"
        const val ROUTER = "KeptRouter"
        val CALENDAR_READS = setOf(DeviceTool.READ_CALENDAR, DeviceTool.FREE_TIME)
        val DAY_MONTH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)
        val REMINDER_AT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM 'at' HH:mm", Locale.UK)
    }
}
