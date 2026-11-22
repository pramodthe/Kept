package app.kept.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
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

private val TABS = listOf("person" to "People", "place" to "Places", "org" to "Orgs", "project" to "Projects", "health" to "Health", "thing" to "Things")

fun typeColor(type: String, dark: Boolean): Color = when (type) {
    "person" -> if (dark) Color(0xFF9FC9AE) else Color(0xFF3D7A5C)
    "place" -> if (dark) Color(0xFF8FB8DE) else Color(0xFF2F6690)
    "org" -> if (dark) Color(0xFFE0B26A) else Color(0xFF9A6408)
    "project" -> if (dark) Color(0xFFB79BE0) else Color(0xFF6B4BA1)
    "health" -> if (dark) Color(0xFFE38D8D) else Color(0xFFB23A48)
    else -> if (dark) Color(0xFFB0AAA0) else Color(0xFF6A645B)
}

/** Memory browser (R15.1) with a graph mode (R15.3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryScreen(graph: AppGraph, onBack: () -> Unit, onOpenEntity: (Long) -> Unit, highlight: Set<Long> = emptySet()) {
    val stats by graph.db.memory().observeEntityStats().collectAsState(initial = emptyList())
    val edges by graph.db.memory().observeEdges().collectAsState(initial = emptyList())
    var graphMode by remember { mutableStateOf(true) }
    var tab by remember { mutableIntStateOf(0) }
    var pair by remember { mutableStateOf<Pair<EntityStat, EntityStat>?>(null) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Your memory") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
            actions = {
                IconButton(onClick = { graphMode = !graphMode }) {
                    Icon(if (graphMode) Icons.Outlined.ViewList else Icons.Outlined.Hub, if (graphMode) "List" else "Graph")
                }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (graphMode) {
                Text("${stats.size} people, places and things · ${edges.size} connections · built on this phone",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp))
                MemoryGraph(stats, edges, highlight, onNode = onOpenEntity, onEdge = { a, b -> pair = a to b })
            } else {
                PrimaryTabRow(selectedTabIndex = tab) {
                    TABS.forEachIndexed { i, (_, label) -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) }) }
                }
                val type = TABS[tab].first
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val list = stats.filter { it.type == type }
                    if (list.isEmpty()) item { Text("Nothing here yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(list, key = { it.id }) { e -> EntityRow(e) { onOpenEntity(e.id) } }
                }
            }
        }
    }
    pair?.let { (a, b) ->
        val facts by produceState(emptyList<FactSource>(), a.id, b.id) { value = graph.db.memory().factsForPair(a.id, b.id) }
        ModalBottomSheet(onDismissRequest = { pair = null }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${a.name} ↔ ${b.name}", style = MaterialTheme.typography.titleLarge)
                facts.forEach { FactLine(it) }
            }
        }
    }
}

@Composable
private fun EntityRow(e: EntityStat, onClick: () -> Unit) {
    val dark = isSystemInDarkTheme()
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp)) { Canvas(Modifier.fillMaxSize()) { drawCircle(typeColor(e.type, dark)) } }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.name, style = MaterialTheme.typography.titleMedium)
                relationshipOf(e.attributesJson)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${e.facts} memories", style = MaterialTheme.typography.labelMedium)
                Text("last ${dayLabel(e.lastSeen)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

fun relationshipOf(json: String) = Regex("\"relationship\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.get(1)

@Composable
private fun MemoryGraph(stats: List<EntityStat>, edges: List<EntityEdge>, highlight: Set<Long>, onNode: (Long) -> Unit, onEdge: (EntityStat, EntityStat) -> Unit) {
    val dark = isSystemInDarkTheme()
    // Graph mode shows connected entities only; isolated ones remain in the list view.
    val connected = remember(stats, edges) { edges.flatMap { listOf(it.a, it.b) }.toSet() }
    val shown = remember(stats, connected) { stats.filter { it.id in connected } }
    val byId = remember(shown) { shown.associateBy { it.id } }
    val positions by produceState<Map<Long, GraphLayout.Pos>?>(null, shown, edges) {
        value = withContext(Dispatchers.Default) {
            GraphLayout.layout(shown.map { it.id }, edges.filter { it.a in byId && it.b in byId }.map { Triple(it.a, it.b, it.weight) })
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val measurer = rememberTextMeasurer()
    val c = MaterialTheme.colorScheme
    val pos = positions ?: return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

    Canvas(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTransformGestures { _, pan, zoom, _ -> scale = (scale * zoom).coerceIn(0.5f, 4f); offset += pan } }
            .pointerInput(pos, scale, offset) {
                detectTapGestures { tap ->
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    fun screen(p: GraphLayout.Pos) = Offset(w / 2 + p.x * w * 0.42f * scale + offset.x, h / 2 + p.y * h * 0.42f * scale + offset.y)
                    val node = pos.entries.minByOrNull { (screen(it.value) - tap).getDistance() }
                    if (node != null && (screen(node.value) - tap).getDistance() < 70f) { onNode(node.key); return@detectTapGestures }
                    // Edge tap: distance from point to segment.
                    edges.filter { it.a in pos && it.b in pos }.minByOrNull { segDist(tap, screen(pos.getValue(it.a)), screen(pos.getValue(it.b))) }
                        ?.takeIf { segDist(tap, screen(pos.getValue(it.a)), screen(pos.getValue(it.b))) < 24f }
                        ?.let { onEdge(byId.getValue(it.a), byId.getValue(it.b)) }
                }
            },
    ) {
        val w = size.width; val h = size.height
        fun screen(p: GraphLayout.Pos) = Offset(w / 2 + p.x * w * 0.42f * scale + offset.x, h / 2 + p.y * h * 0.42f * scale + offset.y)
        val anyHighlight = highlight.isNotEmpty()
        edges.forEach { e ->
            val a = pos[e.a] ?: return@forEach; val b = pos[e.b] ?: return@forEach
            val hot = anyHighlight && e.a in highlight && e.b in highlight
            drawLine(if (hot) c.primary else c.outline.copy(alpha = if (anyHighlight) 0.15f else 0.45f), screen(a), screen(b),
                strokeWidth = (1.5f + e.weight).coerceAtMost(6f) * if (hot) 2f else 1f)
        }
        shown.forEach { s ->
            val p = pos[s.id] ?: return@forEach
            val r = (10f + 5f * sqrt(s.facts.toFloat())) * scale.coerceAtMost(1.6f)
            val dim = anyHighlight && s.id !in highlight
            val col = typeColor(s.type, dark).copy(alpha = if (dim) 0.3f else 1f)
            drawCircle(col, r, screen(p))
            if (s.id in highlight) drawCircle(c.primary, r + 6f, screen(p), style = Stroke(4f))
            if (s.facts >= 2 || scale > 1.6f || s.id in highlight) label(measurer, s.name, screen(p) + Offset(r + 6f, -18f), c.onSurface.copy(alpha = if (dim) 0.35f else 1f))
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.label(m: TextMeasurer, text: String, at: Offset, color: Color) {
    drawText(m, text, at, style = TextStyle(color = color, fontSize = 13.sp), softWrap = false, maxLines = 1)
}

private fun segDist(p: Offset, a: Offset, b: Offset): Float {
    val ab = b - a; val len2 = ab.x * ab.x + ab.y * ab.y
    if (len2 == 0f) return (p - a).getDistance()
    val t = (((p.x - a.x) * ab.x + (p.y - a.y) * ab.y) / len2).coerceIn(0f, 1f)
    return hypot(p.x - (a.x + t * ab.x), p.y - (a.y + t * ab.y))
}

@Composable
fun FactLine(f: FactSource, onClick: (() -> Unit)? = null) {
    val dark = isSystemInDarkTheme()
    Column(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 6.dp)) {
        Text("${f.type.uppercase()} · ${dayLabel(f.factDate ?: f.noteDate)}", style = MaterialTheme.typography.labelSmall, color = factColor(f.type, dark))
        Text(f.summary, style = MaterialTheme.typography.bodyMedium)
        Text("“${f.quote}”", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Entity page (R15.2): first/last mention, facts timeline, related entities, source notes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntityScreen(graph: AppGraph, entityId: Long, onBack: () -> Unit, onOpenNote: (Long) -> Unit, onOpenEntity: (Long) -> Unit) {
    val dark = isSystemInDarkTheme()
    val entity by produceState<app.kept.data.GraphEntity?>(null, entityId) { value = graph.db.memory().entity(entityId) }
    val facts by produceState(emptyList<FactSource>(), entityId) { value = graph.db.memory().factsForEntity(entityId) }
    val aliases by produceState(emptyList<String>(), entityId) { value = graph.db.memory().aliases(entityId) }
    val stats by graph.db.memory().observeEntityStats().collectAsState(initial = emptyList())
    val edges by graph.db.memory().observeEdges().collectAsState(initial = emptyList())
    val related = edges.filter { it.a == entityId || it.b == entityId }.sortedByDescending { it.weight }
        .mapNotNull { e -> stats.firstOrNull { it.id == (if (e.a == entityId) e.b else e.a) } }
    val e = entity ?: return

    Scaffold(topBar = {
        TopAppBar(title = { Text(e.canonicalName) }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } })
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(listOfNotNull(e.type.replaceFirstChar { it.uppercase() }, relationshipOf(e.attributesJson)).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge, color = typeColor(e.type, dark))
                Text("First mentioned ${dayLabel(e.firstSeen)} · last ${dayLabel(e.lastSeen)} · ${facts.size} memories",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (aliases.size > 1) Text("Also called: ${aliases.filter { it != e.canonicalName }.joinToString()}", style = MaterialTheme.typography.bodySmall)
            }
            if (related.isNotEmpty()) item {
                Text("Connected to", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    related.take(10).forEach { r -> SuggestionChip(onClick = { onOpenEntity(r.id) }, label = { Text(r.name) }) }
                }
            }
            item { Text("Timeline", style = MaterialTheme.typography.titleSmall) }
            items(facts, key = { it.id }) { f -> FactLine(f) { onOpenNote(f.noteId) } }
            item { TextButton(onClick = onBack) { Text("Back to graph") } }
        }
    }
}
