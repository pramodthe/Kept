package app.kept.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kept.data.Note
import app.kept.data.NoteRow
import app.kept.pipeline.DrainerStatus
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(
    notes: List<NoteRow>,
    outstanding: Int,
    drainer: DrainerStatus,
    factCount: Int,
    onOpen: (Long) -> Unit,
    onWrite: () -> Unit,
    onVoice: () -> Unit,
    onLab: () -> Unit,
    onSeedDemo: () -> Unit,
    onAsk: () -> Unit,
    onReflect: () -> Unit,
    onLedger: () -> Unit,
    onActions: () -> Unit,
    onMemory: () -> Unit = {},
    onSettings: () -> Unit = {},
    photoButton: @Composable () -> Unit = {},
    reflectEnabled: Boolean = true,
    brief: @Composable () -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Kept", style = MaterialTheme.typography.headlineMedium)
                        Text("Remembers for you. Tells no one.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = {
                    IconButton(onClick = onMemory) { Icon(Icons.Outlined.Hub, "Memory graph") }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("To-dos & activity") }, onClick = { menu = false; onActions() })
                        if (reflectEnabled) DropdownMenuItem(text = { Text("Reflect (cloud, redacted)") }, onClick = { menu = false; onReflect() })
                        DropdownMenuItem(text = { Text("Privacy ledger") }, onClick = { menu = false; onLedger() })
                        DropdownMenuItem(text = { Text("Load demo memory (Maya)") }, onClick = { menu = false; onSeedDemo() })
                        DropdownMenuItem(text = { Text("Settings & status") }, onClick = { menu = false; onSettings() })
                        DropdownMenuItem(text = { Text("Model lab") }, onClick = { menu = false; onLab() })
                    }
                },
            )
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                photoButton()
                FloatingActionButton(onClick = onWrite, containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                    Icon(Icons.Outlined.Edit, "Write a note")
                }
                LargeFloatingActionButton(onClick = onVoice) { Icon(Icons.Outlined.Mic, "Record a voice note", Modifier.size(36.dp)) }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            PrivacyStrip(factCount, outstanding, drainer, onLedger)
            Surface(
                onClick = onAsk, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text("Ask Kept… “Who is Daniel?”", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (notes.isEmpty()) EmptyState(onSeedDemo) else LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 180.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "brief") { brief() }
                var lastDate: String? = null
                notes.forEach { n ->
                    if (n.noteDate != lastDate) {
                        lastDate = n.noteDate
                        item(key = "h-${n.noteDate}") {
                            Text(dayLabel(n.noteDate), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp, start = 4.dp))
                        }
                    }
                    item(key = n.id) { NoteCard(n) { onOpen(n.id) } }
                }
            }
        }
    }
}

@Composable
private fun PrivacyStrip(facts: Int, outstanding: Int, drainer: DrainerStatus, onClick: () -> Unit) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (outstanding > 0 && drainer.pausedUntil == null) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            } else Icon(Icons.Outlined.Lock, null, Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            val text = when {
                drainer.lastError != null && outstanding > 0 -> "${drainer.lastError} · $outstanding waiting"
                outstanding > 0 -> "Organizing your notes on this phone… $outstanding left"
                else -> "$facts memories · organised on this phone · 0 characters of raw text sent"
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun NoteCard(n: NoteRow, onClick: () -> Unit) {
    val photo = n.mediaPath?.takeIf { n.kind == Note.Kind.PHOTO }
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(kindIcon(n.kind), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(listOfNotNull(kindLabel(n.kind), n.sourceApp, n.mood).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            photo?.let { PhotoView(it, maxHeight = 140.dp, maxSide = 512); Spacer(Modifier.height(6.dp)) }
            Text(n.text.ifBlank { if (n.kind == Note.Kind.PHOTO) "Reading the photo…" else "Transcribing…" }, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            StatusLine(n.status, n.factCount)
        }
    }
}

@Composable
fun StatusLine(status: String, factCount: Int) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        when (status) {
            Note.Status.PROCESSED -> {
                Icon(Icons.Outlined.Lock, null, Modifier.size(14.dp), tint = c.primary); Spacer(Modifier.width(4.dp))
                Text(if (factCount == 0) "Nothing to remember here" else "$factCount ${if (factCount == 1) "memory" else "memories"} · on-device",
                    style = MaterialTheme.typography.labelMedium, color = c.primary)
            }
            Note.Status.FAILED -> {
                Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(14.dp), tint = c.error); Spacer(Modifier.width(4.dp))
                Text("Couldn't organise — tap to retry", style = MaterialTheme.typography.labelMedium, color = c.error)
            }
            Note.Status.PENDING_MODEL -> Text("Waiting for the on-device model", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            else -> {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp); Spacer(Modifier.width(6.dp))
                Text(if (status == Note.Status.PROCESSING) "Organising…" else "Queued", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EmptyState(onSeedDemo: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Say or write anything.", style = MaterialTheme.typography.headlineSmall)
            Text("Kept quietly turns it into memories you can ask about later. Everything is organised on this phone.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Or load Maya's demo memory", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClick = onSeedDemo).padding(8.dp))
        }
    }
}

fun kindIcon(kind: String) = when (kind) {
    Note.Kind.VOICE -> Icons.Outlined.Mic
    Note.Kind.SHARED -> Icons.Outlined.Share
    Note.Kind.PHOTO -> Icons.Outlined.PhotoCamera
    else -> Icons.AutoMirrored.Outlined.Notes
}

fun kindLabel(kind: String) = when (kind) {
    Note.Kind.VOICE -> "Voice"; Note.Kind.SHARED -> "Shared"; Note.Kind.PHOTO -> "Photo"; else -> "Note"
}

fun dayLabel(iso: String): String {
    val d = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
    val today = LocalDate.now()
    return when (d) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "EEE d MMM" else "EEE d MMM yyyy"))
    }
}
