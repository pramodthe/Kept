package app.kept.ui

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
fun labelOf(type: String) = when (type) {
    "person" -> "Person"; "place" -> "Place"; "org" -> "Organization"; "project" -> "Project"; "health" -> "HealthItem"; else -> "Thing"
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

/** Memory: the context graph as a Neo4j-style browser (legend with counts, captioned nodes, typed edges, inspector), or a list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryScreen(graph: AppGraph, onBack: () -> Unit, onOpenEntity: (Long) -> Unit, highlight: Set<Long> = emptySet()) {
    val t = LocalTokens.current
    val stats by graph.db.memory().observeEntityStats().collectAsState(initial = emptyList())
    val edges by graph.db.memory().observeEdges().collectAsState(initial = emptyList())
    val relations by graph.db.graph().observeRelations().collectAsState(initial = emptyList())
    var graphMode by remember { mutableStateOf(true) }
    var tab by remember { mutableIntStateOf(0) }
    var pair by remember { mutableStateOf<Pair<EntityStat, EntityStat>?>(null) }
    var relSheet by remember { mutableStateOf<app.kept.data.Relation?>(null) }
    var showMentions by remember { mutableStateOf(true) }
    var hiddenLabels by remember { mutableStateOf(emptySet<String>()) }
    var hiddenTypes by remember { mutableStateOf(emptySet<String>()) }
    var selected by remember { mutableStateOf<Long?>(highlight.singleOrNull()) }
    val extra by produceState(emptyList<EntityStat>(), relations, stats) {
        val have = stats.map { it.id }.toSet()
        value = relations.flatMap { listOf(it.subjectId, it.objectId) }.distinct().filter { it !in have }.mapNotNull { id ->
            graph.db.memory().entity(id)?.let { e -> EntityStat(e.id, e.canonicalName, e.type, e.attributesJson, e.firstSeen, e.lastSeen, 0) }
        }
    }
    val months = remember(stats) {
        val first = stats.minOfOrNull { it.firstSeen.take(7) } ?: java.time.LocalDate.now().toString().take(7)
        val start = java.time.YearMonth.parse(first); val now = java.time.YearMonth.now()
        generateSequence(start) { it.plusMonths(1) }.takeWhile { !it.isAfter(now) }.toList()
    }
    var monthIdx by remember(months) { mutableFloatStateOf((months.size - 1).coerceAtLeast(0).toFloat()) }
    val asOf = months.getOrNull(monthIdx.toInt())?.atEndOfMonth()?.toString() ?: "9999-12-31"
    val isNow = monthIdx.toInt() >= months.size - 1

    val all = (stats + extra).filter { it.firstSeen.take(10) <= asOf }
    val relsAsOf = relations.filter { (it.validFrom ?: "").take(10) <= asOf && (it.validTo == null || it.validTo!!.take(10) > asOf) }
    val nodes = all.filter { labelOf(it.type) !in hiddenLabels }
    val rels = relsAsOf.filter { relationLabel(it) !in hiddenTypes }
    val byId = (stats + extra).associateBy { it.id }

    Column(Modifier.fillMaxSize().background(t.canvas).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Memory", style = MaterialTheme.typography.displaySmall)
                Text("${all.size} nodes, ${relsAsOf.distinctBy { Triple(it.subjectId, it.predicate, it.objectId) }.size} relationships, on this phone",
                    style = MaterialTheme.typography.bodyMedium, color = t.muted)
            }
            RoundButton(if (graphMode) Icons.Outlined.ViewList else Icons.Outlined.Hub, if (graphMode) "Show as a list" else "Show as a graph") { graphMode = !graphMode }
        }
        if (graphMode) {
            // Overview, as in the Neo4j browser: node labels and relationship types with counts. Tap to hide or show.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                all.groupingBy { it.type }.eachCount().entries.sortedByDescending { it.value }.forEach { (type, n) ->
                    val label = labelOf(type); val off = label in hiddenLabels
                    Row(Modifier.clip(RoundedCornerShape(50)).background(if (off) t.fill2 else typeColor(type)).clickable {
                        hiddenLabels = if (off) hiddenLabels - label else hiddenLabels + label
                    }.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("$label ($n)", style = MaterialTheme.typography.labelMedium, color = if (off) t.muted else Color.White)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                relsAsOf.distinctBy { listOf(minOf(it.subjectId, it.objectId), it.predicate, maxOf(it.subjectId, it.objectId)) }.groupingBy { relationLabel(it) }.eachCount().entries.sortedByDescending { it.value }.forEach { (type, n) ->
                    val off = type in hiddenTypes
                    Text("$type ($n)", style = MaterialTheme.typography.labelMedium, color = if (off) t.faint else t.text,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(t.card).border(1.dp, if (off) t.line else t.fill2, RoundedCornerShape(50))
                            .clickable { hiddenTypes = if (off) hiddenTypes - type else hiddenTypes + type }.padding(horizontal = 12.dp, vertical = 7.dp))
                }
                Text("Mentioned together", style = MaterialTheme.typography.labelMedium, color = if (showMentions) t.inkLabel else t.text,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (showMentions) t.ink else t.card)
                        .clickable { showMentions = !showMentions }.padding(horizontal = 12.dp, vertical = 7.dp))
            }
            if (months.size > 1) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (isNow) "Now" else months[monthIdx.toInt()].format(java.time.format.DateTimeFormatter.ofPattern("MMM yyyy", java.util.Locale.UK)),
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(78.dp))
                Scrubber(monthIdx, months.size, Modifier.weight(1f)) { monthIdx = it }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp).softCard(t)) {
                MemoryGraph(nodes, if (showMentions) edges else emptyList(), rels, highlight, selected,
                    onNode = { selected = if (selected == it) null else it }, onBackground = { selected = null },
                    onEdge = { a, b -> pair = a to b }, onRelation = { relSheet = it })
                selected?.let { id -> byId[id] }?.let { e ->
                    Inspector(graph, e, relsAsOf, byId, Modifier.align(Alignment.BottomCenter).padding(10.dp),
                        onOpen = { onOpenEntity(e.id) }, onClose = { selected = null }, onRelation = { relSheet = it })
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TABS.forEachIndexed { i, (type, label) ->
                    val n = stats.count { it.type == type }
                    Text("$label $n", style = MaterialTheme.typography.labelLarge, color = if (tab == i) t.inkLabel else t.text,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (tab == i) t.ink else t.card).clickable { tab = i }
                            .padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }
            val type = TABS[tab].first
            LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val list = stats.filter { it.type == type }
                if (list.isEmpty()) item { Text("Nothing here yet.", color = t.muted) }
                items(list, key = { it.id }) { e -> EntityRow(e) { onOpenEntity(e.id) } }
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
                    append("Since ${dayLabel(r.validFrom ?: "")}"); r.validTo?.let { append(", until ${dayLabel(it)}") }
                    append(". ${when (r.source) { "rule" -> "Found by a rule"; "user" -> "Added by you"; else -> "Found by Gemini Nano, checked on this phone" }}.")
                }, style = MaterialTheme.typography.bodySmall, color = t.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Open ${names.first}", style = MaterialTheme.typography.labelLarge, color = t.inkLabel,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(t.ink).clickable { onOpenEntity(r.subjectId); relSheet = null }.padding(horizontal = 18.dp, vertical = 10.dp))
                    Text("Remove, this is wrong", style = MaterialTheme.typography.labelLarge, color = t.danger,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(t.dangerBg).clickable {
                            scope.launch { graph.db.graph().rejectRelation(r.id); graph.contextGraph.syncNote(r.noteId) }; relSheet = null
                        }.padding(horizontal = 18.dp, vertical = 10.dp))
                }
            }
        }
    }
    pair?.let { (a, b) ->
        val facts by produceState(emptyList<FactSource>(), a.id, b.id) { value = graph.db.memory().factsForPair(a.id, b.id) }
        ModalBottomSheet(onDismissRequest = { pair = null }, containerColor = t.card) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${a.name} and ${b.name}", style = MaterialTheme.typography.headlineSmall)
                Text("Mentioned together in ${facts.size} ${if (facts.size == 1) "memory" else "memories"}", style = MaterialTheme.typography.bodySmall, color = t.muted)
                facts.forEach { FactLine(it) }
            }
        }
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

/** The node inspector: label, properties and relationships of the tapped node. */
@Composable
private fun Inspector(graph: AppGraph, e: EntityStat, rels: List<app.kept.data.Relation>, byId: Map<Long, EntityStat>, modifier: Modifier,
                      onOpen: () -> Unit, onClose: () -> Unit, onRelation: (app.kept.data.Relation) -> Unit) {
    val t = LocalTokens.current
    val mine = rels.filter { it.subjectId == e.id || it.objectId == e.id }
        .distinctBy { listOf(minOf(it.subjectId, it.objectId), it.predicate, maxOf(it.subjectId, it.objectId)) }
    Column(modifier.fillMaxWidth().shadow(24.dp, RoundedCornerShape(24.dp), ambientColor = Color(0x22000000), spotColor = Color(0x3316181D))
        .clip(RoundedCornerShape(24.dp)).background(t.card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(typeColor(e.type)), contentAlignment = Alignment.Center) {
                Text(e.name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(e.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(listOfNotNull(labelOf(e.type), relationshipOf(e.attributesJson)).joinToString(", "), style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
            Box(Modifier.size(36.dp).clip(CircleShape).background(t.fill).clickable(onClickLabel = "Close", onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, "Close", tint = t.text, modifier = Modifier.size(18.dp))
            }
        }
        val short = { d: String -> runCatching { java.time.LocalDate.parse(d.take(10)).format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.UK)) }.getOrDefault(d) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("${e.facts} memories", t.fill, t.text)
            if (e.firstSeen.isNotBlank()) Pill("since ${short(e.firstSeen)}", t.fill, t.text)
            Pill("last ${short(e.lastSeen)}", t.fill, t.text)
        }
        mine.take(3).forEach { r ->
            val other = byId[if (r.subjectId == e.id) r.objectId else r.subjectId]?.name ?: "?"
            val sName = byId[r.subjectId]?.name ?: "?"; val oName = byId[r.objectId]?.name ?: "?"
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onRelation(r) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(relationColor(r.predicate)))
                Spacer(Modifier.width(8.dp))
                Text(app.kept.retrieval.ContextPacket.sentence(sName, r.predicate, r.qualifier, oName), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (other.isNotEmpty()) Icon(Icons.Outlined.ChevronRight, null, tint = t.faint, modifier = Modifier.size(18.dp))
            }
        }
        if (mine.size > 3) Text("and ${mine.size - 3} more", style = MaterialTheme.typography.bodySmall, color = t.muted)
        Text("Open ${e.name}", style = MaterialTheme.typography.labelLarge, color = t.inkLabel, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(t.ink).clickable(onClick = onOpen).padding(vertical = 12.dp))
    }
}

@Composable
private fun EntityRow(e: EntityStat, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().softCard(t).clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(typeColor(e.type)), contentAlignment = Alignment.Center) {
            Text(e.name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = Color.White)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, style = MaterialTheme.typography.titleMedium)
            Text(listOfNotNull(relationshipOf(e.attributesJson), "${e.facts} memories").joinToString(", "), style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Text(dayLabel(e.lastSeen.take(10)), style = MaterialTheme.typography.bodySmall, color = t.faint)
    }
}

fun relationshipOf(json: String) = Regex("\"relationship\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.get(1)

private fun nodeRadius(facts: Int, density: Float, scale: Float) =
    (20f + 2.4f * sqrt(facts.coerceAtMost(25).toFloat())) * density * scale.coerceIn(0.6f, 1.8f)

@Composable
private fun MemoryGraph(stats: List<EntityStat>, edges0: List<EntityEdge>, relations: List<app.kept.data.Relation>, highlight: Set<Long>, selected: Long?,
                        onNode: (Long) -> Unit, onBackground: () -> Unit, onEdge: (EntityStat, EntityStat) -> Unit, onRelation: (app.kept.data.Relation) -> Unit) {
    val t = LocalTokens.current
    val ids = remember(stats) { stats.map { it.id }.toSet() }
    val edges = remember(edges0, ids) { edges0.filter { it.a in ids && it.b in ids } }
    val rels = remember(relations, ids) {
        relations.filter { it.subjectId in ids && it.objectId in ids }.distinctBy {
            if (it.predicate in app.kept.graph.Ontology.SYMMETRIC) listOf(minOf(it.subjectId, it.objectId), it.predicate, maxOf(it.subjectId, it.objectId))
            else listOf(it.subjectId, it.predicate, it.objectId)
        }
    }
    val connected = remember(edges, rels) { (edges.flatMap { listOf(it.a, it.b) } + rels.flatMap { listOf(it.subjectId, it.objectId) }).toSet() }
    val shown = remember(stats, connected) { stats.filter { it.id in connected } }
    val byId = remember(shown) { shown.associateBy { it.id } }
    val positions by produceState<Map<Long, GraphLayout.Pos>?>(null, shown, edges, rels) {
        value = withContext(Dispatchers.Default) {
            GraphLayout.layout(shown.map { it.id }, edges.filter { it.a in byId && it.b in byId }.map { Triple(it.a, it.b, it.weight) } +
                rels.map { Triple(it.subjectId, it.objectId, 4) })
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val measurer = rememberTextMeasurer()
    var canvas by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val dens = androidx.compose.ui.platform.LocalDensity.current.density
    // Pixel positions at scale 1 (relative to the centre): stretched to the canvas per axis, then nodes pushed apart by their real radii.
    val px = remember(positions, canvas, shown) {
        val p0 = positions ?: return@remember null
        if (canvas.width == 0) return@remember null
        val hw = canvas.width / 2f; val hh = canvas.height / 2f
        val ids = shown.map { it.id }.filter { it in p0 }
        val mx = ids.maxOfOrNull { kotlin.math.abs(p0.getValue(it).x) }?.coerceAtLeast(0.05f) ?: 1f
        val my = ids.maxOfOrNull { kotlin.math.abs(p0.getValue(it).y) }?.coerceAtLeast(0.05f) ?: 1f
        val x = FloatArray(ids.size) { p0.getValue(ids[it]).x / mx * (hw - 50f * dens) }
        val y = FloatArray(ids.size) { p0.getValue(ids[it]).y / my * (hh - 50f * dens) }
        val r = FloatArray(ids.size) { nodeRadius(byId[ids[it]]?.facts ?: 0, dens, 1f) }
        val gap = 18f * dens
        repeat(120) {
            for (i in ids.indices) for (j in i + 1 until ids.size) {
                val dx = x[i] - x[j]; val dy = y[i] - y[j]; val d = sqrt(dx * dx + dy * dy); val need = r[i] + r[j] + gap
                if (d < need) {
                    val push = (need - d) / 2f / kotlin.math.max(d, 0.01f)
                    val ox = if (d < 0.01f) (i - j).toFloat() else dx; val oy = if (d < 0.01f) 1f else dy
                    x[i] += ox * push; y[i] += oy * push; x[j] -= ox * push; y[j] -= oy * push
                }
            }
            val m = 6f * dens
            for (i in ids.indices) { x[i] = x[i].coerceIn(-hw + r[i] + m, hw - r[i] - 54f * dens); y[i] = y[i].coerceIn(-hh + r[i] + m, hh - r[i] - m) }
        }
        ids.withIndex().associate { (i, id) -> id to Offset(x[i], y[i]) }
    }
    val pos = px ?: return Box(Modifier.fillMaxSize().onSizeChanged { canvas = it }, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    if (shown.isEmpty()) return Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text("No relationships yet. Mention people together in a note and Kept links them here.", style = MaterialTheme.typography.bodyLarge, color = t.muted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
    // Focus: the selected node (or the nodes an answer used) and their neighbours stay bright.
    val focus = remember(selected, highlight, rels, edges) {
        val seed = selected?.let { setOf(it) } ?: highlight
        if (seed.isEmpty()) emptySet() else seed + rels.filter { it.subjectId in seed || it.objectId in seed }.flatMap { listOf(it.subjectId, it.objectId) }
    }
    val edgeGrey = Color(0xFFA5ABB6)

    Box(Modifier.fillMaxSize().onSizeChanged { canvas = it }) {
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTransformGestures { _, pan, zoom, _ -> scale = (scale * zoom).coerceIn(0.4f, 4f); offset += pan } }
                .pointerInput(pos, scale, offset, shown) {
                    detectTapGestures { tap ->
                        val w = size.width.toFloat(); val h = size.height.toFloat()
                        fun screen(p: Offset) = Offset(w / 2 + p.x * scale + offset.x, h / 2 + p.y * scale + offset.y)
                        val node = shown.filter { it.id in pos }.minByOrNull { (screen(pos.getValue(it.id)) - tap).getDistance() }
                        if (node != null && (screen(pos.getValue(node.id)) - tap).getDistance() < nodeRadius(node.facts, density, scale) + 8f) {
                            onNode(node.id); return@detectTapGestures
                        }
                        rels.filter { it.subjectId in pos && it.objectId in pos }.minByOrNull { segDist(tap, screen(pos.getValue(it.subjectId)), screen(pos.getValue(it.objectId))) }
                            ?.takeIf { segDist(tap, screen(pos.getValue(it.subjectId)), screen(pos.getValue(it.objectId))) < 30f }
                            ?.let { onRelation(it); return@detectTapGestures }
                        edges.filter { it.a in pos && it.b in pos }.minByOrNull { segDist(tap, screen(pos.getValue(it.a)), screen(pos.getValue(it.b))) }
                            ?.takeIf { segDist(tap, screen(pos.getValue(it.a)), screen(pos.getValue(it.b))) < 24f }
                            ?.let { onEdge(byId.getValue(it.a), byId.getValue(it.b)); return@detectTapGestures }
                        onBackground()
                    }
                },
        ) {
            val w = size.width; val h = size.height
            // Dot grid, like a canvas
            val step = 22.dp.toPx(); var gx = (offset.x % step + step) % step
            while (gx < w) { var gy = (offset.y % step + step) % step; while (gy < h) { drawCircle(Color(0xFFE3E6EA), 1.4f, Offset(gx, gy)); gy += step }; gx += step }
            fun screen(p: Offset) = Offset(w / 2 + p.x * scale + offset.x, h / 2 + p.y * scale + offset.y)
            fun rad(id: Long) = nodeRadius(byId[id]?.facts ?: 0, density, scale)
            fun dim(id: Long) = focus.isNotEmpty() && id !in focus
            edges.forEach { e ->
                val a = pos[e.a] ?: return@forEach; val b = pos[e.b] ?: return@forEach
                drawLine(edgeGrey.copy(alpha = if (dim(e.a) || dim(e.b)) 0.12f else 0.45f), screen(a), screen(b), strokeWidth = 1.5f * density,
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 10f)))
            }
            rels.forEach { r ->
                val a = pos[r.subjectId] ?: return@forEach; val b = pos[r.objectId] ?: return@forEach
                val faded = dim(r.subjectId) || dim(r.objectId)
                val pa = screen(a); val pb = screen(b); val d = pb - pa; val len = d.getDistance()
                if (len < 1f) return@forEach
                val u = d / len
                val start = pa + u * rad(r.subjectId); val end = pb - u * rad(r.objectId)
                val col = (if (focus.isNotEmpty() && !faded) relationColor(r.predicate).darker() else edgeGrey).copy(alpha = if (faded) 0.25f else 1f)
                drawLine(col, start, end, strokeWidth = 1.8f * density)
                if (r.predicate !in app.kept.graph.Ontology.SYMMETRIC) {
                    val nrm = Offset(-u.y, u.x); val al = 9f * density; val aw = 4.5f * density
                    drawPath(androidx.compose.ui.graphics.Path().apply {
                        moveTo(end.x, end.y); lineTo(end.x - u.x * al + nrm.x * aw, end.y - u.y * al + nrm.y * aw)
                        lineTo(end.x - u.x * al - nrm.x * aw, end.y - u.y * al - nrm.y * aw); close()
                    }, col)
                }
                // Label along the edge, kept upright, on a canvas-coloured gap.
                if ((end - start).getDistance() > 70f * density * 0.6f) {
                    val lab = measurer.measure(relationLabel(r), TextStyle(color = col, fontSize = 10.sp, fontFamily = Inter, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
                    var deg = Math.toDegrees(kotlin.math.atan2(d.y, d.x).toDouble()).toFloat()
                    if (deg > 90f) deg -= 180f; if (deg < -90f) deg += 180f
                    val mid = (start + end) / 2f
                    rotate(deg, mid) {
                        drawRoundRect(Color.White, topLeft = mid - Offset(lab.size.width / 2f + 4f, lab.size.height / 2f),
                            size = androidx.compose.ui.geometry.Size(lab.size.width + 8f, lab.size.height.toFloat()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f))
                        drawText(lab, topLeft = mid - Offset(lab.size.width / 2f, lab.size.height / 2f))
                    }
                }
            }
            shown.forEach { s ->
                val p = pos[s.id] ?: return@forEach
                val c = screen(p); val r = rad(s.id); val faded = dim(s.id)
                val fill = typeColor(s.type).copy(alpha = if (faded) 0.25f else 1f)
                if (s.id == selected || (selected == null && s.id in highlight)) drawCircle(t.link.copy(alpha = 0.22f), r + 9f * density, c)
                drawCircle(fill, r, c)
                drawCircle(typeColor(s.type).darker().copy(alpha = if (faded) 0.25f else 1f), r, c, style = Stroke(1.5f * density))
                val cap = measurer.measure(s.name, TextStyle(color = Color.White.copy(alpha = if (faded) 0.5f else 1f), fontSize = (9.5f * scale.coerceIn(0.8f, 1.6f)).sp,
                    fontFamily = Inter, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, maxLines = if (' ' in s.name.trim()) 2 else 1, softWrap = ' ' in s.name.trim(),
                    constraints = androidx.compose.ui.unit.Constraints(maxWidth = (r * 1.85f).toInt().coerceAtLeast(1)))
                drawText(cap, topLeft = c - Offset(cap.size.width / 2f, cap.size.height / 2f))
            }
        }
        // Zoom controls
        Column(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ZoomButton(Icons.Outlined.Add, "Zoom in") { scale = (scale * 1.25f).coerceAtMost(4f) }
            ZoomButton(Icons.Outlined.Remove, "Zoom out") { scale = (scale / 1.25f).coerceAtLeast(0.4f) }
            ZoomButton(Icons.Outlined.CenterFocusStrong, "Fit") { scale = 1f; offset = Offset.Zero }
        }
    }
}

@Composable
private fun ZoomButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(Modifier.size(38.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(t.card).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = t.text, modifier = Modifier.size(18.dp))
    }
}

/** Colour by family of relationship: family warm, partner pink, friends green, work blue, places and things gold. */
fun relationColor(predicate: String): Color = when (predicate) {
    "family_of" -> Color(0xFFD08C7A)
    "partner_of", "ex_partner_of" -> Color(0xFFB48CC4)
    "friend_of" -> Color(0xFF7FA88F)
    "colleague_of", "manages", "works_at", "client_of" -> Color(0xFF8E9AD6)
    else -> Color(0xFFC9A26B)
}

/** Edge label read along the arrow: "sister of", "friends", "works at", "manages". */
fun relationLabel(r: app.kept.data.Relation): String = when (r.predicate) {
    "family_of" -> (app.kept.extract.RelationRules.normalizeQualifier(r.qualifier) ?: "family") + " of"
    "friend_of" -> "friends"; "colleague_of" -> "colleagues"; "partner_of" -> "partners"; "ex_partner_of" -> "exes"
    else -> r.predicate.replace('_', ' ')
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
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("${f.type}, ${dayLabel(f.factDate ?: f.noteDate)}", style = MaterialTheme.typography.labelMedium, color = factColor(f.type, false))
        Text(f.summary, style = MaterialTheme.typography.bodyLarge)
        Text(f.quote, style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
private fun PageSection(title: String, content: @Composable () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().softCard(t).padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
        content()
    }
}

/** Entity page (R15.2): who or what it is, typed relationships, what changed, who it comes up with, and the timeline. */
@Composable
fun EntityScreen(graph: AppGraph, entityId: Long, onBack: () -> Unit, onOpenNote: (Long) -> Unit, onOpenEntity: (Long) -> Unit) {
    val t = LocalTokens.current
    val entity by produceState<app.kept.data.GraphEntity?>(null, entityId) { value = graph.db.memory().entity(entityId) }
    val facts by produceState(emptyList<FactSource>(), entityId) { value = graph.db.memory().factsForEntity(entityId) }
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

    LazyColumn(Modifier.fillMaxSize().background(t.canvas).statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) { RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack) }
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(88.dp).clip(CircleShape).background(typeColor(e.type)), contentAlignment = Alignment.Center) {
                    Text(e.canonicalName.take(1).uppercase(), style = MaterialTheme.typography.displaySmall, color = Color.White)
                }
                Text(e.canonicalName, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp))
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(labelOf(e.type), typeColor(e.type).copy(alpha = 0.15f), typeColor(e.type).darker())
                    relationshipOf(e.attributesJson)?.let { Pill(it, t.card, t.text) }
                }
                if (aliases.size > 1) Text("Also called ${aliases.filter { it != e.canonicalName }.joinToString()}", style = MaterialTheme.typography.bodySmall,
                    color = t.muted, modifier = Modifier.padding(top = 6.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("${facts.size}" to "memories", short(e.firstSeen) to "first mentioned", short(e.lastSeen) to "last mentioned").forEach { (v, l) ->
                    Column(Modifier.weight(1f).softCard(t).padding(vertical = 14.dp, horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(v, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(l, style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 1)
                    }
                }
            }
        }
        val current = rels.filter { it.validTo == null }; val ended = rels.filter { it.validTo != null }
        if (current.isNotEmpty()) item {
            PageSection("Relationships") {
                current.forEach { r ->
                    val (s, o) = if (r.outgoing) e.canonicalName to r.other else r.other to e.canonicalName
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onOpenEntity(r.otherId) }.padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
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
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onOpenNote(n.noteId) }.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        Row(Modifier.clip(RoundedCornerShape(50)).background(t.fill).clickable { onOpenEntity(r.id) }.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(24.dp).clip(CircleShape).background(typeColor(r.type)), contentAlignment = Alignment.Center) {
                                Text(r.name.take(1).uppercase(), style = MaterialTheme.typography.labelSmall, color = Color.White)
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(r.name, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        if (facts.isNotEmpty()) item {
            PageSection("Timeline") { facts.forEach { f -> FactLine(f) { onOpenNote(f.noteId) } } }
        }
    }
}
