package app.kept.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kept.R
import app.kept.data.DocTitle
import app.kept.data.NoteRow
import app.kept.health.HealthMath
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One open to-do as Home shows it. */
data class TodoLine(val id: Long, val text: String, val due: String?, val late: Boolean)

/** One thing on today's agenda: a to-do with a time, or an appointment found in a document. */
data class AgendaItem(val time: String, val title: String, val todoId: Long? = null, val noteId: Long? = null, val late: Boolean = false)

/** Everything the Home tiles show, computed from the database by the caller. */
data class HomeSummary(
    val todos: List<TodoLine> = emptyList(), val openTodos: Int = 0, val dueToday: Int = 0,
    val toCheck: Int = 0,
    val notes: Int = 0, val recent: List<Pair<NoteRow, DocTitle?>> = emptyList(),
    val documents: Int = 0, val nextAppointment: String? = null,
    val people: List<String> = emptyList(), val peopleCount: Int = 0,
    val health: HealthMath.Day? = null,
    /** Why there is no calorie target yet ("Add your age for a daily target"). */
    val healthHint: String? = null,
    /** Due today (and overdue), then appointments in the next few days, in time order. */
    val agenda: List<AgendaItem> = emptyList(),
    /** The next thing after that, shown when nothing is due today. */
    val nextUp: AgendaItem? = null,
)

/** The daily move goal for the third ring: active kcal (no profile field yet, so a common everyday target). */
const val MOVE_GOAL_KCAL = 300

/**
 * Home as a bento grid: tiles of different sizes, each a live view of one area that opens its page. Health leads
 * with three rings (eat, steps, move); to-dos can be ticked off in place; the rest summarise and link.
 */
@Composable
fun HomeScreen(summary: HomeSummary, factCount: Int, outstanding: Int, onAssistant: () -> Unit, onPage: (String) -> Unit,
               onOpenNote: (Long) -> Unit, onToggleTodo: (Long) -> Unit, showReflect: Boolean = false, brief: @Composable () -> Unit) {
    val t = LocalTokens.current
    val now = LocalTime.now()
    val greet = when { now.hour < 12 -> "Good morning"; now.hour < 18 -> "Good afternoon"; else -> "Good evening" }
    val gap = 12.dp
    LazyColumn(Modifier.fillMaxSize().background(t.canvas).statusBarsPadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(greet, style = MaterialTheme.typography.bodyMedium, color = t.muted)
                    Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)), style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)); TodayTile(summary, onToggleTodo, onOpenNote) { onPage("actions") } }
        item { Spacer(Modifier.height(gap)); AskTile(factCount, outstanding, onAssistant) }
        item { Spacer(Modifier.height(gap)); HealthTile(summary.health, summary.healthHint) { onPage("health") } }
        val notesTile: @Composable (Modifier) -> Unit = { m ->
            Tile(m, { onPage("notes") }) {
                TileHead(Icons.AutoMirrored.Outlined.Notes, t.link, "Notes")
                Big("${summary.notes}")
                summary.recent.firstOrNull()?.let { (n, d) -> Small("Latest: ${listTitle(n, d).first}", 2) }
            }
        }
        val docsTile: @Composable (Modifier) -> Unit = { m ->
            Tile(m, { onPage("documents") }) {
                TileHead(Icons.Outlined.Description, t.mint, "Documents")
                Big("${summary.documents}")
                summary.nextAppointment?.let {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Outlined.CalendarMonth, null, tint = t.link, modifier = Modifier.padding(top = 1.dp).size(13.dp)); Spacer(Modifier.width(4.dp))
                        Text(it, style = MaterialTheme.typography.labelSmall, color = t.link, maxLines = 2)
                    }
                } ?: Small("Receipts, letters, tickets", 1)
            }
        }
        val peopleTile: @Composable (Modifier) -> Unit = { m ->
            Tile(m, { onPage("memory") }) {
                TileHead(Icons.Outlined.Hub, t.violet, "People")
                Faces(summary.people, summary.peopleCount)
                Small(if (summary.peopleCount > 0) "${summary.peopleCount} people · who's who and how they connect" else "Who's who, and how they connect", 2)
            }
        }
        val checkTile: @Composable (Modifier) -> Unit = { m ->
            if (summary.toCheck > 0) Tile(m, { onPage("review") }, tint = t.violet.copy(alpha = 0.08f)) {
                TileHead(Icons.Outlined.HelpOutline, t.violet, "To check")
                Big("${summary.toCheck}")
                Small("Facts Kept wasn't sure it read right", 2)
            } else Tile(m, { onPage("review") }) {
                TileHead(Icons.Outlined.HelpOutline, t.ok, "All checked")
                Small("Everything Kept learned is confirmed", 3)
            }
        }
        if (summary.todos.isNotEmpty()) {
            // A list to show: a tall To-dos tile beside Notes and Documents, then People and To check.
            item {
                Spacer(Modifier.height(gap))
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    TodoTile(summary, Modifier.weight(1.15f).fillMaxHeight(), onToggleTodo) { onPage("actions") }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(gap)) { notesTile(Modifier.fillMaxWidth()); docsTile(Modifier.fillMaxWidth()) }
                }
            }
            item { Spacer(Modifier.height(gap)); BentoRow(gap, { peopleTile(it) }, { checkTile(it) }) }
        } else {
            // Nothing to do: an even 2×2 grid (To-dos, Notes / Documents, People), then To check across.
            item { Spacer(Modifier.height(gap)); BentoRow(gap, { TodoTile(summary, it, onToggleTodo) { onPage("actions") } }, { notesTile(it) }) }
            item { Spacer(Modifier.height(gap)); BentoRow(gap, { docsTile(it) }, { peopleTile(it) }) }
            item { Spacer(Modifier.height(gap)); checkTile(Modifier.fillMaxWidth()) }
        }
        if (showReflect) item { Spacer(Modifier.height(gap)); ReflectTile { onPage("reflect") } }
        if (summary.recent.isNotEmpty()) item {
            Spacer(Modifier.height(gap))
            Column(Modifier.fillMaxWidth().softCard(t).padding(top = 14.dp, bottom = 4.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent notes", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text("All notes", style = MaterialTheme.typography.labelLarge, color = t.link, modifier = Modifier.clickable { onPage("notes") })
                }
                summary.recent.forEachIndexed { i, (n, d) ->
                    NoteListRow(n, d) { onOpenNote(n.id) }
                    if (i < summary.recent.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 74.dp).height(1.dp).background(t.line))
                }
            }
        }
        item { brief() }
    }
}

// ---------------------------------------------------------------- tiles

/** Two tiles side by side at the same height. */
@Composable
private fun BentoRow(gap: Dp, left: @Composable (Modifier) -> Unit, right: @Composable (Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
        left(Modifier.weight(1f).fillMaxHeight()); right(Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun Tile(modifier: Modifier, onClick: () -> Unit, tint: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val t = LocalTokens.current
    Column(modifier.softCard(t).then(if (tint != null) Modifier.background(tint) else Modifier).clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
private fun TileHead(icon: ImageVector, tint: Color, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable private fun Big(s: String) = Text(s, style = MaterialTheme.typography.headlineMedium)
@Composable private fun Small(s: String, lines: Int) =
    Text(s, style = MaterialTheme.typography.bodySmall, color = LocalTokens.current.muted, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
private fun AskTile(factCount: Int, outstanding: Int, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().softCard(t)
        .border(BorderStroke(1.5.dp, Brush.linearGradient(listOf(Color(0x663D6BFF), Color(0x558B5CF6), Color(0x2210B981)))), CardRadius)
        .clickable(onClickLabel = "Ask Kept", onClick = onClick).padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Mascot(64.dp)
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text("Ask Kept", style = MaterialTheme.typography.titleMedium)
            Text("Your life, your documents, your phone. Type or talk.", style = MaterialTheme.typography.bodySmall, color = t.muted)
            Text(if (outstanding > 0) "Organising $outstanding ${if (outstanding == 1) "note" else "notes"}…" else "$factCount memories, private on this phone",
                style = MaterialTheme.typography.labelSmall, color = t.link, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** Today: what's due (ticks work here) and appointments from documents; when empty, what's next. */
@Composable
private fun TodayTile(s: HomeSummary, onToggle: (Long) -> Unit, onOpenNote: (Long) -> Unit, onOpen: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().softCard(t).clickable(onClickLabel = "Open to-dos", onClick = onOpen).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TileHead(Icons.Outlined.CalendarMonth, t.amber, "Today")
            Spacer(Modifier.weight(1f))
            if (s.agenda.isNotEmpty()) Text("${s.agenda.size} ${if (s.agenda.size == 1) "thing" else "things"}", style = MaterialTheme.typography.labelMedium, color = t.muted)
        }
        if (s.agenda.isEmpty()) {
            Text("Nothing due today.", style = MaterialTheme.typography.bodyLarge)
            s.nextUp?.let { n -> Text("Next: ${n.title} · ${n.time}", style = MaterialTheme.typography.bodySmall, color = t.muted,
                modifier = if (n.noteId != null) Modifier.clickable { onOpenNote(n.noteId) } else Modifier) }
        }
        s.agenda.take(4).forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = if (a.noteId != null) Modifier.clickable { onOpenNote(a.noteId) } else Modifier) {
                if (a.todoId != null) Box(Modifier.size(22.dp).clip(CircleShape).border(2.dp, if (a.late) t.danger else t.fill2, CircleShape)
                    .clickable(onClickLabel = "Mark done") { onToggle(a.todoId) })
                else Box(Modifier.size(22.dp).clip(CircleShape).background(t.link.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.CalendarMonth, null, tint = t.link, modifier = Modifier.size(13.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(a.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(a.time, style = MaterialTheme.typography.labelMedium, color = if (a.late) t.danger else t.muted)
            }
        }
        if (s.agenda.size > 4) Text("+${s.agenda.size - 4} more", style = MaterialTheme.typography.labelSmall, color = t.muted)
    }
}

/** Reflect across weeks: patterns in what the user wrote, by cloud Gemini over a redacted, quote-free outline. */
@Composable
private fun ReflectTile(onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().softCard(t)
        .background(Brush.linearGradient(listOf(Color(0x143D6BFF), Color(0x1A8B5CF6), Color(0x0F10B981))))
        .clickable(onClickLabel = "Reflect across weeks", onClick = onClick).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TileHead(Icons.Outlined.Insights, t.violet, "Reflect across weeks")
            Text("What patterns run through the last month? What drained you, who you saw, what changed.",
                style = MaterialTheme.typography.bodyMedium)
            Text("Names stay hidden; you see what's sent first", style = MaterialTheme.typography.labelSmall, color = t.muted)
        }
    }
}

/** Three concentric rings, outside in: eaten vs target, steps vs goal, movement vs the move goal. */
@Composable
private fun HealthTile(d: HealthMath.Day?, hint: String?, onClick: () -> Unit) {
    val t = LocalTokens.current
    val day = d ?: HealthMath.Day(LocalDate.now(), 0, 0, 0, 0.0, 0.0, 0.0, 0.0, null, null, 0, 0, 8000)
    val eat = Ring(t.mint, day.target?.let { day.eaten.toFloat() / it } ?: 0f)
    val steps = Ring(t.link, day.steps.toFloat() / day.stepGoal)
    val move = Ring(t.amber, day.active.toFloat() / MOVE_GOAL_KCAL)
    Row(Modifier.fillMaxWidth().softCard(t).clickable(onClickLabel = "Open Health", onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Rings(listOf(eat, steps, move), 124.dp)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TileHead(Icons.Outlined.FavoriteBorder, t.danger, "Health today")
            Legend(t.mint, "Eaten", "%,d".format(day.eaten) + (day.target?.let { " / %,d kcal".format(it) } ?: " kcal"))
            if (day.target == null && hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = t.link, modifier = Modifier.padding(start = 18.dp))
            Legend(t.link, "Steps", "%,d / %,d".format(day.steps, day.stepGoal))
            Legend(t.amber, "Moving", "%,d / %,d kcal".format(day.active, MOVE_GOAL_KCAL))
        }
    }
}

private data class Ring(val color: Color, val frac: Float)

@Composable
private fun Rings(rings: List<Ring>, size: Dp) {
    Canvas(Modifier.size(size)) {
        val stroke = this.size.minDimension * 0.105f
        rings.forEachIndexed { i, r ->
            val inset = stroke / 2 + i * (stroke + stroke * 0.22f)
            val arc = Size(this.size.width - inset * 2, this.size.height - inset * 2)
            drawArc(r.color.copy(alpha = 0.16f), -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
            val sweep = 360f * r.frac.coerceIn(0f, 1f)
            if (sweep > 0f) drawArc(r.color, -90f, sweep.coerceAtLeast(4f), false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun Legend(color: Color, label: String, value: String) {
    val t = LocalTokens.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color)); Spacer(Modifier.width(8.dp))
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = t.muted)
            Text(value, style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** Up to three open to-dos with ticks that work right here; the rest is one tap away. */
@Composable
private fun TodoTile(s: HomeSummary, modifier: Modifier, onToggle: (Long) -> Unit, onOpen: () -> Unit) {
    val t = LocalTokens.current
    Tile(modifier, onOpen) {
        TileHead(Icons.Outlined.TaskAlt, t.amber, "To-dos")
        Text(when { s.openTodos == 0 -> "All done"; s.dueToday > 0 -> "${s.dueToday} due today"; else -> "${s.openTodos} open" },
            style = MaterialTheme.typography.labelMedium, color = if (s.dueToday > 0) t.amber else t.muted)
        if (s.todos.isEmpty()) Small("Add one, or ask Kept to remind you", 2)
        s.todos.forEach { td ->
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 1.dp).size(20.dp).clip(CircleShape).border(2.dp, t.fill2, CircleShape)
                    .clickable(onClickLabel = "Mark done") { onToggle(td.id) })
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(td.text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    td.due?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = if (td.late) t.danger else t.faint) }
                }
            }
        }
        if (s.openTodos > s.todos.size) Small("+${s.openTodos - s.todos.size} more", 1)
    }
}

/** Overlapping initial discs for the people Kept knows best. */
@Composable
private fun Faces(names: List<String>, total: Int) {
    val t = LocalTokens.current
    val colors = listOf(t.link, t.violet, t.mint, t.amber)
    Row(verticalAlignment = Alignment.CenterVertically) {
        names.take(4).forEachIndexed { i, n ->
            Box(Modifier.offset(x = (-8 * i).dp).size(34.dp).clip(CircleShape).background(t.card).padding(2.dp).clip(CircleShape).background(colors[i % colors.size]),
                contentAlignment = Alignment.Center) {
                Text(n.take(1).uppercase(), style = MaterialTheme.typography.labelLarge, color = Color.White)
            }
        }
        if (names.isEmpty()) Text("No one yet", style = MaterialTheme.typography.bodySmall, color = t.muted)
    }
}
