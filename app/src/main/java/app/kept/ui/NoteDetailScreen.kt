package app.kept.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.outlined.Description
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.CallSplit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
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
import androidx.compose.foundation.selection.selectable
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Note page: Details (title, properties, your words with Kept's highlights) and What Kept learned (each fact as a card,
 * with its type, the people in it and a quick action).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteDetailScreen(graph: AppGraph, noteId: Long, onAskAbout: (app.kept.retrieval.Focus) -> Unit = {}, onTrashed: (Long) -> Unit = {}, onBack: () -> Unit) {
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    val note by graph.db.notes().observe(noteId).collectAsState(initial = null)
    val facts by remember(noteId) { graph.db.graph().observeFactsForNote(noteId).map { fs -> fs.filterNot { app.kept.extract.FactText.isEmpty(it.summary) } } }
        .collectAsState(initial = emptyList())
    val spans by graph.db.graph().observeEvidenceForNote(noteId).collectAsState(initial = emptyList())
    val ents by graph.db.graph().observeEntitiesForNote(noteId).collectAsState(initial = emptyList())
    val doc by graph.db.docs().observe(noteId).collectAsState(initial = null)
    var editing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Long?>(null) }
    var deepLook by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    val withActions by graph.db.actions().observeFactIdsWithActions().collectAsState(initial = emptyList())
    val n = note ?: return
    // A document by who + what ("Argos receipt" · "1.7L stainless steel kettle"); a note by its first sentence.
    val docName = doc?.let { DocNames.of(it.type, it.title, it.merchant) }
    val title = docName?.title ?: noteTitle(n.text.ifBlank { kindLabel(n.kind) + " note" }).first
    val kindTint = when (n.kind) { Note.Kind.VOICE -> t.violet; Note.Kind.PHOTO -> t.amber; Note.Kind.SHARED -> t.mint; Note.Kind.DOCUMENT -> t.mint; else -> t.link }

    Column(Modifier.fillMaxSize().pageWash(t, listOf(kindTint, Fur.violet), 0.18f).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
            Spacer(Modifier.weight(1f))
            if (n.mediaPath != null && n.kind == Note.Kind.VOICE) { AudioButton(n.mediaPath); Spacer(Modifier.width(8.dp)) }
            RoundButton(Icons.Outlined.Edit, "Edit") { editing = true }
            Spacer(Modifier.width(8.dp))
            Box {
                RoundButton(Icons.Outlined.MoreHoriz, "More") { menu = true }
                DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(20.dp), containerColor = t.card) {
                    if (graph.policy.current.deeplookEnabled) DropdownMenuItem(text = { Text("Deep look (names hidden)") }, onClick = { menu = false; deepLook = true })
                    // Straight to the trash, with Undo offered on the page you land on.
                    DropdownMenuItem(text = { Text("Move to trash", color = t.danger) }, onClick = { menu = false; scope.launch { graph.notes.trash(noteId); onTrashed(noteId); onBack() } })
                }
            }
        }
        // Tabs with an ink underline
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            listOf("Details", "What Kept learned (${facts.size})").forEachIndexed { i, label ->
                Column(Modifier.weight(1f).selectable(selected = tab == i, role = androidx.compose.ui.semantics.Role.Tab) { tab = i }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, style = MaterialTheme.typography.titleSmall, color = if (tab == i) t.text else t.muted)
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(2.dp).background(if (tab == i) t.ink else t.line))
                }
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (tab == 0) {
                // What it is and when, then the note itself (the content comes first), then the details.
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconDisc(kindIcon(n.kind), kindTint, 32.dp); Spacer(Modifier.width(10.dp))
                        Text(listOfNotNull(doc?.let { app.kept.data.NoteDoc.Type.label(it.type) } ?: kindLabel(n.kind),
                            java.time.LocalDate.parse(n.noteDate).format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.UK))).joinToString(" · "),
                            style = MaterialTheme.typography.labelLarge, color = t.muted)
                    }
                    // A one-sentence note is its own title: its words are shown once, in the card below, not twice.
                    val wholeNote = doc == null && n.text.isNotBlank() && noteTitle(n.text).second.isBlank()
                    if (!wholeNote) Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp))
                    docName?.what?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = t.muted, modifier = Modifier.padding(top = 2.dp)) }
                    // Ask the assistant about this note: it opens with the note pinned, answered on this phone.
                    Row(Modifier.padding(top = 14.dp).clip(RoundedCornerShape(50))
                        .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Fur.violet.copy(alpha = 0.16f), Fur.blue.copy(alpha = 0.12f))))
                        .clickable(role = Role.Button, onClickLabel = "Ask about this note") { onAskAbout(app.kept.retrieval.Focus(title, noteIds = listOf(noteId))) }
                        .padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Mascot(30.dp, glow = false); Spacer(Modifier.width(8.dp))
                        Text("Ask about this note", style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (n.kind == Note.Kind.PHOTO && n.mediaPath != null) item { PhotoView(n.mediaPath) }
                if (n.kind == Note.Kind.DOCUMENT && n.mediaPath != null) {
                    val pages = (doc?.pages ?: 1).coerceIn(1, 12)
                    items(pages) { i -> PdfPageView(n.mediaPath, i) }
                }
                // A note's own words first; a receipt or letter's scanned text after its details (it's mostly noise).
                if (doc == null) item { HighlightedText(n, facts, spans, selected) }
                item {
                    Column(Modifier.fillMaxWidth().flatCard(t).padding(horizontal = 18.dp, vertical = 6.dp)) {
                        Property(kindIcon(n.kind), "Captured as", listOfNotNull(kindLabel(n.kind), n.sourceApp,
                            doc?.pages?.takeIf { it > 1 }?.let { "$it pages" }).joinToString(", "))
                        doc?.let { d ->
                            Property(Icons.Outlined.Description, "What it is", app.kept.data.NoteDoc.Type.label(d.type))
                            listOfNotNull(d.merchant?.let(DocNames::tidy), d.total).takeIf { it.isNotEmpty() }?.let { Property(Icons.Outlined.Payments, "From", it.joinToString(" · ")) }
                            d.docDate?.takeIf { it.take(10) != n.noteDate }?.let { Property(Icons.Outlined.CalendarMonth, "Dated", java.time.LocalDate.parse(it.take(10)).format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.UK))) }
                            d.appointmentAt?.let { a -> Property(Icons.Outlined.Event, d.appointmentWhat ?: "Appointment",
                                java.time.LocalDateTime.parse(a).format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM yyyy, h:mm a", java.util.Locale.UK))) }
                        }
                        val people = ents.filter { it.type == "person" }.distinctBy { it.entityId }
                        val other = ents.filter { it.type != "person" }.distinctBy { it.entityId }
                        if (people.isNotEmpty()) PropertyChips(Icons.Outlined.Person, "People", people.map { it.name }, t.violet)
                        if (other.isNotEmpty()) PropertyChips(Icons.Outlined.Place, "Places and things", other.map { it.name }.take(6), t.mint)
                        Property(Icons.Outlined.Lock, "Status", when (n.status) {
                            Note.Status.PROCESSED -> if (facts.isEmpty()) "Nothing to remember" else "${facts.size} ${if (facts.size == 1) "thing" else "things"} remembered, on this phone"
                            Note.Status.FAILED -> "Couldn't organise"
                            else -> "Organising on this phone"
                        }, last = true)
                    }
                    if (n.status == Note.Status.FAILED) TextButton(onClick = { scope.launch { graph.notes.retry(noteId) } }) { Text("Retry") }
                }
                if (doc != null) item { HighlightedText(n, facts, spans, selected, scanned = true) }
            } else {
                if (facts.isEmpty()) item { Text("Nothing to remember in this note.", style = MaterialTheme.typography.bodyLarge, color = t.muted) }
                items(facts, key = { it.id }) { f ->
                    val suggestion = if (f.id in withActions) null else graph.agent.suggestionFor(f, n.noteDate)
                    FactCard(f, ents.filter { it.factId == f.id }, selected == f.id, suggestion,
                        onSuggest = { p -> scope.launch { graph.agent.execute(p) } },
                        onClick = { selected = if (selected == f.id) null else f.id; tab = 0 },
                        onAccept = { scope.launch { graph.notes.setFactState(f.id, Fact.State.ACCEPTED) } },
                        onReject = { scope.launch { graph.notes.setFactState(f.id, Fact.State.REJECTED) } })
                }
            }
        }
    }

    if (deepLook) DeepLookSheet(graph, n.text) { deepLook = false }

    if (editing) EditSheet(if (n.kind == Note.Kind.VOICE) "Correct the transcript" else "Edit note", n.text, "Save",
        note = "Kept organises the note again on this phone after you save.", minLines = 6, onDismiss = { editing = false }) { text ->
        editing = false; scope.launch { graph.notes.updateText(noteId, text) }
    }
}

/** One PDF page, rendered on the phone. */
@Composable
private fun PdfPageView(path: String, index: Int) {
    val bmp by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, path, index) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.kept.capture.PdfPages.render(java.io.File(path), index, 1280) }.getOrNull() }
    }
    bmp?.let {
        androidx.compose.foundation.Image(it.asImageBitmap(), "Page ${index + 1}", contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(androidx.compose.ui.graphics.Color.White))
    }
}

@Composable
private fun Property(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, last: Boolean = false) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = t.muted, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = t.muted, modifier = Modifier.width(104.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
    if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
}

@Composable
private fun PropertyChips(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, values: List<String>, tint: androidx.compose.ui.graphics.Color) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = t.muted, modifier = Modifier.padding(top = 5.dp).size(18.dp)); Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = t.muted, modifier = Modifier.width(104.dp).padding(top = 4.dp))
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            values.forEach { Pill(it, tint.copy(alpha = 0.12f), tint) }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
}

@Composable
private fun HighlightedText(n: Note, facts: List<Fact>, spans: List<EvidenceSpan>, selected: Long?, scanned: Boolean = false) {
    val t = LocalTokens.current
    val dark = isSystemInDarkTheme()
    val typeOf = facts.associate { it.id to it.type }
    val text = n.text.ifBlank { "Transcribing…" }
    // A photo or document's text ends with one line Kept wrote itself ("📷 Receipt for a kettle from Argos — £32.00"),
    // so the item can be found by meaning. That line was not read from the page: it is shown apart, under its own label.
    val marks = listOf(app.kept.pipeline.ForegroundDrainer.PHOTO_MARK, app.kept.pipeline.ForegroundDrainer.DOC_MARK)
    val cut = if (!scanned) null else marks.mapNotNull { m ->
        val i = if (text.startsWith(m)) 0 else text.lastIndexOf("\n$m").takeIf { it >= 0 }?.plus(1)
        i?.let { it to it + m.length }
    }.maxByOrNull { it.first }
    // One stretch of the note, with the phrases Kept relied on tinted by the kind of fact (the same colour as its card).
    fun stretch(from: Int, to: Int) = buildAnnotatedString {
        append(text.substring(from, to))
        spans.filter { it.factId in typeOf && it.end <= text.length && it.start < to && it.end > from }.forEach { sp ->
            val c = factColor(typeOf.getValue(sp.factId), dark)
            val alpha = if (selected == null || selected == sp.factId) 0.22f else 0.07f
            val (x, y) = (maxOf(sp.start, from) - from) to (minOf(sp.end, to) - from)
            addStyle(SpanStyle(background = c.copy(alpha = alpha)), x, y)
            if (selected == sp.factId) addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), x, y)
        }
    }
    val bodyEnd = cut?.first?.let { text.substring(0, it).trimEnd().length } ?: text.length
    val body = stretch(0, bodyEnd)
    val described = cut?.let { stretch(it.second, text.length) }
    // In a white card like the rest of the page. Your own words are set large, for reading. Text read from a photo
    // or PDF is the same thing the picture above already shows, so it is smaller, under its own heading, and folded
    // when long (it opens by itself when a fact is picked, so the highlighted words are never hidden).
    var open by remember { mutableStateOf(false) }
    val long = scanned && (body.lines().size > 10 || body.length > 500)
    val small = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp)
    Column(Modifier.fillMaxWidth().flatCard(t).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (body.isNotBlank()) {
            if (scanned) Text("Text read from it", style = MaterialTheme.typography.titleSmall, color = t.muted)
            Text(body, style = if (scanned) small else MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 27.sp),
                maxLines = if (long && !open && selected == null) 8 else Int.MAX_VALUE, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (long && selected == null) Text(if (open) "Show less" else "Show all", style = MaterialTheme.typography.labelLarge, color = t.link,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { open = !open }.padding(vertical = 8.dp))
        }
        if (described != null && described.isNotBlank()) {
            if (body.isNotBlank()) Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(t.line))
            Text("How Kept described it", style = MaterialTheme.typography.titleSmall, color = t.muted)
            Text(described, style = small)
        }
    }
}

@Composable
private fun FactCard(f: Fact, ents: List<FactEntityName>, selected: Boolean, suggestion: app.kept.agent.AgentOutcome.Preview?,
                     onSuggest: (app.kept.agent.AgentOutcome.Preview) -> Unit, onClick: () -> Unit, onAccept: () -> Unit, onReject: () -> Unit) {
    val t = LocalTokens.current
    val accent = factColor(f.type, false)
    val icon = when (f.type) {
        "Decision" -> Icons.Outlined.CallSplit; "Commitment" -> Icons.Outlined.TaskAlt; "Purchase" -> Icons.Outlined.Payments
        "Feeling" -> Icons.Outlined.FavoriteBorder; "Instruction" -> Icons.Outlined.MenuBook; "Event" -> Icons.Outlined.Event
        else -> Icons.Outlined.Lightbulb
    }
    Column(Modifier.fillMaxWidth().softCard(t).clickable(role = Role.Button, onClick = onClick).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconDisc(icon, accent, 40.dp); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(f.type, style = MaterialTheme.typography.labelLarge, color = accent)
                f.factDate?.let { Text(dayLabel(it), style = MaterialTheme.typography.bodySmall, color = t.muted) }
            }
            SourceBadge(f.inferenceSource)
        }
        Text(app.kept.extract.FactText.clean(f.summary), style = MaterialTheme.typography.titleMedium)
        f.reason?.let { Text("Why: $it", style = MaterialTheme.typography.bodyMedium, color = t.muted) }
        f.due?.let { Text("Due ${dayLabel(it)}", style = MaterialTheme.typography.bodyMedium, color = accent) }
        if (ents.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ents.distinctBy { it.entityId }.forEach { Pill(it.name, t.fill, t.text) }
        }
        suggestion?.let { s ->
            Row(Modifier.clip(RoundedCornerShape(50)).background(t.ink).clickable(role = Role.Button) { onSuggest(s) }.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Alarm, null, tint = t.inkLabel, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                Text(s.detail?.let { "Remind me, ${it.removePrefix("Reminder ")}" } ?: "Add to my to-dos", style = MaterialTheme.typography.labelLarge, color = t.inkLabel)
            }
        }
        if (f.state == Fact.State.REVIEW) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Not sure about this one", style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.weight(1f))
            Text("Forget", style = MaterialTheme.typography.labelLarge, modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill).clickable(role = Role.Button, onClick = onReject).padding(horizontal = 14.dp, vertical = 8.dp))
            Spacer(Modifier.width(8.dp))
            Text("Keep", style = MaterialTheme.typography.labelLarge, color = t.inkLabel, modifier = Modifier.clip(RoundedCornerShape(50)).background(t.ink).clickable(role = Role.Button, onClick = onAccept).padding(horizontal = 14.dp, vertical = 8.dp))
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
    RoundButton(if (player != null) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, "Play recording") {
        player?.let { it.release(); player = null } ?: run {
            player = MediaPlayer().apply {
                setDataSource(path); prepare(); start()
                setOnCompletionListener { mp -> mp.release(); player = null }
            }
        }
    }
}

