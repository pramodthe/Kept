package app.kept.ui

import android.media.MediaPlayer
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.kept.AppGraph
import app.kept.data.EvidenceSpan
import app.kept.data.Fact
import app.kept.data.FactEntityName
import app.kept.data.Note
import kotlinx.coroutines.launch

/** Note detail (R5, R10.1): the original text with each fact's evidence highlighted, and the facts with source badges. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteDetailScreen(graph: AppGraph, noteId: Long, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val note by graph.db.notes().observe(noteId).collectAsState(initial = null)
    val facts by graph.db.graph().observeFactsForNote(noteId).collectAsState(initial = emptyList())
    val spans by graph.db.graph().observeEvidenceForNote(noteId).collectAsState(initial = emptyList())
    val ents by graph.db.graph().observeEntitiesForNote(noteId).collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Long?>(null) }
    var deepLook by remember { mutableStateOf(false) }
    val withActions by graph.db.actions().observeFactIdsWithActions().collectAsState(initial = emptyList())
    val n = note ?: return

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(dayLabel(n.noteDate)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
            actions = {
                if (graph.policy.current.deeplookEnabled) IconButton(onClick = { deepLook = true }) { Icon(Icons.Outlined.Cloud, "Deep look (redacted)") }
                IconButton(onClick = { editing = true }) { Icon(Icons.Outlined.Edit, "Edit text") }
                IconButton(onClick = { scope.launch { graph.notes.trash(noteId); onBack() } }) { Icon(Icons.Outlined.Delete, "Move to trash") }
            },
        )
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(kindIcon(n.kind), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(listOfNotNull(kindLabel(n.kind), n.sourceApp, n.mood).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (n.mediaPath != null && n.kind == Note.Kind.VOICE) { Spacer(Modifier.weight(1f)); AudioButton(n.mediaPath) }
                }
            }
            if (n.kind == Note.Kind.PHOTO && n.mediaPath != null) item { PhotoView(n.mediaPath) }
            item { HighlightedText(n, facts, spans, selected) }
            item {
                StatusLine(n.status, facts.size)
                if (n.status == Note.Status.FAILED) TextButton(onClick = { scope.launch { graph.notes.retry(noteId) } }) { Text("Retry") }
            }
            if (facts.isNotEmpty()) item {
                Text("What Kept remembered", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            }
            items(facts, key = { it.id }) { f ->
                val suggestion = if (f.id in withActions) null else graph.agent.suggestionFor(f, n.noteDate)
                FactCard(f, ents.filter { it.factId == f.id }, selected == f.id, suggestion,
                    onSuggest = { p -> scope.launch { graph.agent.execute(p) } },
                    onClick = { selected = if (selected == f.id) null else f.id },
                    onAccept = { scope.launch { graph.db.graph().setFactState(f.id, Fact.State.ACCEPTED) } },
                    onReject = { scope.launch { graph.db.graph().setFactState(f.id, Fact.State.REJECTED) } })
            }
        }
    }

    if (deepLook) DeepLookSheet(graph, n.text) { deepLook = false }

    if (editing) {
        var text by remember { mutableStateOf(n.text) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(if (n.kind == Note.Kind.VOICE) "Correct transcript" else "Edit note") },
            text = { OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth().height(260.dp)) },
            confirmButton = { TextButton(onClick = { editing = false; scope.launch { graph.notes.updateText(noteId, text) } }) { Text("Save & re-organise") } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun HighlightedText(n: Note, facts: List<Fact>, spans: List<EvidenceSpan>, selected: Long?) {
    val dark = isSystemInDarkTheme()
    val typeOf = facts.associate { it.id to it.type }
    val text = n.text.ifBlank { "Transcribing…" }
    val annotated = buildAnnotatedString {
        append(text)
        spans.filter { it.factId in typeOf && it.end <= text.length }.forEach { s ->
            val c = factColor(typeOf.getValue(s.factId), dark)
            val alpha = if (selected == null || selected == s.factId) 0.22f else 0.07f
            addStyle(SpanStyle(background = c.copy(alpha = alpha)), s.start, s.end)
            if (selected == s.factId) addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), s.start, s.end)
        }
    }
    Text(annotated, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun FactCard(f: Fact, ents: List<FactEntityName>, selected: Boolean, suggestion: app.kept.agent.AgentOutcome.Preview?,
                     onSuggest: (app.kept.agent.AgentOutcome.Preview) -> Unit, onClick: () -> Unit, onAccept: () -> Unit, onReject: () -> Unit) {
    val accent = factColor(f.type, isSystemInDarkTheme())
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = if (selected) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(f.type.uppercase(), style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.Bold)
                f.factDate?.let { Text("  ·  ${dayLabel(it)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Spacer(Modifier.weight(1f))
                SourceBadge(f.inferenceSource)
            }
            Text(f.summary, style = MaterialTheme.typography.bodyMedium)
            f.reason?.let { Text("Why: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            f.due?.let { Text("Due ${dayLabel(it)}", style = MaterialTheme.typography.bodySmall, color = accent) }
            if (ents.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ents.distinctBy { it.entityId }.forEach { SuggestionChip(onClick = {}, label = { Text(it.name) }) }
            }
            suggestion?.let { s ->
                androidx.compose.material3.AssistChip(onClick = { onSuggest(s) },
                    label = { Text(s.detail?.let { "Remind me · ${it.removePrefix("Reminder ")}" } ?: "Add to my to-dos") },
                    leadingIcon = { Icon(Icons.Outlined.Alarm, null, Modifier.size(16.dp)) })
            }
            if (f.state == Fact.State.REVIEW) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Not sure about this one", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onReject) { Text("Forget") }
                OutlinedButton(onClick = onAccept) { Text("Keep") }
            }
        }
    }
}

@Composable
fun SourceBadge(source: String) {
    val onDevice = source != "IN_CLOUD"
    Surface(shape = MaterialTheme.shapes.small, color = if (onDevice) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.PhoneAndroid, null, Modifier.size(12.dp))
            Spacer(Modifier.width(3.dp))
            Text(if (onDevice) "On-device" else "Cloud (redacted)", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun AudioButton(path: String) {
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(path) { onDispose { player?.release(); player = null } }
    IconButton(onClick = {
        player?.let { it.release(); player = null } ?: run {
            player = MediaPlayer().apply {
                setDataSource(path); prepare(); start()
                setOnCompletionListener { mp -> mp.release(); player = null }
            }
        }
    }) { Icon(if (player != null) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, "Play recording") }
}

