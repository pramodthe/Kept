package app.kept.ui

import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.Slider
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kept.AppGraph
import app.kept.data.EntityEdge
import app.kept.data.EntityStat
import app.kept.data.FactSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.sqrt

private val TABS = listOf("person" to "People", "place" to "Places", "org" to "Organisations", "project" to "Projects", "health" to "Health", "thing" to "Things")

/** Node label per entity class, as the graph database names it. */
/** Places, organisations and things get an icon; only people get initials. */
fun entityIcon(type: String): androidx.compose.ui.graphics.vector.ImageVector = when (type) {
    "place" -> Icons.Outlined.Place; "org" -> Icons.Outlined.Business; "project" -> Icons.Outlined.Work
    "health" -> Icons.Outlined.FavoriteBorder; "person" -> Icons.Outlined.Person; else -> Icons.Outlined.Category
}

fun labelOf(type: String) = when (type) {
    "person" -> "Person"; "place" -> "Place"; "org" -> "Organisation"; "project" -> "Project"; "health" -> "Health"; else -> "Thing"
}

/** Neo4j-browser palette: one colour per node label. */
fun typeColor(type: String, @Suppress("UNUSED_PARAMETER") dark: Boolean = false): Color = when (type) {
    "person" -> Color(0xFF4C8EDA)
    "place" -> Color(0xFF57C7E3)
    "org" -> Color(0xFFF79767)
    "project" -> Color(0xFFC990C0)
    "health" -> Color(0xFFF16667)
    else -> Color(0xFF8DCC93)
}
private fun Color.darker() = Color(red * 0.78f, green * 0.78f, blue * 0.78f, alpha)

/** What one run of a query gave: a graph to draw, or rows of values, or the error it failed with. */
private data class QueryOutcome(val view: MemoryMap.View?, val rows: Int, val values: List<String>, val error: String?, val changed: Boolean = false)

/** Memory: a graph browser over long-term memory (a Cypher query and the graph it returns), or a list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryScreen(graph: AppGraph, onBack: () -> Unit, onOpenEntity: (Long) -> Unit, highlight: Set<Long> = emptySet(), onOpenNote: (Long) -> Unit = {}) {
    val t = LocalTokens.current
    val stats by graph.db.memory().observeEntityStats().collectAsState(initial = null)
    val relations by graph.db.graph().observeRelations().collectAsState(initial = null)
    var graphMode by remember { mutableStateOf(true) }
    var tab by remember { mutableIntStateOf(0) }
    var relSheet by remember { mutableStateOf<app.kept.data.Relation?>(null) }
    var onScreen by remember { mutableStateOf(0 to 0) }
    var hiddenKinds by remember { mutableStateOf(emptySet<String>()) }
    var labelCounts by remember { mutableStateOf(emptyList<Triple<String, Color, Int>>()) }
    var relCounts by remember { mutableStateOf(emptyList<Pair<String, Int>>()) }
    val people = remember(stats) { stats.orEmpty().filter { it.type == "person" }.sortedByDescending { it.facts }.take(6) }

    Column(Modifier.fillMaxSize().pageWash(t, Fur.memory).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Memory", style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
                // The same count in both views (everything Kept knows); the map says how much of it is on screen.
                val total = stats.orEmpty().size
                Text(if (graphMode) "${onScreen.first} nodes · ${onScreen.second} ${if (onScreen.second == 1) "relationship" else "relationships"}"
                    else "$total people, places and things",
                    style = MaterialTheme.typography.bodyMedium, color = t.muted)
            }
            RoundButton(if (graphMode) Icons.Outlined.ViewList else Icons.Outlined.Hub, if (graphMode) "Show as a list" else "Show as a map") { graphMode = !graphMode }
        }
        if (graphMode) {
            // A small graph browser over memory: a Cypher query, and the nodes and relationships it returns, as stored.
            var draft by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(MemoryQueries.presets.first().second) }
            var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(MemoryQueries.presets.first().second) }
            var runs by remember { mutableIntStateOf(0) }
            val scope = rememberCoroutineScope()
            val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
            // A query that changes memory runs only after the user confirms it below; [confirmed] holds that one query.
            var confirmed by remember { mutableStateOf<String?>(null) }
            var asking by remember { mutableStateOf<String?>(null) }   // the write clause being asked about, e.g. "DELETE"
            val outcome by produceState<QueryOutcome?>(null, query, runs) {
                value = null
                value = try {
                    val writes = app.kept.memory.MemoryQuery.writeClause(query) != null
                    val r = app.kept.memory.MemoryQuery.run(graph.memory, query, allowWrites = writes && confirmed == query)
                    if (writes) confirmed = null   // one confirmation runs the query once
                    QueryOutcome(MemoryMap.of(r), r.rows, r.values, null, changed = writes)
                } catch (e: Exception) { QueryOutcome(null, 0, emptyList(), e.message ?: e.javaClass.simpleName) }
            }
            fun run(text: String) { asking = null; draft = text; query = text; runs++; hiddenKinds = emptySet(); keyboard?.hide() }
            /** Run from the box: a query that would change memory is asked about first. */
            fun runTyped() {
                val clause = app.kept.memory.MemoryQuery.writeClause(draft)
                if (clause == null) run(draft) else { asking = clause; keyboard?.hide() }
            }

            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.text.BasicTextField(
                    value = draft, onValueChange = { draft = it }, maxLines = 5,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, color = t.text),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(t.text),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false,
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None, keyboardType = androidx.compose.ui.text.input.KeyboardType.Ascii),
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(t.card).padding(horizontal = 14.dp, vertical = 12.dp)
                        .semantics { contentDescription = "Cypher query" },
                )
                Spacer(Modifier.width(8.dp))
                Text("Run", style = MaterialTheme.typography.labelLarge, color = t.inkLabel,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(t.ink).clickable(role = Role.Button) { runTyped() }.padding(horizontal = 18.dp, vertical = 12.dp))
            }
            asking?.let { clause ->
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp).clip(RoundedCornerShape(16.dp)).background(t.dangerBg)
                    .padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This query changes memory ($clause). It happens at once and can't be undone. Kept's notes are not touched, but facts you change here may lose their evidence or history.",
                        style = MaterialTheme.typography.bodySmall, color = t.danger)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Run it", style = MaterialTheme.typography.labelLarge, color = Color.White,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(t.danger).clickable(role = Role.Button) { confirmed = draft; run(draft) }.padding(horizontal = 16.dp, vertical = 10.dp))
                        Text("Cancel", style = MaterialTheme.typography.labelLarge, color = t.text,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(t.card).clickable(role = Role.Button) { asking = null }.padding(horizontal = 16.dp, vertical = 10.dp))
                    }
                }
            }
            // Ready-made queries, to start from.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MemoryQueries.presets.forEach { (name, text) -> StartChip(name, query == text) { run(text) } }
            }
            // Results overview: node labels and relationship types with counts. Tap a label to hide or show it.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                labelCounts.forEach { (label, color, n) ->
                    val off = label in hiddenKinds
                    Text("$label ($n)", style = MaterialTheme.typography.labelMedium, color = if (off) t.muted else Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (off) t.fill2 else color)
                            .clickable(role = Role.Switch, onClickLabel = if (off) "Show $label" else "Hide $label") { hiddenKinds = if (off) hiddenKinds - label else hiddenKinds + label }
                            .padding(horizontal = 10.dp, vertical = 5.dp))
                }
                relCounts.forEach { (label, n) ->
                    Text("$label ($n)", style = MaterialTheme.typography.labelMedium, color = t.text, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(t.fill2).padding(horizontal = 8.dp, vertical = 5.dp))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp).softCard(t)) {
                val o = outcome
                val view = o?.view
                // A result with no graph (values, nothing, or an error) clears the overview of the one before.
                androidx.compose.runtime.LaunchedEffect(o) { if (o != null && (o.view == null || o.view.nodes.isEmpty())) { labelCounts = emptyList(); relCounts = emptyList(); onScreen = 0 to 0 } }
                when {
                    o == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    o.error != null -> Text(o.error, color = t.danger, style = MaterialTheme.typography.bodyMedium,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, modifier = Modifier.align(Alignment.TopStart).padding(18.dp))
                    view == null || view.nodes.isEmpty() -> Column(Modifier.align(Alignment.TopStart).padding(18.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        // A query that returns values, not a graph: show the rows.
                        Text(if (o.changed && o.rows == 0) "Done. Memory was changed; the query returned nothing to draw." else if (o.rows == 0) "The query returned nothing." else "${o.rows} ${if (o.rows == 1) "row" else "rows"}, no nodes to draw.",
                            style = MaterialTheme.typography.bodyMedium, color = t.muted)
                        o.values.forEach { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
                    }
                    else -> GraphExplorer(view, hiddenKinds,
                        neighbours = { id -> MemoryMap.of(app.kept.memory.MemoryQuery.run(graph.memory, MemoryQueries.NEIGHBOURS, mapOf("id" to id))) },
                        onOpenMessage = { messageId -> scope.launch { graph.memoryIndex.byIds(listOf(messageId)).firstOrNull()?.noteId?.let(onOpenNote) } },
                        onSummary = { ex ->
                            labelCounts = ex.nodes.values.groupBy { it.label }.map { (l, ns) -> Triple(l, ns.first().color, ns.size) }.sortedByDescending { it.third }
                            relCounts = ex.edges.values.groupingBy { it.label }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }
                            onScreen = ex.nodes.size to ex.edges.size
                        })
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TABS.forEachIndexed { i, (type, label) ->
                    val n = stats.orEmpty().count { it.type == type }
                    Text("$label $n", style = MaterialTheme.typography.labelLarge, color = if (tab == i) t.inkLabel else t.text,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (tab == i) t.ink else t.card).clickable(role = Role.Button) { tab = i }
                            .padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }
            val type = TABS[tab].first
            // One quiet list, most mentioned first.
            LazyColumn(contentPadding = PaddingValues(20.dp)) {
                val list = stats.orEmpty().filter { it.type == type }.sortedByDescending { it.facts }
                if (list.isEmpty()) item { Text("Nothing here yet.", color = t.muted) }
                else item {
                    Column(Modifier.fillMaxWidth().flatCard(t).padding(vertical = 4.dp)) {
                        list.forEachIndexed { i, e ->
                            EntityRow(e) { onOpenEntity(e.id) }
                            if (i < list.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 72.dp).height(1.dp).background(t.line))
                        }
                    }
                }
            }
        }
    }
    relSheet?.let { r ->
        val scope = rememberCoroutineScope()
        val names by produceState("" to "", r) { value = (graph.db.memory().entity(r.subjectId)?.canonicalName ?: "?") to (graph.db.memory().entity(r.objectId)?.canonicalName ?: "?") }
        ModalBottomSheet(onDismissRequest = { relSheet = null }, containerColor = t.card) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill(relationLabel(r), relationColor(r.predicate).copy(alpha = 0.15f), relationColor(r.predicate).darker())
                Text(app.kept.retrieval.ContextPacket.sentence(names.first, r.predicate, r.qualifier, names.second), style = MaterialTheme.typography.headlineSmall)
                Text(r.quote, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(t.highlight).padding(12.dp))
                Text(buildString {
                    append("Since ${dayLabel(r.validFrom)}"); r.validTo?.let { append(", until ${dayLabel(it)}") }
                    append(". ${when (r.source) { "rule" -> "Found by a rule"; "user" -> "Added by you"; else -> "Found by Gemini Nano, checked on this phone" }}.")
                }, style = MaterialTheme.typography.bodySmall, color = t.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Open ${names.first}", style = MaterialTheme.typography.labelLarge, color = t.inkLabel,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(t.ink).clickable(role = Role.Button) { onOpenEntity(r.subjectId); relSheet = null }.padding(horizontal = 18.dp, vertical = 10.dp))
                    Text("Remove, this is wrong", style = MaterialTheme.typography.labelLarge, color = t.danger,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(t.dangerBg).clickable(role = Role.Button) {
                            scope.launch { graph.db.graph().rejectRelation(r.id); graph.syncGraph(r.noteId) }; relSheet = null
                        }.padding(horizontal = 18.dp, vertical = 10.dp))
                }
            }
        }
    }
}

@Composable
private fun StartChip(label: String, selected: Boolean, dot: Color? = null, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.clip(RoundedCornerShape(50)).background(if (selected) t.ink else t.card).clickable(role = Role.Button, onClick = onClick)
        .padding(start = if (dot != null) 6.dp else 14.dp, end = 14.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) { Box(Modifier.size(18.dp).clip(CircleShape).background(dot), contentAlignment = Alignment.Center) {
            Text(app.kept.genui.PersonText.initial(label), style = MaterialTheme.typography.labelSmall, color = Color.White) }; Spacer(Modifier.width(6.dp)) }
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) t.inkLabel else t.text)
    }
}

/** A thin month scrubber: drag or tap anywhere on the track. */
@Composable
private fun Scrubber(value: Float, count: Int, modifier: Modifier, onChange: (Float) -> Unit) {
    val t = LocalTokens.current
    var width by remember { mutableIntStateOf(1) }
    fun at(x: Float) = ((x / width).coerceIn(0f, 1f) * (count - 1)).let { kotlin.math.round(it) }
    Box(modifier.height(32.dp).onSizeChanged { width = it.width.coerceAtLeast(1) }
        .pointerInput(count) { detectTapGestures { onChange(at(it.x)) } }
        .pointerInput(count) { detectHorizontalDragGestures { ch, _ -> onChange(at(ch.position.x)) } },
        contentAlignment = Alignment.CenterStart) {
        val frac = if (count > 1) value / (count - 1) else 1f
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(t.fill2))
        Box(Modifier.fillMaxWidth(frac).height(4.dp).clip(RoundedCornerShape(50)).background(t.link))
        Box(Modifier.fillMaxWidth(frac.coerceAtLeast(0.0001f)), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.size(20.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(Color.White).border(5.dp, t.link, CircleShape))
        }
    }
}

@Composable
private fun EntityRow(e: EntityStat, onClick: () -> Unit) {
    val t = LocalTokens.current
    val rel = relationshipOf(e.attributesJson)?.takeIf { !it.equals(e.name, ignoreCase = true) }
    val last = runCatching { java.time.LocalDate.parse(e.lastSeen.take(10)).format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.UK)) }.getOrDefault("")
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(typeColor(e.type)), contentAlignment = Alignment.Center) {
            if (e.type == "person") Text(app.kept.genui.PersonText.initial(e.name), style = MaterialTheme.typography.titleMedium, color = Color.White)
            else Icon(entityIcon(e.type), null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, style = MaterialTheme.typography.titleSmall)
            Text(listOfNotNull(rel?.replaceFirstChar { it.uppercase() }, "${e.facts} ${if (e.facts == 1) "memory" else "memories"}").joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Text(last, style = MaterialTheme.typography.labelSmall, color = t.faint)
    }
}

/** A person's relationship to the user ("friend", "aunt"), or null when what's stored isn't one (a sentence, the name). */
fun relationshipOf(json: String) = Regex("\"relationship\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.get(1)
    ?.takeIf { it.trim().split(Regex("\\s+")).size <= 3 }

/** Colour by family of relationship: family warm, partner pink, friends green, work blue, places and things gold. */
fun relationColor(predicate: String): Color = when (predicate) {
    "family_of" -> Color(0xFFD08C7A)
    "partner_of", "ex_partner_of" -> Color(0xFFB48CC4)
    "friend_of" -> Color(0xFF7FA88F)
    "colleague_of", "manages", "works_at", "client_of" -> Color(0xFF8E9AD6)
    else -> Color(0xFFC9A26B)
}

/** Edge label read along the arrow: "sister of", "friends", "works at", "manages". */
/** One noun per edge, the same way for every kind: "aunt", "mother", "friend", "colleague" (the arrow gives the direction). */
fun relationLabel(r: app.kept.data.Relation): String = when (r.predicate) {
    "family_of" -> app.kept.extract.RelationRules.normalizeQualifier(r.qualifier) ?: "family"
    "friend_of" -> "friend"; "colleague_of" -> "colleague"; "partner_of" -> "partner"; "ex_partner_of" -> "ex"
    else -> r.predicate.removeSuffix("_of").replace('_', ' ')
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.label(m: TextMeasurer, text: String, at: Offset, color: Color) {
    drawText(m, text, at, style = TextStyle(color = color, fontSize = 13.sp), softWrap = false, maxLines = 1)
}

internal fun segDist(p: Offset, a: Offset, b: Offset): Float {
    val ab = b - a; val len2 = ab.x * ab.x + ab.y * ab.y
    if (len2 == 0f) return (p - a).getDistance()
    val t = (((p.x - a.x) * ab.x + (p.y - a.y) * ab.y) / len2).coerceIn(0f, 1f)
    return hypot(p.x - (a.x + t * ab.x), p.y - (a.y + t * ab.y))
}

@Composable
fun FactLine(f: FactSource, about: String? = null, onClick: (() -> Unit)? = null) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(role = Role.Button, onClick = onClick) else it }.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        // Worded as on their card in Ask: the date, then the memory without the person's own name or a full stop.
        Text(dayLabel(f.factDate ?: f.noteDate), style = MaterialTheme.typography.labelMedium, color = t.muted)
        val summary = app.kept.extract.FactText.display(f.summary).let { s -> about?.let { app.kept.genui.PersonText.tidy(s, it) } ?: s }
        Text(summary, style = MaterialTheme.typography.bodyLarge)
        // The words from the note, only when they add something the summary doesn't already say.
        if (!app.kept.extract.FactText.quoteAddsNothing(f.summary, f.quote)) Text("“${f.quote.trim()}”", style = MaterialTheme.typography.bodySmall, color = t.muted,
            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
private fun PageSection(title: String, content: @Composable () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().flatCard(t).padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
        content()
    }
}

/** Entity page (R15.2): who or what it is, typed relationships, what changed, who it comes up with, and the timeline. */
@Composable
fun EntityScreen(graph: AppGraph, entityId: Long, onBack: () -> Unit, onOpenNote: (Long) -> Unit, onOpenEntity: (Long) -> Unit) {
    val t = LocalTokens.current
    val entity by produceState<app.kept.data.GraphEntity?>(null, entityId) { value = graph.db.memory().entity(entityId) }
    val facts by produceState(emptyList<FactSource>(), entityId) { value = graph.db.memory().factsForEntity(entityId).filterNot { app.kept.extract.FactText.isEmpty(it.summary) } }
    val aliases by produceState(emptyList<String>(), entityId) { value = graph.db.memory().aliases(entityId) }
    val stats by graph.db.memory().observeEntityStats().collectAsState(initial = emptyList())
    val edges by graph.db.memory().observeEdges().collectAsState(initial = emptyList())
    val related = edges.filter { it.a == entityId || it.b == entityId }.sortedByDescending { it.weight }
        .mapNotNull { e -> stats.firstOrNull { it.id == (if (e.a == entityId) e.b else e.a) } }
    val rels by produceState(emptyList<app.kept.graph.Relation>(), entityId) { value = runCatching { graph.contextGraph.relations(entityId) }.getOrDefault(emptyList()) }
    val changes by produceState(emptyList<Pair<FactSource, FactSource>>(), facts) {
        val ids = facts.map { it.id }.toSet()
        value = graph.db.graph().supersedePairs().filter { it.olderId in ids || it.newerId in ids }.mapNotNull { p ->
            val o = graph.db.retrieval().facts(listOf(p.olderId)).firstOrNull(); val n = graph.db.retrieval().facts(listOf(p.newerId)).firstOrNull()
            if (o != null && n != null) o to n else null
        }
    }
    val e = entity ?: return
    val short = { d: String -> runCatching { java.time.LocalDate.parse(d.take(10)).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.UK)) }.getOrDefault(d) }

    LazyColumn(Modifier.fillMaxSize().pageWash(t, listOf(typeColor(e.type), Fur.violet)).statusBarsPadding().navigationBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) { RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack) }
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(88.dp).clip(CircleShape).background(typeColor(e.type)), contentAlignment = Alignment.Center) {
                    if (e.type == "person") Text(app.kept.genui.PersonText.initial(e.canonicalName), style = MaterialTheme.typography.displaySmall, color = Color.White)
                    else Icon(entityIcon(e.type), null, tint = Color.White, modifier = Modifier.size(40.dp))
                }
                Text(e.canonicalName, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp))
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // A person's disc already says "person"; their role says more ("Doctor").
                    if (e.type != "person") Pill(labelOf(e.type), typeColor(e.type).copy(alpha = 0.15f), typeColor(e.type).darker())
                    relationshipOf(e.attributesJson)?.let { Pill(it.replaceFirstChar { c -> c.uppercase() }, t.card, t.text) }
                }
                if (aliases.size > 1) Text("Also called ${aliases.filter { it != e.canonicalName }.joinToString()}", style = MaterialTheme.typography.bodySmall,
                    color = t.muted, modifier = Modifier.padding(top = 6.dp))
            }
            // One plain line instead of count tiles: how long they've been in your notes (not when you met them).
            app.kept.genui.PersonText.line(facts.map { it.noteId }.distinct().size, runCatching { java.time.LocalDate.parse(e.firstSeen.take(10)) }.getOrNull())?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = t.muted, modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        val current = rels.filter { it.validTo == null }; val ended = rels.filter { it.validTo != null }
        if (current.isNotEmpty()) item {
            PageSection("Relationships") {
                current.forEach { r ->
                    val (s, o) = if (r.outgoing) e.canonicalName to r.other else r.other to e.canonicalName
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { onOpenEntity(r.otherId) }.padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                        Box(Modifier.padding(top = 2.dp).size(36.dp).clip(CircleShape).background(relationColor(r.predicate).copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                            Text(r.other.take(1).uppercase(), style = MaterialTheme.typography.titleSmall, color = relationColor(r.predicate).darker())
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.kept.retrieval.ContextPacket.sentence(s, r.predicate, r.qualifier, o), style = MaterialTheme.typography.bodyLarge)
                            r.quote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                        }
                        Icon(Icons.Outlined.ChevronRight, null, tint = t.faint, modifier = Modifier.padding(top = 8.dp).size(18.dp))
                    }
                }
            }
        }
        if (changes.isNotEmpty() || ended.isNotEmpty()) item {
            PageSection("What changed") {
                changes.groupBy { it.second.id }.values.forEach { chain ->
                    val n = chain.first().second
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { onOpenNote(n.noteId) }.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        chain.map { it.first }.sortedBy { it.factDate ?: it.noteDate }.forEach { o ->
                            Row(verticalAlignment = Alignment.Top) {
                                Box(Modifier.padding(top = 6.dp).size(10.dp).clip(CircleShape).background(t.fill2))
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(dayLabel(o.factDate ?: o.noteDate), style = MaterialTheme.typography.labelMedium, color = t.faint)
                                    Text(o.summary, style = MaterialTheme.typography.bodyMedium, color = t.muted, textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.Top) {
                            Box(Modifier.padding(top = 6.dp).size(10.dp).clip(CircleShape).background(t.link))
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("${dayLabel(n.factDate ?: n.noteDate)}, true now", style = MaterialTheme.typography.labelMedium, color = t.link)
                                Text(n.summary, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                ended.forEach { r ->
                    Text("${app.kept.retrieval.ContextPacket.sentence(if (r.outgoing) e.canonicalName else r.other, r.predicate, r.qualifier, if (r.outgoing) r.other else e.canonicalName)}, until ${dayLabel(r.validTo.toString())}",
                        style = MaterialTheme.typography.bodyMedium, color = t.muted)
                }
            }
        }
        if (related.isNotEmpty()) item {
            PageSection("Comes up with") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    related.take(10).forEach { r ->
                        Row(Modifier.clip(RoundedCornerShape(50)).background(t.fill).clickable(role = Role.Button) { onOpenEntity(r.id) }.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(24.dp).clip(CircleShape).background(typeColor(r.type)), contentAlignment = Alignment.Center) {
                                if (r.type == "person") Text(app.kept.genui.PersonText.initial(r.name), style = MaterialTheme.typography.labelSmall, color = Color.White)
                                else Icon(entityIcon(r.type), null, tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(r.name, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        if (facts.isNotEmpty()) item {
            PageSection("Timeline") { facts.forEach { f -> FactLine(f, e.canonicalName) { onOpenNote(f.noteId) } } }
        }
    }
}
