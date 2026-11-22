package app.kept.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import app.kept.AppGraph
import app.kept.agent.Agent
import app.kept.agent.AgentOutcome
import app.kept.agent.Tool
import app.kept.ai.Source
import app.kept.retrieval.AskOutcome
import app.kept.retrieval.Citation
import app.kept.retrieval.Fusion
import kotlinx.coroutines.launch

/** Ask Kept (R7): cited answers over your own memory, with an inspectable retrieval trace (R6.4). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskScreen(graph: AppGraph, initial: String? = null, onBack: () -> Unit, onOpenNote: (Long) -> Unit, onOpenActions: () -> Unit = {},
              onShowGraph: (Set<Long>) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var question by remember { mutableStateOf(initial.orEmpty()) }
    var asked by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<AskOutcome?>(null) }
    var screen by remember { mutableStateOf<app.kept.genui.GenUiEngine.Screen?>(null) }   // GenUI: written by the model, filled from the graph
    var formResult by remember { mutableStateOf<String?>(null) }
    var trace by remember { mutableStateOf<Citation?>(null) }
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    var agentOutcome by remember { mutableStateOf<AgentOutcome?>(null) }
    var doneAuditId by remember { mutableStateOf<Long?>(null) }
    var undone by remember { mutableStateOf(false) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val ctx = LocalContext.current
    val androidCtx = ctx

    LaunchedEffect(Unit) {
        val people = graph.db.retrieval().recentPeople(3)
        suggestions = people.map { "Who is $it?" } + listOf("What do I need to do this week?", "What did I spend money on recently?",
            people.firstOrNull()?.let { "Remind me to call $it tomorrow at 6" } ?: "Remind me to water the plants tomorrow")
    }
    fun submit(q: String) {
        if (q.isBlank() || busy) return
        asked = q; busy = true; outcome = null; screen = null; formResult = null; agentOutcome = null; doneAuditId = null; undone = false
        val genui = app.kept.genui.GenUiEngine(graph)
        scope.launch {
            if (Agent.looksLikeAction(q)) {
                // Actions: on-device tool call → on-device validation → preview; nothing runs until you confirm (R12).
                val a = try { graph.agent.plan(q) } catch (e: Exception) { AgentOutcome.Failed(e.message ?: "error") }
                if (a is AgentOutcome.Navigate && a.tool == Tool.LIST_ACTIONS) { busy = false; onOpenActions(); return@launch }
                // GenUI: the validated preview becomes an editable form the user confirms.
                val p = a as? AgentOutcome.Preview
                val s = runCatching { genui.screen(app.kept.retrieval.Query(q, entities = listOfNotNull(p?.args?.personName)), p) }
                    .onFailure { android.util.Log.w("KeptGenUI", "screen failed", it) }.getOrNull()
                if (s != null && s.hasForm) { screen = s; busy = false; return@launch }
                if (a !is AgentOutcome.Navigate) { agentOutcome = a; busy = false; return@launch }
            }
            // Questions: the screen is written in parallel with the text answer, from the same on-device parse.
            outcome = try {
                graph.ask.ask(q, onParsed = { pq ->
                    // Progressive: the on-device default screen appears at once (~0.7 s); the cloud-written screen
                    // replaces it when it arrives (p50 ~2 s, slow tail ~10 s on the free tier) — B13.
                    scope.launch {
                        runCatching { genui.screen(pq, useCloud = false) }.getOrNull()?.let { if (screen == null && asked == q) screen = it }
                    }
                    scope.launch {
                        runCatching { genui.screen(pq) }.onFailure { android.util.Log.w("KeptGenUI", "screen failed", it) }.getOrNull()
                            ?.takeIf { it.source == "cloud" && asked == q }?.let { screen = it }
                    }
                })
            } catch (e: Exception) { AskOutcome.Failed(e.message ?: "error", emptyList(), emptyMap()) }
            busy = false
        }
    }
    LaunchedEffect(initial) { if (!initial.isNullOrBlank()) submit(initial) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Ask Kept") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.padding(pad).imePadding()) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (asked == null) {
                    item { Text("Ask anything about your life. Answers come only from your notes, with sources.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            suggestions.forEach { s -> SuggestionChip(onClick = { question = s; submit(s) }, label = { Text(s) }) }
                        }
                    }
                } else {
                    item { Text(asked!!, style = MaterialTheme.typography.titleLarge) }
                    if (busy) item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp))
                            Text("Searching your memory on this phone…", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    agentOutcome?.let { a ->
                        item {
                            ActionCard(a, doneAuditId, undone,
                                onConfirm = { p ->
                                    scope.launch {
                                        if (p.args.dueAt != null && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                                            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        doneAuditId = graph.agent.execute(p)
                                    }
                                },
                                onCancel = { agentOutcome = null; asked = null },
                                onUndo = { id -> scope.launch { undone = graph.agent.undo(id) } },
                                onOpenActions = onOpenActions)
                        }
                    }
                    screen?.let { sc -> item(key = "screen-$asked-${sc.messages.hashCode()}") {
                        androidx.compose.runtime.key(sc.messages) {
                          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            app.kept.ui.a2ui.KeptSurfaceHost(sc.messages, onEvent = { e ->
                                val ctx = e.context
                                when (e.type) {
                                    "submit" -> scope.launch {
                                        formResult = runCatching { submitForm(graph, ctx, androidCtx) { notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) } }
                                            .getOrElse { "Couldn't do that: ${it.message}" }
                                    }
                                    "prepare" -> scope.launch {
                                        (ctx["entityId"] as? Number)?.toLong()?.let { graph.db.memory().entity(it) }?.let { en ->
                                            question = "Prepare me for ${en.canonicalName}"; submit(question)
                                        }
                                    }
                                    "remind" -> (ctx["text"] as? String)?.let { t -> question = "Remind me to ${t.trimEnd('.')}"; submit(question) }
                                    "open_note" -> (ctx["noteId"] as? Number)?.toLong()?.let(onOpenNote)
                                    "open_entity" -> scope.launch {
                                        (ctx["entityId"] as? Number)?.toLong()?.let { graph.db.memory().entity(it) }?.let { en ->
                                            question = "Who is ${en.canonicalName}?"; submit(question)
                                        }
                                    }
                                }
                            })
                            Text(if (sc.source == "cloud") "Screen written by Gemini from the shape of your data · values from this phone · %.1f s".format(sc.latencyMs / 1000.0)
                                else "Screen built on this phone", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 4.dp))
                          }
                        }
                    } }
                    formResult?.let { r -> item { Text("✓ $r", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(4.dp)) } }
                    outcome?.takeUnless { it is AskOutcome.NotFound && screen?.hasForm == true }?.let { o ->
                        item { OutcomeCard(o) { n -> trace = o.citations.firstOrNull { it.n == n } } }
                        if (o.citations.isNotEmpty() && o !is AskOutcome.NotFound) {
                            item { Text("Sources", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp)) }
                            val shown = if (o is AskOutcome.Answer && o.cited.isNotEmpty()) o.citations.filter { it.n in o.cited } else o.citations.take(5)
                            itemsIndexed(shown, key = { _, c -> c.n }) { _, c ->
                                SourceRow(c) { if (o is AskOutcome.Found) onOpenNote(c.result.noteId) else trace = c }
                                NotePhoto(graph, c.result.noteId)
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = question, onValueChange = { question = it }, modifier = Modifier.weight(1f),
                    placeholder = { Text("Who is Daniel?") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { submit(question) }),
                )
                IconButton(enabled = question.isNotBlank() && !busy, onClick = { submit(question) }) { Icon(Icons.AutoMirrored.Outlined.Send, "Ask") }
            }
        }
    }

    trace?.let { c ->
        ModalBottomSheet(onDismissRequest = { trace = null }) {
            TraceSheet(c, onShowGraph = {
                // "Why this answer" (R15.5): highlight every entity on the cited facts' paths.
                val o = outcome
                val factIds = (o?.citations ?: listOf(c)).filter { o !is AskOutcome.Answer || it.n in o.cited }.mapNotNull { it.result.fact?.id }
                scope.launch { trace = null; onShowGraph(graph.db.retrieval().entitiesForFacts(factIds).map { it.entityId }.toSet()) }
            }) { trace = null; onOpenNote(c.result.noteId) }
        }
    }
}

@Composable
private fun OutcomeCard(o: AskOutcome, onCite: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    Card(colors = CardDefaults.cardColors(containerColor = c.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (o) {
                is AskOutcome.Answer -> {
                    val linkStyle = TextLinkStyles(SpanStyle(color = c.primary, fontWeight = FontWeight.Bold))
                    val text = buildAnnotatedString {
                        var last = 0
                        Regex("\\[(\\d{1,2})]").findAll(o.text).forEach { m ->
                            append(o.text.substring(last, m.range.first))
                            val n = m.groupValues[1].toInt()
                            withLink(LinkAnnotation.Clickable("cite-$n", linkStyle) { onCite(n) }) { append(m.value) }
                            last = m.range.last + 1
                        }
                        append(o.text.substring(last))
                    }
                    Text(text, style = MaterialTheme.typography.bodyLarge)
                    if (o.unverified.isNotEmpty()) Text("Couldn't verify ${o.unverified.joinToString()} against the cited notes — check the sources.",
                        style = MaterialTheme.typography.bodySmall, color = c.error)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SourceBadge(if (o.source == Source.IN_CLOUD) "IN_CLOUD" else "ON_DEVICE")
                        Spacer(Modifier.width(8.dp))
                        Text(
                            buildString {
                                append("${o.cited.size} of ${o.citations.size} sources cited")
                                if (o.redactedTokens > 0) append(" · names swapped for tokens before the model saw them")
                                o.timings.values.sum().takeIf { it > 0 }?.let { append(" · %.1f s".format(it / 1000.0)) }
                            },
                            style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant,
                        )
                    }
                }
                is AskOutcome.NotFound -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.SearchOff, null, tint = c.onSurfaceVariant); Spacer(Modifier.width(10.dp))
                    Text("I couldn't find that in your notes. Kept only answers from what you've written or said.", style = MaterialTheme.typography.bodyMedium)
                }
                is AskOutcome.Blocked -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Shield, null, tint = c.error); Spacer(Modifier.width(10.dp))
                    Text("Blocked to protect your privacy: ${o.reasons.joinToString("; ")}", style = MaterialTheme.typography.bodyMedium)
                }
                is AskOutcome.Failed -> Text("Couldn't answer right now (${o.message}). Your sources are below.", style = MaterialTheme.typography.bodyMedium)
                is AskOutcome.Found -> Text("Here's what I found on this phone — best match first.", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun SourceRow(c: Citation, onClick: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val f = c.result.fact
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Text("[${c.n}]", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(36.dp))
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = factColor(f?.type ?: "Note", dark), fontWeight = FontWeight.SemiBold)) { append((f?.type ?: "Note").uppercase()) }
                    append("  ·  " + (c.result.date?.toString()?.let(::dayLabel) ?: ""))
                },
                style = MaterialTheme.typography.labelSmall,
            )
            Text(f?.summary ?: "\"${c.result.chunk?.text?.take(160)}…\"", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun TraceSheet(c: Citation, onShowGraph: () -> Unit, onOpenNote: () -> Unit) {
    val r = c.result
    val f = r.fact
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Why this source [${c.n}]", style = MaterialTheme.typography.titleLarge)
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
            Text("“${f?.quote ?: r.chunk?.text?.take(400)}”", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(14.dp))
        }
        Text(listOfNotNull(r.date?.toString()?.let(::dayLabel), f?.type, f?.confidence?.let { "$it confidence" }).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (r.trace.entityPath.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Hub, null, Modifier.size(16.dp)); Spacer(Modifier.width(8.dp))
            Text(r.trace.entityPath.joinToString("  →  "), style = MaterialTheme.typography.bodySmall)
        }
        Text("Found by", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            r.trace.ranks.forEach { (sig, rank) ->
                val label = when (sig) {
                    Fusion.VECTOR -> "meaning #$rank"
                    Fusion.LEXICAL -> "keywords #$rank"
                    Fusion.GRAPH -> if ((r.trace.graphDepth ?: 0) == 0) "memory graph (direct)" else "memory graph (${r.trace.graphDepth} hops)"
                    else -> "$sig #$rank"
                }
                SuggestionChip(onClick = {}, label = { Text(label) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Lock, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(6.dp))
            Text("Searched on this phone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onShowGraph) { Text("Show on graph") }
            TextButton(onClick = onOpenNote) { Text("Open note") }
        }
    }
}

/** Action preview (R12.4): exactly what will change, where it was decided, and Confirm / Undo. */
@Composable
private fun ActionCard(a: AgentOutcome, doneAuditId: Long?, undone: Boolean, onConfirm: (AgentOutcome.Preview) -> Unit,
                       onCancel: () -> Unit, onUndo: (Long) -> Unit, onOpenActions: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Card(colors = CardDefaults.cardColors(containerColor = c.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (a) {
                is AgentOutcome.Preview -> {
                    Text(if (doneAuditId == null) "Kept will do this — check it first" else if (undone) "Undone" else "Done",
                        style = MaterialTheme.typography.labelLarge, color = c.onSecondaryContainer)
                    Text(a.summary, style = MaterialTheme.typography.titleMedium)
                    a.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    a.args.personName?.let { Text("Person: $it", style = MaterialTheme.typography.bodySmall) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SourceBadge(a.source); Spacer(Modifier.width(8.dp))
                        Text("Understood on this phone · checked against your notes", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        when {
                            doneAuditId == null -> {
                                androidx.compose.material3.OutlinedButton(onClick = onCancel) { Text("Cancel") }
                                androidx.compose.material3.Button(onClick = { onConfirm(a) }) { Text("Confirm") }
                            }
                            !undone -> {
                                androidx.compose.material3.OutlinedButton(onClick = { onUndo(doneAuditId) }) { Text("Undo") }
                                TextButton(onClick = onOpenActions) { Text("See to-dos") }
                            }
                        }
                    }
                }
                is AgentOutcome.Clarify -> Text(a.question, style = MaterialTheme.typography.bodyLarge)
                is AgentOutcome.Failed -> Text("Couldn't do that: ${a.reason}", style = MaterialTheme.typography.bodyMedium)
                is AgentOutcome.Navigate -> {}
            }
        }
    }
}

/** Thumbnail for photo notes in search results (R13.5: "find the desk-lamp receipt" returns the photo). */
@Composable
private fun NotePhoto(graph: AppGraph, noteId: Long) {
    val note by androidx.compose.runtime.produceState<app.kept.data.Note?>(null, noteId) { value = graph.db.notes().get(noteId) }
    val n = note ?: return
    if (n.kind == app.kept.data.Note.Kind.PHOTO && n.mediaPath != null) {
        Column(Modifier.padding(start = 36.dp, bottom = 8.dp)) { PhotoView(n.mediaPath, maxHeight = 180.dp, maxSide = 640) }
    }
}


/** A GenUI form was submitted: validate on-device and act (the user already reviewed and confirmed the fields). */
private suspend fun submitForm(graph: AppGraph, f: Map<String, Any?>, ctx: android.content.Context, askNotif: () -> Unit): String {
    fun v(k: String) = f[k]?.toString()?.trim().orEmpty()
    val fmt = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", java.util.Locale.UK)
    return when (v("form")) {
        "reminder" -> {
            val at = java.time.LocalDateTime.parse(v("when"))
            require(v("text").isNotBlank()) { "empty reminder" }
            if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askNotif()
            graph.agent.execute(AgentOutcome.Preview(java.util.UUID.randomUUID().toString(), Tool.ADD_ACTION,
                app.kept.agent.PlanArgs(text = v("text"), dueAt = at.toString()), "Remind me to ${v("text")}", null, "genui"))
            "Reminder set: ${v("text")} — ${at.format(fmt)}"
        }
        "event" -> {
            val at = java.time.LocalDateTime.parse(v("when")).atZone(java.time.ZoneId.systemDefault())
            val i = android.content.Intent(android.content.Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
                .putExtra(android.provider.CalendarContract.Events.TITLE, v("title"))
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, at.toInstant().toEpochMilli())
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, at.plusHours(1).toInstant().toEpochMilli())
                .putExtra(android.provider.CalendarContract.Events.EVENT_LOCATION, v("place"))
                .putExtra(android.provider.CalendarContract.Events.DESCRIPTION, if (v("with").isNotBlank()) "With ${v("with")}" else "")
            ctx.startActivity(i)
            "Opened in your calendar: ${v("title")} — ${at.toLocalDateTime().format(fmt)}"
        }
        "note" -> { graph.notes.addText(v("text"), java.time.LocalDate.now()); "Saved to your notes" }
        "expense" -> {
            val amt = v("amount").toDouble()
            graph.notes.addText("Spent £%.2f on %s.".format(amt, v("what")), java.time.LocalDate.parse(v("date")))
            "Logged £%.2f — %s".format(amt, v("what"))
        }
        else -> error("unknown form")
    }
}
