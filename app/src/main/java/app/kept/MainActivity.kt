package app.kept

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.kept.demo.DemoMemoryLoader
import app.kept.spike.Day1Spikes
import app.kept.spike.SpikeRunner
import app.kept.ui.ActionsScreen
import app.kept.ui.AskScreen
import app.kept.ui.LedgerScreen
import app.kept.ui.ReflectScreen
import app.kept.ui.KeptTheme
import app.kept.ui.NoteDetailScreen
import app.kept.ui.SpikeLab
import app.kept.ui.VoiceScreen
import app.kept.ui.WriteScreen
import com.google.firebase.ai.OnDeviceModelOption
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Single-activity app. Debug/automation hooks via adb:
 *   --es spike <name> [--es option STABLE]   open the model lab and run a spike
 *   --es note "<text>" [--es date 2026-10-12] add a typed note
 *   --ez seed true                            load Maya's demo memory
 *   --es ask "<question>"                     open Ask and run the question
 *   --es photo <path in app external files>   import an image as a photo note (testing)
 *   --es attach <path>                        hand a photo to Ask as if just taken (on-phone sorting)
 *   --es kept_action ask|listen|camera        what the shortcuts, widget and Quick Settings tile send
 */
class MainActivity : ComponentActivity() {

    private val labLines = mutableStateListOf<String>()
    private val askRequest = mutableStateOf<String?>(null)
    /** A photo or file added from Home (or the voice button there): handled in the Ask conversation. */
    private val attachRequest = mutableStateOf<app.kept.ui.Attach?>(null)
    private val listenRequest = mutableStateOf(false)
    /** From a shortcut, the widget or the tile: open Ask ready to type, or the camera (sorted on the phone). */
    private val typeRequest = mutableStateOf(false)
    private val cameraRequest = mutableStateOf(0)
    /** From Kept Home (the launcher): a page or a note to open ("health", "note:12", "entity:4"). */
    private val openRequest = mutableStateOf<String?>(null)
    private val graphHighlight = mutableStateOf<Set<Long>>(emptySet())
    private val log: (String) -> Unit = { msg -> Log.i(KeptApplication.TAG, msg); runOnUiThread { labLines += msg } }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Light only: dark status and navigation icons on the light canvas.
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val graph = AppGraph.get(this)
        val cloud = (application as KeptApplication).cloudConfigured
        val first = savedInstanceState == null
        // Benchmarks and model checks run from adb only in debug builds.
        val autoSpike = if (first && BuildConfig.DEBUG) intent.getStringExtra("spike") else null
        val autoOption = intent.getStringExtra("option")?.let(::optionOf) ?: OnDeviceModelOption.STABLE
        if (first) handleAutomation(graph)

        setContent {
            KeptTheme {
                Surface {
                    var screen by rememberSaveable {
                        mutableStateOf(when {
                            autoSpike != null -> "lab"
                            intent.getStringExtra("screen") != null -> intent.getStringExtra("screen")!!
                            !app.kept.ui.Onboarding.done(this@MainActivity) -> "onboarding"
                            else -> "timeline"
                        })
                    }
                    val pendingAsk by askRequest
                    androidx.compose.runtime.LaunchedEffect(pendingAsk) { if (pendingAsk != null) screen = "ask" }
                    val pendingAttach by attachRequest
                    val pendingListen by listenRequest
                    val pendingType by typeRequest
                    androidx.compose.runtime.LaunchedEffect(pendingAttach, pendingListen, pendingType) {
                        if ((pendingAttach != null || pendingListen || pendingType) && screen != "onboarding") screen = "ask"
                    }
                    val homePhotos = app.kept.ui.rememberPhotoTaker(onPhoto = { attachRequest.value = app.kept.ui.Attach.Photo(it.absolutePath) },
                        onFile = { u, m -> attachRequest.value = app.kept.ui.Attach.Doc(u, m) })
                    val cameraAsk by cameraRequest
                    androidx.compose.runtime.LaunchedEffect(cameraAsk) { if (cameraAsk > 0 && screen != "onboarding") homePhotos.camera() }
                    var noteId by rememberSaveable { mutableLongStateOf(0L) }
                    var entityId by rememberSaveable { mutableLongStateOf(0L) }
                    val scope = rememberCoroutineScope()
                    // A small back stack: back returns to the page you came from (Documents → a document → back to Documents).
                    val stack = remember { mutableStateListOf<String>() }
                    var lastSeen by remember { mutableStateOf(screen) }
                    var popping by remember { mutableStateOf(false) }
                    androidx.compose.runtime.LaunchedEffect(screen) {
                        if (screen != lastSeen) {
                            if (screen == "timeline") stack.clear()
                            else if (!popping && lastSeen != "onboarding") { stack.add(lastSeen); if (stack.size > 20) stack.removeAt(0) }
                            popping = false; lastSeen = screen
                        }
                    }
                    val back: () -> Unit = { popping = true; screen = stack.removeLastOrNull() ?: "timeline" }
                    BackHandler(enabled = screen != "timeline") { back() }
                    var capture by remember { mutableStateOf(false) }
                    var healthStart by remember { mutableStateOf<String?>(null) }
                    var reflectQuestion by remember { mutableStateOf<String?>(null) }
                    val reflectReady = graph.policy.policy.collectAsState().value.reflectEnabled && graph.cloudConfigured
                    val pendingOpen by openRequest
                    androidx.compose.runtime.LaunchedEffect(pendingOpen) {
                        val o = pendingOpen ?: return@LaunchedEffect
                        openRequest.value = null
                        if (screen == "onboarding") return@LaunchedEffect
                        when {
                            o.startsWith("note:") -> o.removePrefix("note:").toLongOrNull()?.let { noteId = it; screen = "detail" }
                            o.startsWith("entity:") -> o.removePrefix("entity:").toLongOrNull()?.let { entityId = it; screen = "entity" }
                            o == "health" -> { healthStart = null; screen = "health" }
                            else -> screen = o
                        }
                    }
                    val tabbed = screen in app.kept.ui.TABS_MAIN || screen == "detail"
                    // A note keeps the tab you opened it from lit (Home, or Notes), not always Notes.
                    var lastTab by rememberSaveable { mutableStateOf("timeline") }
                    if (screen in app.kept.ui.TABS_MAIN) lastTab = screen
                    // A note just moved to the trash: offered back for a few seconds.
                    var trashed by remember { mutableStateOf<Long?>(null) }
                    androidx.compose.runtime.LaunchedEffect(trashed) { if (trashed != null) { kotlinx.coroutines.delay(7000); trashed = null } }
                    if (capture) app.kept.ui.CaptureSheet(graph, onDismiss = { capture = false }, onSpeak = { screen = "voice" }, onWrite = { screen = "write" },
                        onPhoto = { id -> capture = false; noteId = id; screen = "detail" },
                        onMeal = { capture = false; healthStart = "camera"; screen = "health" })
                    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f).let {
                        if (tabbed) it.consumeWindowInsets(androidx.compose.foundation.layout.WindowInsets.Companion.navigationBars) else it
                    }) {
                    when (screen) {
                        "write" -> WriteScreen(graph) { id -> if (id != null) { noteId = id; screen = "detail" } else screen = "timeline" }
                        "voice" -> VoiceScreen(graph) { id -> if (id != null) { noteId = id; screen = "detail" } else screen = "timeline" }
                        "detail" -> NoteDetailScreen(graph, noteId, onAskAbout = { f -> attachRequest.value = app.kept.ui.Attach.About(f) }, onTrashed = { trashed = it }) { back() }
                        "ledger" -> LedgerScreen(graph) { back() }
                        "health" -> androidx.compose.runtime.key(healthStart) {
                            app.kept.ui.HealthScreen(graph, onBack = null, onLedger = { screen = "ledger" }, startWith = healthStart,
                                onAsk = { q -> askRequest.value = q; screen = "ask" })
                        }
                        "actions" -> ActionsScreen(graph, onOpenNote = { noteId = it; screen = "detail" }) { back() }
                        "documents" -> app.kept.ui.DocumentsScreen(graph, onBack = { back() }, onOpen = { noteId = it; screen = "detail" })
                        "onboarding" -> app.kept.ui.OnboardingScreen(graph) { screen = "timeline" }
                        "settings" -> app.kept.ui.SettingsScreen(graph, onBack = { screen = "timeline" }, onReview = { screen = "review" }, onLedger = { screen = "ledger" }, onActions = { screen = "actions" },
                            onDeleted = { screen = "timeline" }, onHealth = { healthStart = null; screen = "health" },
                            onReflect = if (graph.policy.policy.collectAsState().value.reflectEnabled) ({ screen = "reflect" }) else null,
                            onDemo = { scope.launch { DemoMemoryLoader.load(applicationContext, graph) } }, onLab = { screen = "lab" },
                            onGraph = { graphHighlight.value = emptySet(); screen = "memory" },
                            toCheck = graph.db.graph().observeReview().collectAsState(initial = emptyList()).value.size)
                        "review" -> app.kept.ui.ReviewScreen(graph, onBack = { back() }, onOpenNote = { noteId = it; screen = "detail" })
                        "memory" -> app.kept.ui.MemoryScreen(graph, onBack = { graphHighlight.value = emptySet(); back() },
                            onOpenEntity = { entityId = it; screen = "entity" }, highlight = graphHighlight.value,
                            onOpenNote = { noteId = it; screen = "detail" })
                        "entity" -> app.kept.ui.EntityScreen(graph, entityId, onBack = { back() },
                            onOpenNote = { noteId = it; screen = "detail" }, onOpenEntity = { entityId = it })
                        "reflect" -> app.kept.ui.ReflectScreen(graph, reflectQuestion, onBack = { reflectQuestion = null; back() }, onOpenNote = { noteId = it; screen = "detail" },
                            onQuestionUsed = { reflectQuestion = null }, onAskAbout = { f -> attachRequest.value = app.kept.ui.Attach.About(f) })
                        "ask" -> androidx.compose.runtime.key(pendingAsk) {
                            AskScreen(graph, pendingAsk, onBack = { askRequest.value = null; back() },
                                onOpenNote = { noteId = it; screen = "detail" }, onOpenActions = { screen = "actions" },
                                onOpenEntity = { entityId = it; screen = "entity" },
                                onShowGraph = { graphHighlight.value = it; screen = "memory" },
                                onSpeak = { screen = "voice" },
                                onOpenHealth = { healthStart = null; screen = "health" }, onLedger = { screen = "ledger" },
                                attach = pendingAttach, listen = pendingListen, type = pendingType,
                                onConsumed = { attachRequest.value = null; listenRequest.value = false; typeRequest.value = false },
                                onReflect = if (reflectReady) ({ q -> reflectQuestion = q; screen = "reflect" }) else null)
                        }
                        "lab" -> SpikeLab(remember { SpikeRunner(applicationContext, log) }, remember { Day1Spikes(applicationContext, log) }, cloud, labLines, autoSpike, autoOption)
                        else -> {
                            val notes by graph.db.notes().timeline().collectAsState(initial = emptyList())
                            val outstanding by graph.db.jobs().observeOutstanding().collectAsState(initial = 0)
                            val drainer by graph.drainer.status.collectAsState()
                            val facts by graph.db.graph().observeAcceptedFactCount().collectAsState(initial = 0)
                            val spans by graph.db.graph().observeEvidenceSpans().collectAsState(initial = emptyList())
                            val spanMap = remember(spans) { spans.groupBy({ it.noteId }, { it.start..it.end }) }
                            val reflectOn = graph.policy.policy.collectAsState().value.reflectEnabled
                            val docTitles by graph.db.docs().observeTitles().collectAsState(initial = emptyList())
                            val docMap = remember(docTitles) { docTitles.associateBy { it.noteId } }
                            if (screen == "notes") app.kept.ui.NotesScreen(notes, docMap, onOpen = { noteId = it; screen = "detail" }, onWrite = { capture = true })
                            else app.kept.ui.HomeScreen(
                                summary = run {
                                    val today = remember { LocalDate.now() }
                                    val prof by graph.db.health().observeProfile().collectAsState(initial = null)
                                    val meals by graph.db.health().observeFoodOn(today.toString()).collectAsState(initial = emptyList())
                                    val act by graph.db.health().observeActivity(today.toString()).collectAsState(initial = null)
                                    val actions by graph.db.actions().observeAll().collectAsState(initial = emptyList())
                                    val review by graph.db.graph().observeReview().collectAsState(initial = emptyList())
                                    val docs by graph.db.docs().observeDocuments().collectAsState(initial = emptyList())
                                    val stats by graph.db.memory().observeEntityStats().collectAsState(initial = emptyList())
                                    androidx.compose.runtime.LaunchedEffect(Unit) {
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { graph.health.activity.refresh() } }
                                    }
                                    val clock = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.UK)
                                    val dayFmt = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.UK)
                                    val nowT = java.time.LocalDateTime.now()
                                    val dueAt = { a: app.kept.data.ActionItem -> a.dueAt?.let { runCatching { java.time.LocalDateTime.parse(it) }.getOrNull() } }
                                    val open = actions.filter { it.status != "done" }.sortedWith(compareBy({ dueAt(it) == null }, { dueAt(it) }))
                                    val label = { d: java.time.LocalDateTime -> (when (d.toLocalDate()) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> d.format(dayFmt) }) +
                                        ", " + d.format(clock).lowercase() }
                                    val appt = docs.mapNotNull { d -> d.appointmentAt?.let { runCatching { java.time.LocalDateTime.parse(it) }.getOrNull() }?.takeIf { it.isAfter(nowT) }?.let { it to d } }
                                        .minByOrNull { it.first }
                                    // Today's agenda: to-dos due today or overdue, then appointments from documents in the next 3 days.
                                    // Compact, so it stays on one line beside the item: "6pm", "Tomorrow 9am", "Fri 27 Nov".
                                    val hm = { d: java.time.LocalDateTime -> d.format(java.time.format.DateTimeFormatter.ofPattern(if (d.minute == 0) "ha" else "h:mma", java.util.Locale.UK)).lowercase() }
                                    val shortTime = { d: java.time.LocalDateTime -> when (d.toLocalDate()) {
                                        today -> hm(d); today.plusDays(1) -> "Tomorrow " + hm(d)
                                        else -> d.format(dayFmt) } }
                                    val todoItems = open.mapNotNull { a -> dueAt(a)?.let { d -> d to app.kept.ui.AgendaItem(if (d.toLocalDate().isBefore(today)) "Overdue" else shortTime(d), a.text, todoId = a.id, late = d.isBefore(nowT)) } }
                                    val apptItems = docs.mapNotNull { d -> d.appointmentAt?.let { runCatching { java.time.LocalDateTime.parse(it) }.getOrNull() }?.takeIf { it.isAfter(nowT) }
                                        ?.let { at -> at to app.kept.ui.AgendaItem(shortTime(at), d.appointmentWhat ?: d.title ?: "Appointment", noteId = d.noteId) } }
                                    val agendaToday = (todoItems.filter { !it.first.toLocalDate().isAfter(today) } + apptItems.filter { !it.first.toLocalDate().isAfter(today.plusDays(2)) })
                                        .sortedBy { it.first }.map { it.second }
                                    val agendaNext = (todoItems + apptItems).filter { it.first.toLocalDate().isAfter(today) }.minByOrNull { it.first }?.let { (at, item) ->
                                        item.copy(time = label(at)) }
                                    // Coming up: overdue and dated to-dos, appointments in documents this week, then undated to-dos.
                                    val undated = open.filter { dueAt(it) == null }.map { a -> app.kept.ui.AgendaItem("", a.text, todoId = a.id) }
                                    val upcoming = (todoItems + apptItems.filter { !it.first.toLocalDate().isAfter(today.plusDays(7)) })
                                        .sortedBy { it.first }.map { it.second } + undated
                                    val people = stats.filter { it.type == "person" && !it.attributesJson.contains("\"self\":true") }
                                    app.kept.ui.HomeSummary(
                                        todos = open.take(3).map { a -> app.kept.ui.TodoLine(a.id, a.text, dueAt(a)?.let(label), dueAt(a)?.isBefore(nowT) == true) },
                                        openTodos = open.size, dueToday = open.count { dueAt(it)?.toLocalDate()?.let { d -> !d.isAfter(today) } == true },
                                        toCheck = review.size, notes = notes.size,
                                        recent = notes.take(3).map { it to docMap[it.id] },
                                        documents = docs.size,
                                        nextAppointment = appt?.let { (at, d) -> "${d.appointmentWhat ?: "Appointment"} · ${label(at)}" },
                                        people = people.take(4).map { it.name }, peopleCount = people.size,
                                        health = app.kept.health.HealthMath.day(today, prof, meals, act),
                                        agenda = agendaToday, nextUp = agendaNext, healthHint = app.kept.health.HealthMath.missingHint(prof),
                                        upcoming = upcoming,
                                    )
                                },
                                factCount = facts, outstanding = outstanding,
                                onTell = { text -> attachRequest.value = app.kept.ui.Attach.Say(text) },
                                onListen = { listenRequest.value = true }, photos = homePhotos,
                                onOpenNote = { noteId = it; screen = "detail" },
                                showReflect = reflectOn,
                                onToggleTodo = { id -> scope.launch {
                                    graph.db.actions().get(id)?.let { a -> graph.db.actions().update(a.copy(status = "done")); graph.reminders.cancel(a.id) }
                                } },
                                // Home's card opens Ask exactly as the Ask button does.
                                onPage = { p -> if (p == "health") healthStart = null; if (p == "ask") askRequest.value = null; screen = p },
                                brief = {
                                    // Daily brief (R27): deterministic, from the context graph; refreshed when notes or facts change.
                                    val briefer = remember { app.kept.genui.Brief(graph, applicationContext) }
                                    var msgs by remember { mutableStateOf<List<String>?>(null) }
                                    var version by remember { mutableStateOf(0) }
                                    androidx.compose.runtime.LaunchedEffect(notes.size, facts, version) { msgs = runCatching { briefer.messages() }.getOrDefault(emptyList()) }
                                    val shown = msgs
                                    if (shown != null && shown.isEmpty()) app.kept.ui.CaughtUp()
                                    if (!shown.isNullOrEmpty()) androidx.compose.runtime.key(shown) {
                                        app.kept.ui.a2ui.KeptSurfaceHost(shown, onEvent = { e ->
                                            val c = e.context
                                            when (e.type) {
                                                "brief" -> { briefer.mark("${c["key"]}", "${c["action"]}"); version++ }
                                                // One tap on a suggestion: the conversation shows exactly what will happen, for Confirm.
                                                "brief_act" -> {
                                                    val act = "${c["act"]}"; val key = "${c["key"]}"
                                                    if (!app.kept.ui.Attach.waitsForConfirm(act)) { briefer.mark(key, "later"); version++ }
                                                    if (act == "camera") homePhotos.camera()
                                                    else app.kept.ui.Attach.ofAct(act, "${c["title"]}", key)?.let { attachRequest.value = it }
                                                }
                                                "open_note" -> (c["noteId"] as? Number)?.toLong()?.let { noteId = it; screen = "detail" }
                                                "open_entity" -> scope.launch {
                                                    (c["entityId"] as? Number)?.toLong()?.let { graph.db.memory().entity(it) }?.let { en ->
                                                        askRequest.value = "Who is ${en.canonicalName}?"; screen = "ask"
                                                    }
                                                }
                                            }
                                        })
                                    }
                                },
                            )
                        }
                    }
                    trashed?.let { id ->
                        app.kept.ui.UndoBar("Moved to trash", androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter)
                            .let { if (tabbed) it else it.navigationBarsPadding() }) {
                            trashed = null; scope.launch { graph.notes.restore(id) }
                        }
                    }
                    }
                    if (tabbed) app.kept.ui.KeptNavBar(if (screen == "detail") lastTab else screen, onTab = { t -> screen = t }, onAssistant = { askRequest.value = null; screen = "ask" })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAutomation(AppGraph.get(this))
    }

    private fun handleAutomation(graph: AppGraph) {
        // MainActivity is exported (it's the launcher entry). Extras that add notes, read files or send words to the
        // assistant are accepted only from Kept's own screens (they carry this process's token) or in debug builds (adb).
        // Shortcuts, the widget, the tile and the assist gesture only open the box, the mic or the camera.
        val trusted = BuildConfig.DEBUG || intent.getStringExtra(InternalIntent.EXTRA) == InternalIntent.token
        intent.removeExtra(InternalIntent.EXTRA)
        if (!trusted) listOf("note", "seed", "ask", "photo", "attach", "say", "attach_uri", "attach_mime", "kept_act", "kept_title", "kept_key", "document")
            .forEach { intent.removeExtra(it) }
        val note = intent.getStringExtra("note")
        val date = intent.getStringExtra("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        val seed = intent.getBooleanExtra("seed", false)
        intent.getStringExtra("ask")?.let { askRequest.value = it }
        // Shortcuts, the widget, the Quick Settings tile and the assist gesture (Kept as the digital assistant app).
        when {
            intent.action == android.content.Intent.ACTION_ASSIST -> listenRequest.value = true
            else -> when (intent.getStringExtra(app.kept.capture.Everywhere.EXTRA)) {
                app.kept.capture.Everywhere.ASK -> typeRequest.value = true
                app.kept.capture.Everywhere.LISTEN -> listenRequest.value = true
                app.kept.capture.Everywhere.CAMERA -> cameraRequest.value++
            }
        }
        intent.removeExtra(app.kept.capture.Everywhere.EXTRA)
        intent.getStringExtra("photo")?.let { path ->
            val src = java.io.File(getExternalFilesDir(null), path)
            if (src.exists()) graph.scope.launch {
                val dst = java.io.File(java.io.File(filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.png")
                src.copyTo(dst); graph.notes.addPhotoFile(dst, LocalDate.of(2026, 10, 30))
            }
        }
        // Debug/testing: --es attach <path> (absolute, or under the app's external files dir): a photo handed to the
        // conversation as if just taken, so it goes through the on-phone sorting (meal / document / other).
        intent.getStringExtra("attach")?.let { path ->
            val photos = java.io.File(filesDir, "photos").apply { mkdirs() }
            val src = if (path.startsWith("/")) java.io.File(path) else java.io.File(getExternalFilesDir(null), path)
            if (src.exists()) {
                // A photo Kept Home just took is already in private storage; anything else is copied in first.
                val dst = if (src.parentFile?.canonicalPath == photos.canonicalPath) src
                    else java.io.File(photos, "photo-${System.currentTimeMillis()}.${src.extension.ifBlank { "jpg" }}").also { src.copyTo(it) }
                attachRequest.value = app.kept.ui.Attach.Photo(dst.absolutePath)
            }
        }
        // From Kept Home: words for the conversation, a document, a suggestion's one tap, a page to open.
        intent.getStringExtra("say")?.takeIf { it.isNotBlank() }?.let { attachRequest.value = app.kept.ui.Attach.Say(it) }
        intent.getStringExtra("attach_uri")?.let { attachRequest.value = app.kept.ui.Attach.Doc(android.net.Uri.parse(it), intent.getStringExtra("attach_mime")) }
        intent.getStringExtra("kept_act")?.let { act ->
            app.kept.ui.Attach.ofAct(act, intent.getStringExtra("kept_title").orEmpty(), intent.getStringExtra("kept_key"))?.let { attachRequest.value = it }
        }
        intent.getStringExtra("open")?.let { openRequest.value = it }
        listOf("attach", "say", "attach_uri", "attach_mime", "kept_act", "kept_title", "kept_key", "open").forEach { intent.removeExtra(it) }
        // Debug/demo: --es document <path under the app's external files dir> (a PDF or an image), kept today.
        intent.getStringExtra("document")?.let { path ->
            val src = java.io.File(getExternalFilesDir(null), path)
            if (src.exists()) graph.scope.launch {
                if (src.name.endsWith(".pdf", true)) {
                    val dst = java.io.File(java.io.File(filesDir, "docs").apply { mkdirs() }, "doc-${System.currentTimeMillis()}.pdf")
                    src.copyTo(dst); graph.notes.addDocumentFile(dst, LocalDate.now())
                } else {
                    val dst = java.io.File(java.io.File(filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.${src.extension}")
                    src.copyTo(dst); graph.notes.addPhotoFile(dst, LocalDate.now())
                }
            }
        }
        // Debug builds only: --ez catalog_tour true shows every A2UI catalogue component in Ask, for review (never saved).
        if (BuildConfig.DEBUG && intent.getBooleanExtra("catalog_tour", false)) {
            intent.removeExtra("catalog_tour")
            graph.scope.launch { app.kept.ui.CatalogTour.run(graph, applicationContext) }
        }
        // Debug builds only, for cleaning up after on-phone tests: --el purge_trashed <note id> deletes that note for good
        // with what was learned only from it. Refuses any note that isn't already in the trash.
        if (BuildConfig.DEBUG) intent.getLongExtra("purge_trashed", -1L).takeIf { it > 0 }?.let { id ->
            intent.removeExtra("purge_trashed")
            graph.scope.launch {
                val n = graph.db.notes().get(id)
                if (n?.trashedAt != null) { graph.notes.discard(id); android.util.Log.i("KeptDebug", "purged trashed note $id") }
                else android.util.Log.w("KeptDebug", "not purged: note $id is not in the trash")
            }
        }
        // Debug builds only, for on-phone tests: --el trash_note <note id> moves that note to the trash, as the app's button does.
        if (BuildConfig.DEBUG) intent.getLongExtra("trash_note", -1L).takeIf { it > 0 }?.let { id ->
            intent.removeExtra("trash_note")
            graph.scope.launch { graph.notes.trash(id); android.util.Log.i("KeptDebug", "trashed note $id") }
        }
        // Debug builds only, on-phone checks of the memory file (results in logcat, tag KeptMemory):
        // --es memory_add "<text>" saves and extracts one message; --ez memory_dump true [--es memory_ask "<question>"]
        // logs what memory holds; --ez memory_forget true empties it.
        if (BuildConfig.DEBUG) {
            val add = intent.getStringExtra("memory_add"); val dump = intent.getBooleanExtra("memory_dump", false)
            val question = intent.getStringExtra("memory_ask"); val forget = intent.getBooleanExtra("memory_forget", false)
            listOf("memory_add", "memory_dump", "memory_ask", "memory_forget").forEach(intent::removeExtra)
            // --es memory_gold nano|cloud: the extraction gold set (gold.json in the app's external files folder) through
            // Gemini Nano, or through cloud Gemini with the names hidden on the phone first.
            intent.getStringExtra("memory_gold")?.let { how ->
                intent.removeExtra("memory_gold")
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)   // Nano only runs in the foreground
                val dir = getExternalFilesDir(null) ?: return@let
                val where = if (how == "cloud") app.kept.memory.KeptChatModel.Where.CLOUD else app.kept.memory.KeptChatModel.Where.ON_DEVICE
                graph.scope.launch {
                    app.kept.memory.MemoryDebug.gold(java.io.File(dir, "gold.json"), java.io.File(dir, "kept_${how}_results.json"), "kept-$how") {
                        app.kept.memory.KeptChatModel(graph.ai, graph.db.ledger(), scope = { emptyList() }, where = { where }, patience = 6, trace = true,
                            cloudModel = { intent.getStringExtra("memory_model") ?: graph.policy.current.memoryModelName })
                    }
                }
            }
            // --ez memory_backfill true: saves every note that is not in memory yet, oldest first; their facts are then
            // extracted in the foreground. Progress is logged as counts only.
            if (intent.getBooleanExtra("memory_backfill", false)) {
                intent.removeExtra("memory_backfill")
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                graph.scope.launch {
                    val saved = runCatching { graph.memoryIngest.backfill(graph.db.retrieval().liveNotes()) }
                        .onFailure { android.util.Log.e("KeptMemory", "backfill failed", it) }.getOrDefault(0)
                    android.util.Log.i("KeptMemory", "backfill: $saved note(s) saved to memory")
                    while (true) {
                        val (waiting, done, failed) = graph.memoryIngest.progress()
                        android.util.Log.i("KeptMemory", "backfill progress: $waiting waiting, $done done, $failed failed")
                        if (waiting == 0) break
                        kotlinx.coroutines.delay(20_000)
                    }
                }
            }
            if (add != null || dump || forget) graph.scope.launch {
                if (forget) app.kept.memory.MemoryDebug.forget(graph.memoryIngest)
                if (add != null) app.kept.memory.MemoryDebug.add(graph.memory, graph.memoryModel, add)
                if (dump) app.kept.memory.MemoryDebug.dump(graph.memory, graph.memoryIndex, question)
            }
        }
        if (note == null && !seed) return
        graph.scope.launch {
            if (seed) DemoMemoryLoader.load(applicationContext, graph)
            if (note != null) graph.notes.addText(note, date)
        }
    }

    companion object {
        fun optionOf(s: String): OnDeviceModelOption = when (s.uppercase()) {
            "PREVIEW" -> OnDeviceModelOption.PREVIEW
            "PREVIEW_FAST" -> OnDeviceModelOption.PREVIEW_FAST
            else -> OnDeviceModelOption.STABLE
        }
    }
}

/** A secret for this process only: intents from Kept's own screens carry it, so other apps can't drive MainActivity. */
object InternalIntent {
    const val EXTRA = "kept_internal"
    val token: String = java.util.UUID.randomUUID().toString()
}
