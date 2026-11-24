package app.kept.ui

import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import android.content.Context
import android.speech.SpeechRecognizer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import androidx.work.WorkManager
import app.kept.AppGraph
import app.kept.data.Fact
import app.kept.demo.DemoMemoryLoader
import app.kept.retrieval.ModelDownloader
import com.google.firebase.ai.DownloadStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ====================================================================== Onboarding (R11, R24)

object Onboarding {
    private fun prefs(c: Context) = c.getSharedPreferences("kept", Context.MODE_PRIVATE)
    fun done(c: Context) = prefs(c).getBoolean("onboarded", false)
    fun markDone(c: Context) = prefs(c).edit().putBoolean("onboarded", true).apply()
}

@Composable
fun OnboardingScreen(graph: AppGraph, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var nano by remember { mutableStateOf("checking…") }
    var nanoProgress by remember { mutableFloatStateOf(-1f) }
    var embedder by remember { mutableStateOf(if (graph.embedder.isAvailable()) "ready" else "not downloaded") }
    var embedProgress by remember { mutableFloatStateOf(-1f) }
    var demo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { nano = graph.ai.modelStatus() }

    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(8.dp))
        Text("Kept", style = MaterialTheme.typography.headlineMedium)
        Text("Remembers for you. Tells no one.", style = MaterialTheme.typography.titleLarge)
        Text("Say or write anything — Kept turns it into memories you can ask about. Your notes are understood by Gemini Nano on this phone. " +
            "Only if you explicitly ask for a deeper reflection does a redacted outline (no names, no quotes) go to the cloud — and you see it first.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        StepCard("1 · On-device AI (Gemini Nano)", nano.contains("AVAILABLE") && !nano.contains("UN"), when {
            nanoProgress in 0f..0.999f -> "Downloading… ${(nanoProgress * 100).toInt()}%"
            else -> "Status: $nano"
        }, nanoProgress) {
            OutlinedButton(onClick = {
                scope.launch {
                    graph.ai.downloadModel()?.collect { s ->
                        when (s) {
                            is DownloadStatus.DownloadStarted -> nanoProgress = 0f
                            is DownloadStatus.DownloadInProgress -> nanoProgress = 0.5f
                            is DownloadStatus.DownloadCompleted -> nanoProgress = 1f
                            is DownloadStatus.DownloadFailed -> nano = "download failed"
                            else -> {}
                        }
                    }
                    val ms = runCatching { graph.ai.warmUp() }.getOrNull()
                    nano = graph.ai.modelStatus() + (ms?.let { " · warmed up in $it ms" } ?: "")
                }
            }) { Text("Download & warm up") }
        }
        StepCard("2 · On-device search model (EmbeddingGemma, 184 MB)", embedder == "ready" || embedder.startsWith("verified") || embedder.startsWith("downloaded"),
            if (embedProgress in 0f..0.999f) "Downloading… ${(embedProgress * 100).toInt()}%" else embedder, embedProgress) {
            OutlinedButton(enabled = embedProgress !in 0f..0.999f, onClick = {
                scope.launch {
                    embedProgress = 0f
                    embedder = try { ModelDownloader.download(ctx, onProgress = { embedProgress = it }) } catch (e: Exception) { embedProgress = -1f; "failed: ${e.message}" }
                    app.kept.pipeline.EmbedWorker.kick(ctx)
                }
            }) { Text("Download") }
        }
        StepCard("3 · Try it with a demo memory (optional)", demo != null, demo ?: "40 synthetic diary notes from “Maya” — clearly marked as demo data", -1f) {
            OutlinedButton(onClick = { scope.launch { val n = DemoMemoryLoader.load(ctx, graph); demo = "Queued $n notes — they'll be organised while Kept is open" } }) { Text("Load demo memory") }
        }
        Button(onClick = { Onboarding.markDone(ctx); onDone() }, modifier = Modifier.fillMaxWidth()) { Text("Start") }
    }
}

@Composable
private fun StepCard(title: String, done: Boolean, status: String, progress: Float, action: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (done) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
                    tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp)); Text(title, style = MaterialTheme.typography.titleSmall)
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (progress in 0f..0.999f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            if (!done) action()
        }
    }
}

// ====================================================================== Settings (R11.5, R20, task 26)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(graph: AppGraph, onBack: () -> Unit, onReview: () -> Unit, onDeleted: () -> Unit, onLedger: () -> Unit = {}, onActions: () -> Unit = {}, onHealth: () -> Unit = {},
                   onReflect: (() -> Unit)? = null, onDemo: () -> Unit = {}, onLab: () -> Unit = {}, onGraph: () -> Unit = {}, toCheck: Int = 0) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var nano by remember { mutableStateOf("checking…") }
    val drainer by graph.drainer.status.collectAsState()
    val policy by graph.policy.policy.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { nano = graph.ai.modelStatus() + ", " + graph.ai.onDeviceModelName() }
    var fgInstalled by remember { mutableStateOf(graph.device.functionGemma.isInstalled()) }
    var fgBusy by remember { mutableStateOf(false) }
    val fgImport = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { fgBusy = true; runCatching { graph.device.functionGemma.import(uri) }; fgInstalled = graph.device.functionGemma.isInstalled(); fgBusy = false }
    }

    Column(Modifier.fillMaxSize().background(t.canvas).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("You", style = MaterialTheme.typography.displaySmall)
        Row(Modifier.fillMaxWidth().softCard(t).padding(start = 10.dp, end = 18.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Mascot(72.dp)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Kept lives on this phone", style = MaterialTheme.typography.titleMedium)
                Text("Your notes and health log stay in this app's private storage. Backups are off. Only redacted requests, and meal photos you log, reach the cloud.",
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
        Text("Your memory", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        YouGroup {
            YouRow(Icons.Outlined.Hub, t.violet, "Knowledge graph", "People, places and things in your notes, and how they connect", onGraph)
            YouRow(Icons.Outlined.HelpOutline, t.amber, "Check what Kept learned",
                if (toCheck > 0) "$toCheck facts Kept wasn't sure it read right" else "Everything Kept learned is confirmed", onReview, last = true)
        }
        Text("Privacy", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        YouGroup {
            YouRow(Icons.Outlined.Lock, t.link, "What left this phone", "Every cloud request, with its exact payload", onLedger, last = true)
        }
        Text("On this phone", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        YouGroup {
            YouStatus("Gemini Nano", "Notes, questions, actions", nano, nano.startsWith("AVAILABLE"))
            YouStatus("EmbeddingGemma 300M", "Search", if (graph.embedder.isAvailable()) "ready" else "not downloaded", graph.embedder.isAvailable())
            val stt = SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
            YouStatus("Speech to text", "Voice notes", if (stt) "on-device" else "unavailable, type instead", stt)
            YouStatus("ML Kit text recognition", "Photos and receipts", "bundled", true)
            YouStatus("Cloud Gemini", "Screens, Reflect, Deep look", if (graph.cloudConfigured) "redacted only, ${policy.cloudModelName}" else "not configured", graph.cloudConfigured)
            YouStatus("FunctionGemma 270M", "Phone actions, on this phone (optional)", if (fgBusy) "copying" else if (fgInstalled) "ready" else "not added", fgInstalled)
            YouStatus("Pipeline", "Policy: ${policy.source}", drainer.lastError ?: "no problems", drainer.lastError == null, last = true)
        }
        if (!fgInstalled) YouGroup {
            YouRow(Icons.Outlined.TaskAlt, t.mint, "Add the FunctionGemma model", "Mobile Actions .litertlm from Hugging Face (Gemma terms). Phone actions work without it.",
                { fgImport.launch(arrayOf("*/*")) }, last = true)
        }
        Text("Demo", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        YouGroup {
            YouRow(Icons.Outlined.TaskAlt, t.amber, "Load Maya's demo memory", "40 synthetic notes from the persona, organised on this phone", onDemo)
            YouRow(Icons.Outlined.Science, t.muted, "Model lab", "Benchmarks and model checks", onLab, last = true)
        }
        Row(Modifier.fillMaxWidth().softCard(t).clickable { confirm = true }.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            IconDisc(Icons.Outlined.DeleteOutline, t.danger, 40.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Delete everything", style = MaterialTheme.typography.titleMedium, color = t.danger)
                Text("Notes, memories and the ledger. Models are kept.", style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
    }
    if (confirm) {
        var typed by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete everything?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("All notes, recordings, photos, memories, to-dos and the ledger will be permanently deleted from this phone. This cannot be undone. Downloaded models are kept.")
                    OutlinedTextField(typed, { typed = it }, label = { Text("Type DELETE to confirm") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = typed == "DELETE", onClick = {
                    confirm = false
                    scope.launch { deleteEverything(ctx, graph); onDeleted() }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun YouGroup(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().softCard(LocalTokens.current).padding(horizontal = 16.dp, vertical = 4.dp)) { content() }
}

@Composable
private fun YouRow(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color, title: String, sub: String, onClick: () -> Unit, last: Boolean = false) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDisc(icon, tint, 40.dp); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = t.faint, modifier = Modifier.size(20.dp))
    }
    if (!last) Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(t.line))
}

@Composable
private fun YouStatus(name: String, role: String, value: String, ok: Boolean, last: Boolean = false) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(role, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Row(Modifier.clip(RoundedCornerShape(50)).background(if (ok) t.ok.copy(alpha = 0.10f) else t.fill).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (ok) t.ok else t.faint)); Spacer(Modifier.width(6.dp))
            Text(value.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall, color = if (ok) t.ok else t.muted, maxLines = 1,
                modifier = Modifier.widthIn(max = 160.dp), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
    if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
}

/** R20.1: wipes the database, media and scheduled work. Models stay (they contain no user data). */
suspend fun deleteEverything(ctx: Context, graph: AppGraph) = withContext(Dispatchers.IO) {
    WorkManager.getInstance(ctx).cancelAllWork()
    graph.db.clearAllTables()
    graph.contextGraph.clear()
    listOf("audio", "photos", "docs", "food").forEach { File(ctx.filesDir, it).deleteRecursively() }
    ctx.cacheDir.deleteRecursively()
}

// ====================================================================== Review (R5.4, R14.3, task 24.1)

/**
 * Check what Kept learned (R5.4): facts Gemini Nano extracted but wasn't sure about — vague wording, a guessed date, or a
 * name that might be someone already known. They are left out of answers until the user keeps or forgets them.
 */
@Composable
fun ReviewScreen(graph: AppGraph, onBack: () -> Unit, onOpenNote: (Long) -> Unit) {
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    val items by graph.db.graph().observeReview().collectAsState(initial = emptyList())
    LazyColumn(Modifier.fillMaxSize().background(t.canvas).statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            PageHeader("Check what Kept learned", if (items.isEmpty()) "All checked" else "${items.size} to check", onBack = onBack)
            Text("When Kept reads a note it pulls out facts: who, what, when. If it isn't sure it read one right, it asks you here. " +
                "Until you choose, the fact isn't used in answers. Keep it if it's right; forget it if it's wrong.",
                style = MaterialTheme.typography.bodyMedium, color = t.muted, modifier = Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp))
        }
        if (items.isEmpty()) item {
            Column(Modifier.fillMaxWidth().softCard(t).padding(22.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Nothing to check", style = MaterialTheme.typography.titleMedium)
                Text("Everything Kept learned from your notes is confirmed.", style = MaterialTheme.typography.bodyMedium, color = t.muted)
            }
        }
        items(items, key = { it.id }) { f ->
            Column(Modifier.fillMaxWidth().softCard(t).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(f.type, style = MaterialTheme.typography.labelMedium, color = factColor(f.type, false))
                Text(f.summary, style = MaterialTheme.typography.titleMedium)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(t.fill).clickable { onOpenNote(f.noteId) }.padding(12.dp)) {
                    Text("From your note · ${dayLabel(f.noteDate)}", style = MaterialTheme.typography.labelSmall, color = t.muted)
                    Text("“${f.quote}”", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Keep", style = MaterialTheme.typography.labelLarge, color = t.inkLabel, modifier = Modifier.clip(RoundedCornerShape(50)).background(t.ink)
                        .clickable { scope.launch { graph.notes.setFactState(f.id, Fact.State.ACCEPTED) } }.padding(horizontal = 20.dp, vertical = 10.dp))
                    Text("Forget", style = MaterialTheme.typography.labelLarge, color = t.text, modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill)
                        .clickable { scope.launch { graph.notes.setFactState(f.id, Fact.State.REJECTED) } }.padding(horizontal = 20.dp, vertical = 10.dp))
                }
            }
        }
    }
}
