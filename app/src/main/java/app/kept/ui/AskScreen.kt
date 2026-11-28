package app.kept.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import app.kept.AppGraph
import app.kept.agent.Agent
import app.kept.agent.AgentOutcome
import app.kept.agent.Tool
import app.kept.ai.Source
import app.kept.retrieval.AskOutcome
import app.kept.retrieval.Citation
import app.kept.retrieval.Fusion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One exchange in the conversation. Kept's side fills in as the work finishes. */
class Turn(val question: String, photo: String? = null, val at: Long = System.currentTimeMillis()) {
    /** A photo the user added (shown in their bubble); moves with the file when a meal goes to the food folder. */
    var photo by mutableStateOf(photo)
    /** The Home suggestion this turn came from: marked done when the user confirms (Cancel keeps the suggestion). */
    var briefKey: String? = null
    /** Told, not asked: what Kept kept. */
    var saved by mutableStateOf<SavedTurn?>(null)
    var choice by mutableStateOf<PhotoChoice?>(null)
    var busy by mutableStateOf(true)
    var status by mutableStateOf("Searching your notes on this phone")
    var outcome by mutableStateOf<AskOutcome?>(null)
    var screen by mutableStateOf<app.kept.genui.GenUiEngine.Screen?>(null)
    var agent by mutableStateOf<AgentOutcome?>(null)
    var auditId by mutableStateOf<Long?>(null)
    var undone by mutableStateOf(false)
    var done by mutableStateOf<String?>(null)
    /** Set when the router sent this turn to the device agent or the general agent. */
    var device by mutableStateOf<DeviceTurn?>(null)
    var general by mutableStateOf<GeneralTurn?>(null)
    var health by mutableStateOf<HealthTurn?>(null)
    /** The second and later steps when one message became several phone commands. */
    val moreDevices = androidx.compose.runtime.mutableStateListOf<DeviceTurn>()
    /** The user's verdict on this answer: "up", "down" or null. */
    var feedback by mutableStateOf<String?>(null)
    /** After a thumbs-down: the stored facts the answer relied on, each with whether it is still current. */
    var factsUsed by mutableStateOf<List<Pair<String, Boolean>>?>(null)
    /** Loaded from the saved conversation: shown as it was, with citations opening their notes. */
    var restored = false
    /** "Asking about: …" — where a note or insight was pinned; drawn as a marker in the stream, not a question. */
    var marker: String? = null
    /** A saved turn's one-line record of what can't come back live (a phone command, a health answer…). */
    var pastReply: String? = null
    var pastFoot: String? = null
    /** Summarise / rewrite / translate / proofread a text (a pinned note, Kept's last result, or text after a colon). */
    var task by mutableStateOf<TaskTurn?>(null)
    /** Part of the debug catalogue tour ([CatalogTour]): shown, never saved. */
    var tour = false
}

/** A text task in the conversation: what was asked, on which text, and the result once it's written. */
class TaskTurn(val request: app.kept.agent.TextTask.Request, val source: String, val of: String) {
    var result by mutableStateOf<app.kept.agent.TextTaskAgent.Result?>(null)
    var working by mutableStateOf(false)
}

/** The one conversation: kept in memory while the app runs and saved on the phone ([ConversationStore]). */
object Conversation { val turns = mutableStateListOf<Turn>() }

/**
 * The assistant: a conversation with Kept (the mascot). Your questions on the right in ink bubbles; Kept's answers
 * on the left as white cards: a screen designed for the question, a cited reply, and the notes it looked at.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskScreen(graph: AppGraph, initial: String? = null, onBack: () -> Unit, onOpenNote: (Long) -> Unit, onOpenActions: () -> Unit = {},
              onShowGraph: (Set<Long>) -> Unit = {}, onSpeak: () -> Unit = {},
              onOpenHealth: () -> Unit = {}, onLedger: () -> Unit = {},
              attach: Attach? = null, listen: Boolean = false, type: Boolean = false, onConsumed: () -> Unit = {},
              onReflect: ((String) -> Unit)? = null, onOpenEntity: ((Long) -> Unit)? = null) {
    val t = LocalTokens.current
    val turns = Conversation.turns
    // The saved conversation comes back the first time Ask opens, and is saved as it goes.
    LaunchedEffect(Unit) { ConversationStore.start(graph.context, graph.scope) }
    var cleared by remember { mutableStateOf<List<Turn>?>(null) }
    LaunchedEffect(cleared) { if (cleared != null) { kotlinx.coroutines.delay(7000); cleared = null } }
    var draft by remember { mutableStateOf("") }
    var trace by remember { mutableStateOf<Pair<Turn, Citation>?>(null) }
    var starters by remember { mutableStateOf(emptyList<String>()) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val ctx = LocalContext.current
    val list = rememberLazyListState()
    var voiceError by remember { mutableStateOf<String?>(null) }
    lateinit var sendVoice: (String) -> Unit
    val voice = remember { VoiceInput(ctx, onPartial = { draft = it }, onFinal = { sendVoice(it) }, onError = { voiceError = it }) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { voice.release() } }

    LaunchedEffect(Unit) {
        val people = graph.db.retrieval().recentPeople(2)
        // One suggestion per kind of help, so each agent is discoverable: memory, documents, health, the phone, plans.
        starters = listOfNotNull(people.firstOrNull()?.let { "Who is $it?" }, "What do I need to do this week?", "Find my latest receipt",
            "How many calories have I had today?", "What time is it in Tokyo?", "Plan dinner with ${people.firstOrNull() ?: "a friend"} next Friday")
    }

    /** A note or insight the user pinned: questions are answered from it first, until they clear it. */

    var focus by remember { mutableStateOf<app.kept.retrieval.Focus?>(null) }

    lateinit var photosRef: PhotoTaker

    // ---- device agent: run a plan, ask for permissions just in time, undo
    var pendingPermission by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        pendingPermission?.invoke(res.values.all { it }); pendingPermission = null
    }
    suspend fun runDeviceNow(d: DeviceTurn, plan: app.kept.agent.device.DevicePlan, fallback: Boolean) {
        d.working = true
        val (r, audit) = runCatching { graph.device.run(plan, fallback) }
            .getOrElse { android.util.Log.w("Kept", "device action failed", it); app.kept.agent.device.DeviceResult.Failed("I couldn't do that just now. Try again in a moment.") to null }
        d.working = false; d.result = r; d.auditId = audit
        if (r is app.kept.agent.device.DeviceResult.Done || r is app.kept.agent.device.DeviceResult.Opened) turns.firstOrNull { it.device === d }?.let { briefConfirmed(graph, ctx, it) }
        if (r is app.kept.agent.device.DeviceResult.OpenCamera) photosRef.camera()
    }
    fun runDevice(d: DeviceTurn, plan: app.kept.agent.device.DevicePlan, fallback: Boolean) {
        graph.scope.launch(Dispatchers.Main) { runDeviceNow(d, plan, fallback) }
    }
    fun allowAndRun(d: DeviceTurn, plan: app.kept.agent.device.DevicePlan, perms: List<String>) {
        pendingPermission = { granted ->
            if (granted || plan.tool !in setOf(app.kept.agent.device.DeviceTool.READ_CALENDAR, app.kept.agent.device.DeviceTool.FREE_TIME)) runDevice(d, plan, fallback = !granted)
            else d.result = app.kept.agent.device.DeviceResult.Failed("Kept can't read your calendar without calendar access.")
        }
        permissions.launch(perms.toTypedArray())
    }
    fun showDevice(d: DeviceTurn, u: app.kept.agent.device.Understanding) {
        d.understanding = u
        // T0 (harmless, reversible, read-only) runs at once; T1 waits for a tap; T2 opens the app on a tap.
        if (u is app.kept.agent.device.Understanding.Ready && u.plan.tier == app.kept.agent.device.Tier.T0 && !u.plan.asReminder) runDevice(d, u.plan, false)
    }
    /** "Add to calendar" on a found document: the device agent's calendar event, filled in from the document (one tap). */
    fun addEvent(title: String, at: String, briefKey: String? = null) {
        val turn = Turn("Add “$title” to my calendar"); turn.busy = false; turn.briefKey = briefKey; turns += turn
        val dt = DeviceTurn(turn.question); turn.device = dt
        showDevice(dt, app.kept.agent.device.DeviceValidator.validate(app.kept.agent.device.DeviceCall(app.kept.agent.device.DeviceTool.CREATE_EVENT,
            mapOf("title" to title, "datetime" to at), app.kept.agent.device.Engine.RULES)))
    }
    fun addToCalendar(d: app.kept.retrieval.FoundDoc) {
        val at = d.appointmentAt ?: return
        addEvent(listOfNotNull(d.appointmentWhat, d.merchant?.let { "at $it" }).joinToString(" ").ifBlank { d.title }, at.toString())
    }
    /** "Remind me" from a suggestion: the same preview the action agent shows, filled in on the phone (no model call). */
    fun remind(text: String, at: String, briefKey: String? = null) {
        val due = runCatching { java.time.LocalDateTime.parse(at) }.getOrNull() ?: return
        val task = text.trim().trimEnd('.').replaceFirstChar { it.uppercase() }
        val turn = Turn("Remind me to ${task.replaceFirstChar { it.lowercase() }}"); turn.busy = false; turn.briefKey = briefKey; turns += turn
        turn.agent = AgentOutcome.Preview(java.util.UUID.randomUUID().toString(), Tool.ADD_ACTION, app.kept.agent.PlanArgs(text = task, dueAt = due.toString()),
            "Add to-do: $task", "Reminder " + due.format(DateTimeFormatter.ofPattern("EEE d MMM 'at' HH:mm", Locale.UK)), "brief")
    }
    fun history(before: Turn) = turns.takeWhile { it !== before }.filter { it.marker == null }.takeLast(2).mapNotNull { tr ->
        ((tr.general?.web as? app.kept.agent.GeneralAgent.Reply.Web)?.text?.replace(Regex("\\s?\\[\\d+]"), "")
            ?: (tr.general?.reply as? app.kept.agent.GeneralAgent.Reply.Text)?.text ?: (tr.outcome as? AskOutcome.Answer)?.text ?: tr.health?.text
            ?: (tr.task?.result as? app.kept.agent.TextTaskAgent.Result.Done)?.text
            ?: tr.pastReply)?.takeIf { tr.question.isNotBlank() }?.let { tr.question to it }
    }

    fun ask(q: String, force: app.kept.agent.Intent? = null, allowSave: Boolean = true) {
        val question = q.trim()
        if (question.isBlank() || turns.lastOrNull()?.busy == true) return
        // A short reply to the device agent's question finishes that request ("Set an alarm" → "What time?" → "6:30").
        val waiting = turns.lastOrNull()?.device?.takeIf { it.understanding is app.kept.agent.device.Understanding.Clarify && it.result == null }
        var forced = force
        if (forced == null && waiting != null && question.split(Regex("\\s+")).size <= 8 && !question.endsWith("?") &&
            app.kept.agent.device.DeviceRules.parse(question) == null && !Agent.looksLikeAction(question)) {
            forced = app.kept.agent.Intent.DEVICE
        }
        val request = if (forced == app.kept.agent.Intent.DEVICE && waiting != null && force == null) "${waiting.request} $question" else question
        val turn = Turn(question); turns += turn; draft = ""
        val genui = app.kept.genui.GenUiEngine(graph)
        graph.scope.launch(Dispatchers.Main) {
            turn.status = "Working out what you need, on this phone"
            // With a note or insight pinned, a question is about it: no keeping statements unless asked ("remember…"), and
            // what would go to the general agent goes to memory, which has the pinned sources.
            val pin = focus
            // Summarise / rewrite / translate / proofread: on the text itself, not on facts remembered about it.
            val task = if (forced == null) app.kept.agent.TextTask.parse(question) else null
            if (task != null) {
                val lastResult = turns.takeWhile { it !== turn }.lastOrNull { it.task?.result is app.kept.agent.TextTaskAgent.Result.Done }
                    ?.let { (it.task!!.result as app.kept.agent.TextTaskAgent.Result.Done).text }
                // An adjustment ("make it more formal", "now in Japanese") works on what Kept just wrote; a new piece
                // (a summary, "as an email to Tom") is made from the note.
                val justWrote = turns.takeWhile { it !== turn }.lastOrNull { it.marker == null }
                    ?.let { (it.task?.result as? app.kept.agent.TextTaskAgent.Result.Done)?.text }
                    ?.takeIf { app.kept.agent.TextTask.adjusts(task) }
                val source: Pair<String, String>? = task.inline?.let { it to "your text" }
                    ?: justWrote?.let { it to "the last result" }
                    ?: pin?.let { f ->
                        val text = f.insight ?: f.noteIds.mapNotNull { graph.db.notes().get(it)?.text?.takeIf { t -> t.isNotBlank() } }.joinToString("\n\n")
                        text.takeIf { it.isNotBlank() }?.let { it to (if (f.insight != null) "this insight" else "this note") }
                    }
                    ?: lastResult?.let { it to "the last result" }
                if (source != null) {
                    android.util.Log.i("KeptRouter", "\"$question\" → TEXT_TASK ${task.kind} on ${source.second}")
                    val tt = TaskTurn(task, source.first, source.second); turn.task = tt
                    turn.status = "Writing it on this phone with Gemini Nano"
                    tt.result = graph.textTask.onDevice(task, source.first)
                    turn.busy = false; return@launch
                }
            }
            // Medicines: from the user's prescriptions, read on the phone. The answer is the prescription's own words plus dates.
            if (forced == null) {
                val meds = runCatching { graph.medicines.current() }.getOrDefault(emptyList())
                if (meds.isNotEmpty() && app.kept.health.MedRules.asks(question, meds.map { it.med.name })) {
                    android.util.Log.i("KeptRouter", "\"$question\" → MEDICINES")
                    turn.pastReply = app.kept.genui.MedScreen.answer(meds, question)
                    turn.pastFoot = "Read from your prescriptions on this phone. Nothing was sent."
                    app.kept.genui.MedScreen.messages(meds)?.let { turn.screen = app.kept.genui.GenUiEngine.Screen(it, emptyList(), "device", 0L, false, emptyList(), "") }
                    turn.busy = false; return@launch
                }
            }
            // Blood tests: the user's own lab reports, read on the phone. A report, one test, or a plain-words explanation.
            if (forced == null) {
                val reports = runCatching { graph.labs.all() }.getOrDefault(emptyList())
                val tests = reports.flatMap { it.results }.distinctBy { it.key }.map { it.key to app.kept.health.LabRules.names(it) }
                when (val la = if (reports.isEmpty()) null else app.kept.health.LabRules.parse(question, tests)) {
                    null -> {}
                    app.kept.health.LabRules.Ask.Report -> {
                        android.util.Log.i("KeptRouter", "\"$question\" → LAB report")
                        val latest = reports.last(); val out = latest.results.count { it.status == app.kept.extract.LabParser.Status.HIGH || it.status == app.kept.extract.LabParser.Status.LOW }
                        turn.pastReply = "Your blood test from ${latest.date.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.UK))}: " +
                            (if (out == 0) "every result is inside the lab's range." else "$out of ${latest.results.size} results are outside the lab's range. Tap one to see it over time.")
                        turn.pastFoot = "Read from the report on this phone. Nothing was sent."
                        app.kept.genui.LabScreen.reportMessages(reports)?.let { turn.screen = app.kept.genui.GenUiEngine.Screen(it, emptyList(), "device", 0L, false, emptyList(), "") }
                        turn.busy = false; return@launch
                    }
                    is app.kept.health.LabRules.Ask.Test -> {
                        android.util.Log.i("KeptRouter", "\"$question\" → LAB test ${la.key}")
                        turn.pastReply = app.kept.genui.LabScreen.plainFacts(reports, la.key)?.removeSuffix(" Ask your doctor what it means for you.")
                        turn.pastFoot = "Read from your reports on this phone. Nothing was sent."
                        app.kept.genui.LabScreen.testMessages(reports, la.key)?.let { turn.screen = app.kept.genui.GenUiEngine.Screen(it, emptyList(), "device", 0L, false, emptyList(), "") }
                        turn.busy = false; return@launch
                    }
                    is app.kept.health.LabRules.Ask.Explain -> {
                        android.util.Log.i("KeptRouter", "\"$question\" → LAB explain ${la.key}")
                        turn.status = "Explaining on this phone with Gemini Nano"
                        // Only on the phone: a lab result never goes to the cloud. The facts in the prompt come from the report and code.
                        val text = app.kept.genui.LabScreen.explainPrompt(reports, la.key)?.let { p ->
                            runCatching { app.kept.agent.TextTask.clean(graph.ai.general(p).value) }.getOrNull()?.takeIf { it.isNotBlank() }
                        }
                        turn.pastReply = text ?: app.kept.genui.LabScreen.plainFacts(reports, la.key)
                        turn.pastFoot = if (text != null) "Explained on this phone by Gemini Nano. Nothing was sent. Kept doesn't diagnose."
                            else "Gemini Nano wasn't available, so these are just the facts from your report."
                        turn.busy = false; return@launch
                    }
                }
            }
            val route = (forced?.let { app.kept.agent.Router.Decision(it, "user") }
                ?: graph.router.route(question, allowSave && (pin == null || app.kept.agent.RouterRules.isSave(question))))
                .let { r -> if (pin != null && forced == null && r.intent == app.kept.agent.Intent.GENERAL && !app.kept.agent.WorldClock.asks(question)) r.copy(intent = app.kept.agent.Intent.MEMORY) else r }
            android.util.Log.i("KeptRouter", "\"$question\" → ${route.intent} (${route.by})")
            when (route.intent) {
                app.kept.agent.Intent.DEVICE -> {
                    turn.status = "Understanding the request on this phone"
                    val all = graph.device.understandAll(request)
                    if (all.size == 1) {
                        val d = DeviceTurn(request); turn.device = d
                        showDevice(d, all[0].second)
                    } else {
                        // Several commands in one message: each gets its own card and runs in order. Harmless steps run at
                        // once; after a step opens another app, the rest wait for a tap (Android blocks launches from the background).
                        val ds = all.mapIndexed { i, (text, _) -> DeviceTurn(text).also { it.step = "Step ${i + 1} of ${all.size}" } }
                        turn.device = ds.first(); turn.moreDevices += ds.drop(1)
                        turn.busy = false
                        var left = false
                        ds.zip(all).forEach { (d, step) ->
                            val u = step.second; d.understanding = u
                            if (!left && u is app.kept.agent.device.Understanding.Ready && u.plan.tier == app.kept.agent.device.Tier.T0 && !u.plan.asReminder) {
                                runDeviceNow(d, u.plan, false)
                                if (d.result is app.kept.agent.device.DeviceResult.Opened || d.result is app.kept.agent.device.DeviceResult.OpenCamera) left = true
                            }
                        }
                    }
                    turn.busy = false; return@launch
                }
                app.kept.agent.Intent.HEALTH -> {
                    val req = app.kept.health.HealthRules.parse(question) ?: app.kept.health.HealthRequest.Ask(question)
                    if (req is app.kept.health.HealthRequest.Open) { turn.busy = false; onOpenHealth(); return@launch }
                    val h = HealthTurn(req); turn.health = h
                    when (req) {
                        is app.kept.health.HealthRequest.Query -> {
                            turn.status = "Adding up your logs on this phone"
                            h.text = graph.health.answer(req, withCard = app.kept.genui.HealthScreen.componentFor(req) != null)
                            // The matching health card under the answer, laid out on the phone (never by cloud Gemini).
                            app.kept.genui.HealthScreen.messages(graph, req)?.let { turn.screen = app.kept.genui.GenUiEngine.Screen(it, emptyList(), "device", 0L, false, emptyList(), "") }
                        }
                        is app.kept.health.HealthRequest.Ask -> {
                            turn.status = "Reading your health log on this phone"
                            h.byModel = true; h.text = graph.health.chat(question, history(turn))
                        }
                        is app.kept.health.HealthRequest.LogWeight -> {
                            h.weightId = graph.health.logWeight(req.kg)
                            h.text = "Logged ${app.kept.health.HealthMath.fmt(req.kg)} kg for today."
                            app.kept.genui.HealthScreen.messages(graph, req)?.let { turn.screen = app.kept.genui.GenUiEngine.Screen(it, emptyList(), "device", 0L, false, emptyList(), "") }
                        }
                        is app.kept.health.HealthRequest.LogFood -> {
                            turn.status = "Working out the calories"
                            h.day = graph.health.day()
                            h.outcome = graph.health.analyzeText(req.food, req.meal)
                        }
                        else -> {}
                    }
                    turn.busy = false; return@launch
                }
                app.kept.agent.Intent.SAVE -> {
                    // Told, not asked: kept at once as a note (Undo on the card), organised on the phone like any other.
                    val text = Agent.cleanSave(question)
                    if (text.isBlank()) { turn.agent = AgentOutcome.Clarify("What should I keep?"); turn.busy = false; return@launch }
                    turn.status = "Keeping it on this phone"
                    turn.saved = SavedTurn(graph.notes.addText(text, java.time.LocalDate.now()), text)
                    turn.busy = false; return@launch
                }
                app.kept.agent.Intent.GENERAL -> {
                    turn.status = "Thinking on this phone"
                    val g = GeneralTurn(question); turn.general = g
                    g.reply = graph.general.answer(question, history(turn), webAvailable = graph.device.canUseCloud,
                        h24 = android.text.format.DateFormat.is24HourFormat(ctx))
                    turn.busy = false; return@launch
                }
                else -> {}
            }
            if (route.intent == app.kept.agent.Intent.KEPT_ACTION) {
                turn.status = "Understanding the request on this phone"
                val a = try { graph.agent.plan(question) } catch (e: Exception) { android.util.Log.w("Kept", "plan failed", e); AgentOutcome.Failed("something went wrong on this phone") }
                if (a is AgentOutcome.Navigate && a.tool == Tool.LIST_ACTIONS) { turn.busy = false; onOpenActions(); return@launch }
                val p = a as? AgentOutcome.Preview
                turn.status = "Designing the form"
                val s = runCatching { genui.screen(app.kept.retrieval.Query(question, entities = listOfNotNull(p?.args?.personName)), p) }.getOrNull()
                if (s != null && s.hasForm) { turn.screen = s; turn.busy = false; return@launch }
                if (a !is AgentOutcome.Navigate) { turn.agent = a; turn.busy = false; return@launch }
            }
            turn.outcome = try {
                graph.ask.ask(question, history = history(turn), focus = pin, onParsed = { pq ->
                    turn.status = "Designing the answer"
                    // Progressive: the on-device screen at once; the cloud-written one replaces it when it arrives.
                    graph.scope.launch(Dispatchers.Main) { runCatching { genui.screen(pq, useCloud = false) }.getOrNull()?.let { if (turn.screen == null) turn.screen = it } }
                    graph.scope.launch(Dispatchers.Main) { runCatching { genui.screen(pq) }.getOrNull()?.takeIf { it.source == "cloud" }?.let { turn.screen = it } }
                })
            } catch (e: Exception) { android.util.Log.w("Kept", "ask failed", e); AskOutcome.Failed("", emptyList(), emptyMap()) }
            turn.busy = false
        }
    }
    // ---- one camera: Gemini Nano sorts the photo on the phone; only a meal goes on to the cloud for calories
    suspend fun keepPhoto(turn: Turn, file: java.io.File, sortedBy: String) {
        turn.saved = SavedTurn(graph.notes.addPhotoFile(file, java.time.LocalDate.now()), "", file.absolutePath, sortedBy)
    }
    suspend fun mealFromPhoto(turn: Turn, file: java.io.File) {
        val food = app.kept.capture.PhotoSort.moveTo(file, graph.health.newPhotoFile()); turn.photo = food.absolutePath
        turn.status = "Working out the calories with Gemini"
        val h = HealthTurn(app.kept.health.HealthRequest.LogFood("photo", null)); h.day = graph.health.day()
        val o = graph.health.analyzePhoto(food)
        if (o is app.kept.health.Health.Outcome.NotFood) {
            // Gemini says it isn't food after all: keep it as a photo instead.
            val back = app.kept.capture.PhotoSort.moveTo(food, java.io.File(java.io.File(ctx.filesDir, "photos").apply { mkdirs() }, food.name.replace("meal-", "photo-")))
            turn.photo = back.absolutePath; keepPhoto(turn, back, "Not food, so Kept kept it as a photo.")
        } else { h.outcome = o; turn.health = h }
    }
    fun askPhoto(file: java.io.File) {
        val turn = Turn("", photo = file.absolutePath); turns += turn
        graph.scope.launch(Dispatchers.Main) {
            turn.status = "Looking at your photo on this phone"
            when (app.kept.capture.PhotoSort.kind(graph.ai, file)) {
                app.kept.capture.PhotoSort.Kind.MEAL -> mealFromPhoto(turn, file)
                null -> turn.choice = PhotoChoice(file)
                else -> keepPhoto(turn, file, "Sorted by Gemini Nano on this phone. Nothing left it.")
            }
            turn.busy = false
        }
    }
    fun pickedPhoto(turn: Turn, c: PhotoChoice, meal: Boolean) {
        turn.busy = true
        graph.scope.launch(Dispatchers.Main) {
            if (meal) mealFromPhoto(turn, c.file) else keepPhoto(turn, c.file, "Kept on this phone. Nothing left it.")
            turn.busy = false
        }
    }
    fun askDoc(uri: android.net.Uri, mime: String?) {
        if (mime?.startsWith("image/") == true) {
            graph.scope.launch(Dispatchers.Main) {
                val f = java.io.File(java.io.File(ctx.filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.jpg")
                val ok = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    runCatching { ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } } }.isSuccess
                }
                if (ok) askPhoto(f)
            }
            return
        }
        val turn = Turn("Added a document"); turns += turn
        graph.scope.launch(Dispatchers.Main) {
            turn.status = "Keeping it on this phone"
            turn.saved = SavedTurn(graph.notes.addFile(uri, mime, java.time.LocalDate.now()), "", reading = true)
            turn.busy = false
        }
    }
    photosRef = rememberPhotoTaker(onPhoto = { askPhoto(it) }, onFile = { u, m -> askDoc(u, m) })
    LaunchedEffect(attach) {
        when (val a = attach) {
            is Attach.Photo -> { onConsumed(); askPhoto(java.io.File(a.path)) }
            is Attach.Doc -> { onConsumed(); askDoc(a.uri, a.mime) }
            is Attach.Say -> { onConsumed(); ask(a.text) }
            is Attach.Remind -> { onConsumed(); remind(a.text, a.at, a.briefKey) }
            is Attach.Event -> { onConsumed(); addEvent(a.title, a.at, a.briefKey) }
            // A new subject: a fresh conversation about it (earlier turns would only muddle "it" and "him").
            // A new subject: marked in the conversation, which carries on (nothing earlier is lost).
            is Attach.About -> {
                onConsumed(); focus = a.focus
                turns += Turn("").apply { busy = false; marker = (if (a.focus.insight != null) "Asking about this insight: " else "Asking about this note: ") + a.focus.label }
            }
            null -> {}
        }
    }

    sendVoice = { text -> ask(text) }
    fun listenNow() {
        when {
            voice.listening -> voice.stop()
            ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> voice.start()
            else -> { pendingPermission = { ok -> if (ok) voice.start() }; permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }
        }
    }
    LaunchedEffect(listen) { if (listen) { onConsumed(); listenNow() } }
    val inputFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // Focus first, then mark it handled: clearing the request changes this effect's key and would cancel the delay.
    LaunchedEffect(type) { if (type) { kotlinx.coroutines.delay(250); runCatching { inputFocus.requestFocus(); keyboard?.show() }; onConsumed() } }
    LaunchedEffect(voiceError) { voiceError?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_SHORT).show(); voiceError = null } }
    LaunchedEffect(initial) { if (!initial.isNullOrBlank() && turns.lastOrNull()?.question != initial) ask(initial) }
    // Each turn is several list items (day header, question, answer): scroll to the last item, not to the turn's number.
    LaunchedEffect(turns.size) { if (turns.isNotEmpty()) { kotlinx.coroutines.delay(50); list.animateScrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) } }
    // And again when the newest answer lands (a reminder to confirm, a screen, a kept card), so it isn't left below the fold.
    val last = turns.lastOrNull()
    LaunchedEffect(last, last?.busy, last?.agent != null, last?.screen != null, last?.saved != null) {
        if (last != null && !last.busy) { kotlinx.coroutines.delay(120); list.animateScrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) }
    }

    Box(Modifier.fillMaxSize().background(t.canvas)) {
    // A soft pastel glow behind the conversation (Gemini / Nova).
    Box(Modifier.fillMaxWidth().height(420.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(
        listOf(androidx.compose.ui.graphics.Color(0xFFE8E4FF), androidx.compose.ui.graphics.Color(0xFFFDE8F1), t.canvas))))
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().navigationBarsPadding()) {
        val busy = turns.lastOrNull()?.takeIf { it.busy }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
            Spacer(Modifier.weight(1f))
            Row(Modifier.clip(RoundedCornerShape(50)).background(t.card).padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(t.fill), contentAlignment = Alignment.Center) { Mascot(34.dp, glow = false, thinking = busy != null) }
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("Kept", style = MaterialTheme.typography.titleSmall)
                    Text(busy?.status ?: "Your notes stay on this phone", style = MaterialTheme.typography.labelSmall, color = if (busy != null) t.link else t.muted, maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            // One conversation that keeps going (no sessions). The bin clears it, with Undo, like moving a note to the trash.
            if (turns.isNotEmpty()) RoundButton(Icons.Outlined.DeleteOutline, "Clear conversation") {
                if (turns.lastOrNull()?.busy != true) { cleared = turns.toList(); ConversationStore.clear(ctx); focus = null }
            } else Spacer(Modifier.size(48.dp))
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            if (turns.isEmpty()) item { Welcome(starters) { ask(it) } }
            var day: String? = null
            turns.forEach { turn ->
                val d = Instant.ofEpochMilli(turn.at).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                if (d != day) { day = d; item { Text(dayLabel(d), style = MaterialTheme.typography.bodySmall, color = t.faint,
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
                if (turn.marker != null) { item(key = "m-${turn.at}") { Marker(turn.marker!!) }; return@forEach }
                item(key = "q-${turn.at}") { Mine(turn) }
                item(key = "a-${turn.at}") {
                    turn.pastReply?.let { r -> Box(Modifier.padding(top = 8.dp)) { PastReply(r, turn.pastFoot) } }
                    (listOfNotNull(turn.device) + turn.moreDevices).forEach { d ->
                        Box(Modifier.padding(top = 8.dp)) {
                            DeviceCard(d, graph.device.canUseCloud,
                                onRun = { p, fb -> runDevice(d, p, fb) }, onAllow = { p, perms -> allowAndRun(d, p, perms) },
                                onUndo = { id -> graph.scope.launch(Dispatchers.Main) { d.undone = graph.agent.undo(id) } },
                                onCloud = { graph.scope.launch(Dispatchers.Main) { d.understanding = null; turn.busy = true; turn.status = "Asking Gemini in the cloud, names hidden"
                                    showDevice(d, graph.device.understandInCloud(d.request)); turn.busy = false } },
                                onSearchNotes = { ask(turn.question, app.kept.agent.Intent.MEMORY) },
                                onOpenClock = { timer -> runCatching { ctx.startActivity(android.content.Intent(
                                    if (timer) android.provider.AlarmClock.ACTION_SHOW_TIMERS else android.provider.AlarmClock.ACTION_SHOW_ALARMS)) } })
                        }
                    }
                    turn.general?.let { g ->
                        Box(Modifier.padding(top = 8.dp)) {
                            val needsPlan = g.reply is app.kept.agent.GeneralAgent.Reply.NeedsWeb || g.webOpen
                            val plan by androidx.compose.runtime.produceState<app.kept.agent.GeneralAgent.WebPlan?>(null, needsPlan, g.include) {
                                value = if (needsPlan) runCatching { graph.general.webPlan(g.message, history(turn), g.include) }.getOrNull() else null
                            }
                            GeneralCard(g, graph.device.canUseCloud, plan,
                                onSearch = { p -> graph.scope.launch(Dispatchers.Main) { g.webBusy = true; g.web = graph.general.search(p); g.webBusy = false } },
                                onSearchNotes = { ask(turn.question, app.kept.agent.Intent.MEMORY) })
                        }
                    }
                    turn.health?.let { h -> Box(Modifier.padding(top = 8.dp)) { HealthCard(h, graph, onOpenHealth, onLedger) } }
                    turn.task?.let { tt -> Box(Modifier.padding(top = 8.dp)) { TaskCard(tt, graph.device.canUseCloud,
                        onCloud = { graph.scope.launch(Dispatchers.Main) { tt.working = true; tt.result = graph.textTask.inCloud(tt.request, tt.source); tt.working = false } },
                        onLedger = onLedger) } }
                    turn.saved?.let { sv -> Box(Modifier.padding(top = 8.dp)) {
                        SavedCard(sv, graph, onOpenNote, onAskInstead = if (turn.question.isNotBlank() && sv.photoPath == null && !sv.reading) ({ ask(turn.question, allowSave = false) }) else null,
                            onAsk = { ask(it) })
                    } }
                    turn.choice?.let { c -> Box(Modifier.padding(top = 8.dp)) { PhotoChoiceCard(c, onMeal = { pickedPhoto(turn, c, true) }, onKeep = { pickedPhoto(turn, c, false) }) } }
                    KeptSide(graph, turn, onCite = { c -> if (turn.restored) onOpenNote(c.result.noteId) else trace = turn to c }, onOpenNote = onOpenNote, onOpenActions = onOpenActions,
                        onAsk = { ask(it) }, notif = { notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        onCalendar = { d -> addToCalendar(d) }, onReflect = onReflect, onOpenEntity = onOpenEntity)
                }
            }
        }

        // Just cleared: the whole conversation can come back for a few seconds.
        cleared?.let { past ->
            UndoBar("Conversation cleared", Modifier) { Conversation.turns.addAll(0, past); cleared = null }
        }

        // What the conversation is pinned to: shown above the composer, cleared with one tap.
        focus?.let { f ->
            Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(t.violet.copy(alpha = 0.14f), t.link.copy(alpha = 0.10f)))).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (f.insight != null) Icons.Outlined.Insights else Icons.AutoMirrored.Outlined.Notes, null, tint = t.violet, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (f.insight != null) "Asking about this insight" else "Asking about this note", style = MaterialTheme.typography.labelSmall, color = t.muted)
                    Text(f.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { focus = null }) { Icon(Icons.Outlined.Close, "Stop asking about this", tint = t.muted, modifier = Modifier.size(18.dp)) }
            }
        }
        // The composer: a white card, your words on top, tools and an ink send button below.
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp).fillMaxWidth().softCard(t).padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 10.dp)) {
            Box(Modifier.fillMaxWidth().heightIn(min = 28.dp)) {
                if (draft.isEmpty()) Text(when { voice.listening -> "Listening…"; focus != null -> "Ask about it…"; else -> "Ask or tell Kept anything…" }, style = MaterialTheme.typography.bodyLarge,
                    color = if (voice.listening) t.link else t.faint)
                BasicTextField(draft, { draft = it }, Modifier.fillMaxWidth().focusRequester(inputFocus), textStyle = MaterialTheme.typography.bodyLarge.copy(color = t.text),
                    cursorBrush = SolidColor(t.link), maxLines = 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { ask(draft) }))
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                AttachButton(photosRef)
                Spacer(Modifier.width(8.dp))
                // The mic talks to Kept (on-device speech recognition); "Speak a note" on Home records a voice note.
                Box(Modifier.size(40.dp).clip(CircleShape).background(if (voice.listening) t.link else t.fill)
                    .clickable(role = Role.Button, onClickLabel = if (voice.listening) "Stop listening" else "Speak to Kept") { listenNow() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Mic, if (voice.listening) "Stop listening" else "Speak to Kept", tint = if (voice.listening) t.inkLabel else t.text, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.weight(1f))
                val can = draft.isNotBlank() && turns.lastOrNull()?.busy != true
                Box(Modifier.size(44.dp).clip(CircleShape).background(if (can) t.ink else t.fill).clickable(role = Role.Button, enabled = can) { ask(draft) },
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.ArrowUpward, "Send", tint = if (can) t.inkLabel else t.faint, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
    }

    trace?.let { (turn, c) ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        ModalBottomSheet(onDismissRequest = { trace = null }, containerColor = t.card) {
            TraceSheet(c, onShowGraph = {
                val o = turn.outcome
                val factIds = (o?.citations ?: listOf(c)).filter { o !is AskOutcome.Answer || it.n in o.cited }.mapNotNull { it.result.fact?.id }
                scope.launch { trace = null; onShowGraph(graph.db.retrieval().entitiesForFacts(factIds).map { it.entityId }.toSet()) }
            }) { trace = null; onOpenNote(c.result.noteId) }
        }
    }
}

@Composable
private fun Welcome(starters: List<String>, onPick: (String) -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Mascot(84.dp, Modifier.align(Alignment.CenterHorizontally))
        Text("Hi there,", style = MaterialTheme.typography.titleMedium, color = t.muted, modifier = Modifier.padding(top = 4.dp))
        Text("What's on your mind?", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 2.dp).semantics { heading() })
        Text("Ask about your notes, keep something, or have the phone do it.", style = MaterialTheme.typography.bodyMedium, color = t.muted,
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        starters.forEachIndexed { i, s ->
            Row(Modifier.padding(start = if (i % 2 == 1) 36.dp else 0.dp, bottom = 8.dp).softCard(t).clickable(role = Role.Button) { onPick(s) }
                .padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val (ic, tn) = when {
                    s.startsWith("Who") -> Icons.Outlined.Person to t.violet
                    "receipt" in s -> Icons.Outlined.Description to t.danger
                    "calories" in s -> Icons.Outlined.Restaurant to t.mint
                    "timer" in s || "time is it" in s -> Icons.Outlined.Schedule to t.link
                    "spend" in s || "money" in s -> Icons.Outlined.Payments to t.mint
                    s.startsWith("Plan") || "week" in s -> Icons.Outlined.CalendarMonth to t.amber
                    else -> Icons.Outlined.TaskAlt to t.link
                }
                IconDisc(ic, tn, 36.dp); Spacer(Modifier.width(10.dp))
                Text(s, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.UK)

@Composable
private fun Marker(text: String) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.Center) {
        Row(Modifier.clip(RoundedCornerShape(50)).background(t.violet.copy(alpha = 0.10f)).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.PushPin, null, tint = t.violet, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, color = t.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * A text task's result: what it is ("Summary", "In Spanish"), the text, where it was written, and Copy. When Gemini
 * Nano can't do it on the phone, the card says why and offers cloud Gemini with names hidden (nothing goes until tapped).
 */
@Composable
private fun TaskCard(tt: TaskTurn, canUseCloud: Boolean, onCloud: () -> Unit, onLedger: () -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false).softCard(t).padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${tt.request.label}, from ${tt.of}", style = MaterialTheme.typography.labelMedium, color = t.muted)
            when (val r = tt.result) {
                is app.kept.agent.TextTaskAgent.Result.Done -> {
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(r.text, style = MaterialTheme.typography.bodyLarge) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (r.cloud) "Written by cloud Gemini. Names were hidden before it went and put back on this phone." else "Written on this phone by Gemini Nano. Nothing was sent.",
                            style = MaterialTheme.typography.bodySmall, color = t.faint, modifier = Modifier.weight(1f).let { if (r.cloud) it.clickable(role = Role.Button, onClick = onLedger) else it })
                        Spacer(Modifier.width(8.dp))
                        Text("Copy", style = MaterialTheme.typography.labelMedium, color = t.text, modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill)
                            .clickable(role = Role.Button) {
                                (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                                    .setPrimaryClip(android.content.ClipData.newPlainText(tt.request.label, r.text))
                            }.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
                is app.kept.agent.TextTaskAgent.Result.NeedsCloud -> {
                    Text(r.why, style = MaterialTheme.typography.bodyLarge)
                    if (canUseCloud) {
                        Text("Cloud Gemini can do it. Names from your notes are hidden before it goes and put back here, and it's listed in What left this phone.",
                            style = MaterialTheme.typography.bodySmall, color = t.muted)
                        if (tt.working) Text("Asking cloud Gemini…", style = MaterialTheme.typography.bodySmall, color = t.link)
                        else InkPill("Use cloud Gemini, names hidden", onClick = onCloud)
                    }
                }
                is app.kept.agent.TextTaskAgent.Result.Failed -> Text("${r.why}.", style = MaterialTheme.typography.bodyLarge, color = t.danger)
                null -> Text("Writing…", style = MaterialTheme.typography.bodyLarge, color = t.muted)
            }
        }
    }
}

/** A saved turn's record of something that can't come back live (a phone command, a health answer, a reminder offered). */
@Composable
private fun PastReply(text: String, foot: String?) {
    val t = LocalTokens.current
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false).softCard(t).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            foot?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = t.faint) }
        }
    }
}

@Composable
private fun Mine(turn: Turn) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.End) {
        turn.photo?.let { p -> Box(Modifier.widthIn(max = 220.dp).clip(RoundedCornerShape(24.dp))) { PhotoView(p, maxHeight = 220.dp, maxSide = 640) } }
        if (turn.question.isNotBlank()) Text(turn.question, style = MaterialTheme.typography.bodyLarge, color = t.inkLabel, modifier = Modifier.widthIn(max = 300.dp)
            .clip(RoundedCornerShape(24.dp)).background(t.mine).padding(horizontal = 18.dp, vertical = 12.dp))
        Text(Instant.ofEpochMilli(turn.at).atZone(ZoneId.systemDefault()).format(TIME).lowercase(), style = MaterialTheme.typography.labelSmall,
            color = t.faint, modifier = Modifier.padding(top = 3.dp, end = 8.dp))
    }
}

/** Kept's side of a turn: what it's doing, the screen it designed, its cited reply, and what it looked at. */
@Composable
private fun KeptSide(graph: AppGraph, turn: Turn, onCite: (Citation) -> Unit, onOpenNote: (Long) -> Unit, onOpenActions: () -> Unit,
                     onAsk: (String) -> Unit, notif: () -> Unit, onCalendar: (app.kept.retrieval.FoundDoc) -> Unit = {},
                     onReflect: ((String) -> Unit)? = null, onOpenEntity: ((Long) -> Unit)? = null) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        turn.agent?.let { a -> Box(Modifier.padding(start = ReplyIndent)) { ActionCard(a, turn.auditId, turn.undone,
            onConfirm = { p -> scope.launch {
                if (p.args.dueAt != null && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) notif()
                turn.auditId = graph.agent.execute(p)
                if (turn.auditId != null) briefConfirmed(graph, ctx, turn)
            } },
            onCancel = { turn.agent = null; turn.done = "Cancelled. Nothing was changed." },
            onUndo = { id -> scope.launch { turn.undone = graph.agent.undo(id) } }, onOpenActions = onOpenActions) } }

        turn.screen?.let { sc ->
            androidx.compose.runtime.key(sc.messages) {
                app.kept.ui.a2ui.KeptSurfaceHost(sc.messages, modifier = Modifier.padding(start = ReplyIndent), onEvent = { e ->
                    val c = e.context
                    when (e.type) {
                        "submit" -> scope.launch {
                            turn.done = runCatching { submitForm(graph, c, ctx, notif).also { briefConfirmed(graph, ctx, turn) } }.getOrElse { android.util.Log.w("Kept", "form submit failed", it); "I couldn't do that just now. Try again in a moment." }
                        }
                        "prepare" -> scope.launch { (c["entityId"] as? Number)?.toLong()?.let { graph.db.memory().entity(it) }?.let { onAsk("Prepare me for ${it.canonicalName}") } }
                        "remind" -> (c["text"] as? String)?.let { onAsk("Remind me to ${it.trimEnd('.')}") }
                        "open_note" -> (c["noteId"] as? Number)?.toLong()?.let(onOpenNote)
                        "lab_test" -> (c["name"] as? String)?.let { onAsk("Show my $it result") }
                        "med_remind" -> (c["name"] as? String)?.let { n -> onAsk("Remind me to order my $n repeat on ${c["on"]}") }
                        "lab_explain" -> (c["name"] as? String)?.let { onAsk("Explain my $it result") }
                        // A person's chevron opens their page (asking "Who is …?" again would only draw the same card).
                        "open_entity" -> (c["entityId"] as? Number)?.toLong()?.let { id ->
                            onOpenEntity?.invoke(id) ?: scope.launch { graph.db.memory().entity(id)?.let { onAsk("Who is ${it.canonicalName}?") } }
                        }
                    }
                })
            }
        }

        turn.outcome?.takeUnless { it is AskOutcome.NotFound && turn.screen != null }?.let { o -> Reply(o, onCite) }
        (turn.outcome as? AskOutcome.Documents)?.docs?.takeIf { it.isNotEmpty() }?.let { docs ->
            Box(Modifier.padding(start = ReplyIndent)) { DocResultsCard(docs, onOpen = { onOpenNote(it.noteId) }, onAddToCalendar = { onCalendar(it) }) }
        }
        if (turn.busy) Dots()
        turn.done?.let { d ->
            Text(d, style = MaterialTheme.typography.bodyLarge, color = t.ok,
                modifier = Modifier.padding(start = ReplyIndent).clip(RoundedCornerShape(22.dp)).background(t.ok.copy(alpha = 0.08f)).padding(horizontal = 16.dp, vertical = 10.dp))
        }

        // What it looked at: the cited notes, as links .
        val o = turn.outcome
        if (o != null && o.citations.isNotEmpty() && o !is AskOutcome.NotFound) {
            val shown = (if (o is AskOutcome.Answer && o.cited.isNotEmpty()) o.citations.filter { it.n in o.cited } else o.citations.take(4)).take(5)
            Row(Modifier.padding(start = ReplyIndent + 4.dp, end = 12.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Outlined.Search, null, tint = t.muted, modifier = Modifier.size(15.dp).padding(top = 1.dp)); Spacer(Modifier.width(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Looked at", style = MaterialTheme.typography.bodySmall, color = t.muted)
                    shown.forEach { c ->
                        Text("[${c.n}] ${c.result.date?.toString()?.let(::dayLabel) ?: "note"}", style = MaterialTheme.typography.bodySmall, color = t.link,
                            modifier = Modifier.clickable(role = Role.Button) { if (o is AskOutcome.Found) onOpenNote(c.result.noteId) else onCite(c) })
                    }
                }
            }
            if (o is AskOutcome.Found) shown.forEach { c -> Box(Modifier.padding(start = ReplyIndent)) { NotePhoto(graph, c.result.noteId) } }
        }
        val meta = buildList {
            turn.screen?.let { add(if (it.source == "cloud") "Laid out by Gemini, which saw no names or values" else "Laid out on this phone") }
            (o as? AskOutcome.Answer)?.let { add(if (it.source == Source.IN_CLOUD) "Answered by cloud Gemini with names hidden" else "Answered on this phone") }
        }
        if (meta.isNotEmpty() && !turn.busy) Text(meta.joinToString(". ") + ".", style = MaterialTheme.typography.bodySmall, color = t.faint,
            modifier = Modifier.padding(start = ReplyIndent + 4.dp, end = 12.dp))
        (o as? AskOutcome.Answer)?.traceId?.takeIf { !turn.busy }?.let { AnswerFeedback(graph, turn, it) }
        // R7.8: the phone's model saw a handful of notes; a question about weeks or months gets Reflect's whole view.
        if (onReflect != null && !turn.busy && (o is AskOutcome.Answer || o is AskOutcome.NotFound) &&
            app.kept.agent.RouterRules.spansWeeks(turn.question)) Box(Modifier.padding(top = 4.dp, start = ReplyIndent)) { ReflectOffer { onReflect(turn.question) } }
    }
}

/**
 * Thumbs up and down under an answer. The verdict goes to memory, which uses it when a similar question comes up; after a
 * thumbs-down the stored facts the answer relied on are listed, so the user can see which one was wrong.
 */
@Composable
private fun AnswerFeedback(graph: AppGraph, turn: Turn, traceId: String) {
    val t = LocalTokens.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun send(verdict: String) {
        val next = if (turn.feedback == verdict) null else verdict   // tapping the same one again clears it
        turn.feedback = next
        if (next != "down") turn.factsUsed = null
        scope.launch {
            val used = runCatching { graph.chatMemory.feedback(traceId, next) }.onFailure { android.util.Log.w("Kept", "feedback failed", it) }.getOrNull()
            if (next == "down" && turn.feedback == "down") turn.factsUsed = used.orEmpty()
        }
    }
    @Composable fun Thumb(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (on) tint.copy(alpha = 0.12f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = if (on) tint else t.muted, modifier = Modifier.size(18.dp))
        }
    }
    Column(Modifier.padding(start = ReplyIndent - 6.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumb(Icons.Outlined.ThumbUp, "Right answer", turn.feedback == "up", t.ok) { send("up") }
            Thumb(Icons.Outlined.ThumbDown, "Wrong answer", turn.feedback == "down", t.danger) { send("down") }
        }
        turn.factsUsed?.let { used ->
            Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (used.isEmpty()) "Thanks. This answer came from your notes, not from a stored fact." else "Thanks. This answer relied on these stored facts:",
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
                used.forEach { (fact, current) ->
                    Text("• " + FactWords.plain(fact) + if (current) "" else " (no longer current)", style = MaterialTheme.typography.bodySmall, color = t.text)
                }
            }
        }
    }
}

/**
 * Turns a stored fact into plain words: "Anna RESIDES_AT Lewes" becomes "Anna resides at Lewes", and memory's name for
 * the writer, "user", becomes "you".
 */
internal object FactWords {
    private val TYPE = Regex("\\b[A-Z]+(?:_[A-Z]+)+\\b|\\b[A-Z]{4,}\\b")
    private val WRITER = Regex("\\buser\\b")
    fun plain(fact: String): String = WRITER.replace(TYPE.replace(fact) { it.value.lowercase().replace('_', ' ') }, "you")
        .replaceFirstChar { it.uppercase() }
}

/** Kept's reply bubble; [n] citations are tappable. */
@Composable
private fun Reply(o: AskOutcome, onCite: (Citation) -> Unit) {
    val t = LocalTokens.current
    val (text, bad) = when (o) {
        is AskOutcome.Answer -> o.text to false
        is AskOutcome.NotFound -> "I couldn't find that in your notes. I only answer from what you've written or said." to false
        is AskOutcome.Blocked -> "I stopped this to protect your privacy: ${o.reasons.joinToString("; ")}." to true
        is AskOutcome.Failed -> ("I couldn't answer just now" + (if (o.message.isBlank()) "" else " (${o.message})") + "." +
            (if (o.citations.isEmpty()) " Try again in a moment." else " The notes I found are below.")) to true
        is AskOutcome.Found -> "Here's what I found on this phone, best match first." to false
        is AskOutcome.Documents -> {
            val about = o.query.about.takeIf { it.isNotEmpty() }?.joinToString(" ") { "“$it”" }?.let { " that mentions $it" } ?: ""
            if (o.docs.isEmpty()) "I couldn't find a ${o.query.label}$about on this phone." to false
            else (if (o.docs.size == 1) "Here's the ${o.query.label}$about." else if (o.query.newest) "Here's your latest ${o.query.label}, then the ones before." else "Here's what I found, best match first.") to false
        }
    }
    val link = TextLinkStyles(SpanStyle(color = t.link, fontWeight = FontWeight.SemiBold))
    val annotated = buildAnnotatedString {
        var last = 0
        val text = app.kept.extract.FactText.answer(text.replace(Regex("(\\[\\d{1,2}])(?:\\s*\\1)+"), "$1"))
        Regex("\\[(\\d{1,2})]").findAll(text).forEach { m ->
            append(text.substring(last, m.range.first))
            val n = m.groupValues[1].toInt()
            val c = o.citations.firstOrNull { it.n == n }
            if (c != null) withLink(LinkAnnotation.Clickable("cite-$n", link) { onCite(c) }) { append(m.value) } else append(m.value)
            last = m.range.last + 1
        }
        append(text.substring(last))
    }
    Row(verticalAlignment = Alignment.Top) {
    Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
    Spacer(Modifier.width(8.dp))
    Column(Modifier.weight(1f, fill = false).softCard(t).let { if (bad) it.background(t.dangerBg) else it }
        .padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(annotated, style = MaterialTheme.typography.bodyLarge, color = if (bad) t.danger else t.text)
        if (o is AskOutcome.Answer && o.unverified.isNotEmpty())
            Text("I couldn't check ${o.unverified.joinToString()} against the notes I cited. Look at the sources.", style = MaterialTheme.typography.bodySmall, color = t.danger)
    }
    }
}

/** Typing dots; still when the system asks for reduced motion. */
@Composable
private fun Dots() {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    // Respect "Remove animations": the dots stay still when the system animation scale is off.
    val reduce = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val tr = rememberInfiniteTransition(label = "dots")
    Row(Modifier.padding(start = ReplyIndent).softCard(t).padding(horizontal = 18.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(3) { i ->
            val y by tr.animateFloat(0f, -5f, infiniteRepeatable(tween(650, delayMillis = i * 160), RepeatMode.Reverse), label = "d$i")
            Box(Modifier.offset(y = if (reduce) 0.dp else y.dp).size(7.dp).clip(CircleShape).background(t.faint))
        }
    }
}

@Composable
private fun TraceSheet(c: Citation, onShowGraph: () -> Unit, onOpenNote: () -> Unit) {
    val t = LocalTokens.current
    val r = c.result
    val f = r.fact
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Source [${c.n}]", style = MaterialTheme.typography.headlineSmall)
        Text(listOfNotNull(r.date?.toString()?.let(::dayLabel), f?.type?.lowercase()).joinToString(", ").replaceFirstChar { it.uppercase() },
            style = MaterialTheme.typography.bodySmall, color = t.muted)
        HighlightedWords(f?.quote ?: r.chunk?.text?.take(400).orEmpty(), listOf(0..(f?.quote ?: r.chunk?.text?.take(400).orEmpty()).length),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(t.fill).padding(16.dp))
        if (r.trace.entityPath.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Hub, null, Modifier.size(16.dp), tint = t.muted); Spacer(Modifier.width(8.dp))
            Text(r.trace.entityPath.joinToString(" → "), style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Text("Why it was found", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            r.trace.ranks.forEach { (sig, rank) ->
                val label = when (sig) {
                    Fusion.VECTOR -> "Similar meaning (#$rank)"
                    Fusion.LEXICAL -> "Same words (#$rank)"
                    Fusion.GRAPH -> if ((r.trace.graphDepth ?: 0) == 0) "Linked in your memory" else "Linked through ${r.trace.graphDepth} steps"
                    else -> "$sig (#$rank)"
                }
                Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill)
                    .padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Open the note", solid = true, modifier = Modifier.weight(1f), onClick = onOpenNote)
            Pill("Show on the graph", solid = false, modifier = Modifier.weight(1f), onClick = onShowGraph)
        }
    }
}

@Composable
private fun ToolDisc(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(Modifier.size(40.dp).clip(CircleShape).background(t.fill).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = t.text, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Pill(label: String, solid: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(50)).background(if (solid) t.ink else t.fill).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (solid) t.inkLabel else t.text)
    }
}

/** An action Kept will take: exactly what changes, then Confirm / Cancel; after it runs, Undo. */
@Composable
private fun ActionCard(a: AgentOutcome, doneAuditId: Long?, undone: Boolean, onConfirm: (AgentOutcome.Preview) -> Unit,
                       onCancel: () -> Unit, onUndo: (Long) -> Unit, onOpenActions: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(t.theirs).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (a) {
            is AgentOutcome.Preview -> {
                Text(if (doneAuditId == null) "Check this before I do it" else if (undone) "Undone" else "Done", style = MaterialTheme.typography.bodySmall, color = t.muted)
                Text(a.summary, style = MaterialTheme.typography.titleMedium)
                a.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = t.muted) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        doneAuditId == null -> { Pill("Confirm", true, Modifier.weight(1f)) { onConfirm(a) }; Pill("Cancel", false, Modifier.weight(1f), onCancel) }
                        !undone -> { Pill("Undo", false, Modifier.weight(1f)) { onUndo(doneAuditId) }; Pill("See to-dos", false, Modifier.weight(1f), onOpenActions) }
                    }
                }
            }
            is AgentOutcome.Clarify -> Text(a.question, style = MaterialTheme.typography.bodyLarge)
            is AgentOutcome.Failed -> Text("I couldn't do that: ${a.reason}", style = MaterialTheme.typography.bodyLarge)
            is AgentOutcome.Navigate -> {}
        }
    }
}

/** Thumbnail for photo notes in search results (R13.5: "find the desk-lamp receipt" returns the photo). */
@Composable
private fun NotePhoto(graph: AppGraph, noteId: Long) {
    val note by androidx.compose.runtime.produceState<app.kept.data.Note?>(null, noteId) { value = graph.db.notes().get(noteId) }
    val n = note ?: return
    if (n.kind == app.kept.data.Note.Kind.PHOTO && n.mediaPath != null) PhotoView(n.mediaPath, maxHeight = 180.dp, maxSide = 640)
}

/** A GenUI form was submitted: validate on-device and act (the user already reviewed and confirmed the fields). */
/** A Home suggestion acted on here is done once the user confirms it (not when they tapped it on Home). */
private fun briefConfirmed(graph: AppGraph, ctx: android.content.Context, turn: Turn) {
    turn.briefKey?.let { app.kept.genui.Brief(graph, ctx).mark(it, "done"); turn.briefKey = null }
}

private suspend fun submitForm(graph: AppGraph, f: Map<String, Any?>, ctx: android.content.Context, askNotif: () -> Unit): String {
    fun v(k: String) = f[k]?.toString()?.trim().orEmpty()
    val fmt = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.UK)
    return when (v("form")) {
        "reminder" -> {
            val at = java.time.LocalDateTime.parse(v("when"))
            require(v("text").isNotBlank()) { "empty reminder" }
            if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askNotif()
            graph.agent.execute(AgentOutcome.Preview(java.util.UUID.randomUUID().toString(), Tool.ADD_ACTION,
                app.kept.agent.PlanArgs(text = v("text"), dueAt = at.toString()), "Remind me to ${v("text")}", null, "genui"))
            "Reminder set: ${v("text")}, ${at.format(fmt)}."
        }
        "event" -> {
            val at = java.time.LocalDateTime.parse(v("when")).atZone(ZoneId.systemDefault())
            val i = android.content.Intent(android.content.Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
                .putExtra(android.provider.CalendarContract.Events.TITLE, v("title"))
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, at.toInstant().toEpochMilli())
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, at.plusHours(1).toInstant().toEpochMilli())
                .putExtra(android.provider.CalendarContract.Events.EVENT_LOCATION, v("place"))
                .putExtra(android.provider.CalendarContract.Events.DESCRIPTION, if (v("with").isNotBlank()) "With ${v("with")}" else "")
            ctx.startActivity(i)
            "Opened in your calendar: ${v("title")}, ${at.toLocalDateTime().format(fmt)}."
        }
        "note" -> { graph.notes.addText(v("text"), java.time.LocalDate.now()); "Saved to your notes." }
        "expense" -> {
            val amt = v("amount").toDouble()
            graph.notes.addText("Spent £%.2f on %s.".format(amt, v("what")), java.time.LocalDate.parse(v("date")))
            "Logged £%.2f for %s.".format(amt, v("what"))
        }
        else -> error("unknown form")
    }
}

/** Under an answer about weeks or months: Reflect looks across all of them (in the cloud, redacted, after a preview). */
@Composable
private fun ReflectOffer(onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().softCard(t).clickable(role = Role.Button, onClickLabel = "Reflect on this", onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDisc(Icons.Outlined.Insights, t.violet, 36.dp); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Reflect on this", style = MaterialTheme.typography.titleSmall)
            Text("That answer used a few notes. Reflect looks across all your weeks, without your names or words.", style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
    }
}
