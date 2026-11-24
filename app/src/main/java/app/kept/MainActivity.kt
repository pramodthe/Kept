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
 */
class MainActivity : ComponentActivity() {

    private val labLines = mutableStateListOf<String>()
    private val askRequest = mutableStateOf<String?>(null)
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
        val autoSpike = if (first) intent.getStringExtra("spike") else null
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
                    val tabbed = screen in app.kept.ui.TABS_MAIN || screen == "entity" || screen == "detail"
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
                        "detail" -> NoteDetailScreen(graph, noteId) { back() }
                        "ledger" -> LedgerScreen(graph) { back() }
                        "health" -> androidx.compose.runtime.key(healthStart) {
                            app.kept.ui.HealthScreen(graph, onBack = { healthStart = null; back() }, onLedger = { screen = "ledger" }, startWith = healthStart)
                        }
                        "actions" -> ActionsScreen(graph) { back() }
                        "documents" -> app.kept.ui.DocumentsScreen(graph, onBack = { back() }, onOpen = { noteId = it; screen = "detail" })
                        "onboarding" -> app.kept.ui.OnboardingScreen(graph) { screen = "timeline" }
                        "settings" -> app.kept.ui.SettingsScreen(graph, onBack = { screen = "timeline" }, onReview = { screen = "review" }, onLedger = { screen = "ledger" }, onActions = { screen = "actions" },
                            onDeleted = { screen = "timeline" }, onHealth = { healthStart = null; screen = "health" },
                            onReflect = if (graph.policy.policy.collectAsState().value.reflectEnabled) ({ screen = "reflect" }) else null,
                            onDemo = { scope.launch { DemoMemoryLoader.load(applicationContext, graph) } }, onLab = { screen = "lab" })
                        "review" -> app.kept.ui.ReviewScreen(graph, onBack = { back() }, onOpenNote = { noteId = it; screen = "detail" })
                        "memory" -> app.kept.ui.MemoryScreen(graph, onBack = { graphHighlight.value = emptySet(); screen = "timeline" },
                            onOpenEntity = { entityId = it; screen = "entity" }, highlight = graphHighlight.value,
                            onOpenNote = { noteId = it; screen = "detail" })
                        "entity" -> app.kept.ui.EntityScreen(graph, entityId, onBack = { screen = "memory" },
                            onOpenNote = { noteId = it; screen = "detail" }, onOpenEntity = { entityId = it })
                        "reflect" -> ReflectScreen(graph, onBack = { back() }, onOpenNote = { noteId = it; screen = "detail" })
                        "ask" -> androidx.compose.runtime.key(pendingAsk) {
                            AskScreen(graph, pendingAsk, onBack = { askRequest.value = null; back() },
                                onOpenNote = { noteId = it; screen = "detail" }, onOpenActions = { screen = "actions" },
                                onShowGraph = { graphHighlight.value = it; screen = "memory" },
                                onCapture = { capture = true }, onSpeak = { screen = "voice" },
                                onOpenHealth = { healthStart = null; screen = "health" }, onLedger = { screen = "ledger" })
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
                                    androidx.compose.runtime.LaunchedEffect(Unit) {
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { graph.health.activity.refresh() } }
                                    }
                                    val open = actions.filter { it.status != "done" }
                                    val dueAt = { a: app.kept.data.ActionItem -> a.dueAt?.let { runCatching { java.time.LocalDateTime.parse(it) }.getOrNull() } }
                                    val next = open.filter { dueAt(it) != null }.minByOrNull { dueAt(it)!! } ?: open.firstOrNull()
                                    app.kept.ui.HomeSummary(
                                        openTodos = open.size, dueToday = open.count { dueAt(it)?.toLocalDate()?.let { d -> !d.isAfter(today) } == true },
                                        nextTodo = next?.let { n -> n.text + (dueAt(n)?.let { d -> ", " + (if (d.toLocalDate() == today) "today " else d.format(java.time.format.DateTimeFormatter.ofPattern("EEE ", java.util.Locale.UK))) +
                                            d.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.UK)).lowercase() } ?: "") },
                                        toCheck = review.size, notes = notes.size,
                                        lastNote = notes.firstOrNull()?.let { app.kept.ui.listTitle(it, docMap[it.id]).first },
                                        documents = docs.size, health = app.kept.health.HealthMath.day(today, prof, meals, act),
                                    )
                                },
                                factCount = facts, outstanding = outstanding,
                                onAssistant = { askRequest.value = null; screen = "ask" },
                                onPage = { p -> if (p == "health") healthStart = null; screen = p },
                                brief = {
                                    // Daily brief (R27): deterministic, from the context graph; refreshed when notes or facts change.
                                    val briefer = remember { app.kept.genui.Brief(graph, applicationContext) }
                                    var msgs by remember { mutableStateOf<List<String>>(emptyList()) }
                                    var version by remember { mutableStateOf(0) }
                                    androidx.compose.runtime.LaunchedEffect(notes.size, facts, version) { msgs = runCatching { briefer.messages() }.getOrDefault(emptyList()) }
                                    if (msgs.isNotEmpty()) androidx.compose.runtime.key(msgs) {
                                        app.kept.ui.a2ui.KeptSurfaceHost(msgs, onEvent = { e ->
                                            val c = e.context
                                            when (e.type) {
                                                "brief" -> { briefer.mark("${c["key"]}", "${c["action"]}"); version++ }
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
                    }
                    if (tabbed) app.kept.ui.KeptNavBar(screen, onTab = { t -> screen = t }, onAssistant = { askRequest.value = null; screen = "ask" })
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
        val note = intent.getStringExtra("note")
        val date = intent.getStringExtra("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        val seed = intent.getBooleanExtra("seed", false)
        intent.getStringExtra("ask")?.let { askRequest.value = it }
        intent.getStringExtra("photo")?.let { path ->
            val src = java.io.File(getExternalFilesDir(null), path)
            if (src.exists()) graph.scope.launch {
                val dst = java.io.File(java.io.File(filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.png")
                src.copyTo(dst); graph.notes.addPhotoFile(dst, LocalDate.of(2026, 10, 30))
            }
        }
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
