package app.kept.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kept.R
import app.kept.data.Note
import app.kept.data.NoteRow
import app.kept.pipeline.DrainerStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---------------------------------------------------------------- mascot

/** Kept's face: the furry mascot, floating gently with a soft glow; still when the system turns animations off. */
@Composable
fun Mascot(size: Dp, modifier: Modifier = Modifier, glow: Boolean = true, thinking: Boolean = false) {
    val ctx = LocalContext.current
    val still = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val tr = rememberInfiniteTransition(label = "mascot")
    val bob by tr.animateFloat(-1f, 1f, infiniteRepeatable(tween(if (thinking) 700 else 2200), RepeatMode.Reverse), label = "bob")
    val pulse by tr.animateFloat(0.85f, 1.1f, infiniteRepeatable(tween(if (thinking) 600 else 2600), RepeatMode.Reverse), label = "glow")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (glow) Box(Modifier.size(size * (if (still) 1f else pulse)).background(
            Brush.radialGradient(listOf(Color(0x553D6BFF), Color(0x338B5CF6), Color.Transparent)), CircleShape))
        Image(painterResource(R.drawable.mascot), "Kept", contentScale = ContentScale.Fit,
            modifier = Modifier.size(size * 0.82f).offset(y = if (still) 0.dp else (size.value * 0.03f * bob).dp))
    }
}

// ---------------------------------------------------------------- nav

/**
 * The bottom bar: four labelled tabs in a white pill, and Ask beside it on the right — Kept's mascot on the assistant
 * gradient, ringed in white. Ask opens its own page, so it sits apart from the tabs.
 */
@Composable
fun KeptNavBar(current: String, onTab: (String) -> Unit, onAssistant: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).shadow(20.dp, RoundedCornerShape(30.dp), ambientColor = Color(0x14000000), spotColor = Color(0x2216181D))
            .clip(RoundedCornerShape(30.dp)).background(t.card).padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            NavItem("Home", Icons.Outlined.Home, current == "timeline", Modifier.weight(1f)) { onTab("timeline") }
            NavItem("Notes", Icons.AutoMirrored.Outlined.Notes, current == "notes" || current == "detail", Modifier.weight(1f)) { onTab("notes") }
            NavItem("Memory", Icons.Outlined.Hub, current == "memory" || current == "entity", Modifier.weight(1f)) { onTab("memory") }
            NavItem("You", Icons.Outlined.Person, current == "settings", Modifier.weight(1f)) { onTab("settings") }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.clickable(onClickLabel = "Ask Kept", onClick = onAssistant), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.shadow(16.dp, CircleShape, ambientColor = Color(0x223D6BFF), spotColor = Color(0x553D6BFF)).size(56.dp).clip(CircleShape)
                .background(Color.White).padding(3.dp).clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFF5B8CFF), Color(0xFF8B5CF6)))), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.mascot), null, modifier = Modifier.size(42.dp).offset(y = 3.dp))
            }
            Text("Ask", style = MaterialTheme.typography.labelSmall, color = t.text, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun NavItem(label: String, icon: ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val t = LocalTokens.current
    Column(modifier.clip(RoundedCornerShape(20.dp)).clickable(onClickLabel = label, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.clip(RoundedCornerShape(50)).background(if (selected) t.ink else Color.Transparent).padding(horizontal = 16.dp, vertical = 5.dp)) {
            Icon(icon, label, tint = if (selected) t.inkLabel else t.muted, modifier = Modifier.size(22.dp))
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = if (selected) t.text else t.muted, modifier = Modifier.padding(top = 3.dp))
    }
}

// ---------------------------------------------------------------- shared bits

@Composable
fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(Modifier.size(48.dp).clip(CircleShape).background(t.card).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = t.text, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (action != null) Text(action, style = MaterialTheme.typography.bodyMedium, color = t.muted, modifier = Modifier.clickable(onClick = onAction))
    }
}

/** A coloured icon circle, the way the references mark each kind of thing. */
@Composable
fun IconDisc(icon: ImageVector, tint: Color, size: Dp = 44.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.48f))
    }
}

fun noteTitle(text: String): Pair<String, String> {
    // A multi-page document's text starts with "Page 1": that is not a title.
    val t = text.trim().replace(Regex("^Page \\d+\\s*\\n"), "")
    val end = Regex("[.!?\\n]").find(t)?.range?.first?.takeIf { it in 12..90 } ?: minOf(t.length, 60)
    val title = t.take(end).trim().trimEnd(',', ';', ':')
    return title to t.drop(end).trimStart('.', '!', '?', ' ', '\n')
}


// ---------------------------------------------------------------- home

/** What Home needs to describe each row with live numbers. */
data class HomeSummary(
    val openTodos: Int = 0, val dueToday: Int = 0, val nextTodo: String? = null,
    val toCheck: Int = 0, val notes: Int = 0, val lastNote: String? = null, val documents: Int = 0,
    val health: app.kept.health.HealthMath.Day? = null,
)

/**
 * Home, a dashboard in the You page's language: the assistant as a mascot card, then rows with live detail. Every row
 * opens a page (To-dos, Health, Check what Kept learned, Notes, Documents); capture lives on those pages and in Ask.
 */
@Composable
fun HomeScreen(summary: HomeSummary, factCount: Int, outstanding: Int, onAssistant: () -> Unit, onPage: (String) -> Unit, brief: @Composable () -> Unit) {
    val t = LocalTokens.current
    val now = LocalTime.now()
    val greet = when { now.hour < 12 -> "Good morning"; now.hour < 18 -> "Good afternoon"; else -> "Good evening" }
    LazyColumn(Modifier.fillMaxSize().background(t.canvas).statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.kept_logo), "Kept", modifier = Modifier.size(40.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(greet, style = MaterialTheme.typography.bodyMedium, color = t.muted)
                    Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)), style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                }
            }
            // The assistant, introduced the way the You page introduces Kept: the mascot and what it can do.
            Row(Modifier.padding(top = 20.dp).fillMaxWidth().softCard(t)
                .border(BorderStroke(1.5.dp, Brush.linearGradient(listOf(Color(0x663D6BFF), Color(0x558B5CF6), Color(0x2210B981)))), CardRadius)
                .clickable(onClickLabel = "Ask Kept", onClick = onAssistant).padding(start = 10.dp, end = 18.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Mascot(76.dp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Ask Kept", style = MaterialTheme.typography.titleMedium)
                    Text("Ask about your life, find a document, log a meal or set an alarm. Just type or talk.",
                        style = MaterialTheme.typography.bodySmall, color = t.muted)
                    Text(if (outstanding > 0) "Organising $outstanding ${if (outstanding == 1) "note" else "notes"} on this phone…" else "$factCount memories, private on this phone",
                        style = MaterialTheme.typography.labelSmall, color = t.link, modifier = Modifier.padding(top = 4.dp))
                }
            }
            GroupTitle("Today")
            ListGroup {
                ListRow(Icons.Outlined.TaskAlt, t.amber, "To-dos", when {
                    summary.openTodos == 0 -> "Nothing to do"
                    summary.nextTodo != null -> "Next: ${summary.nextTodo}"
                    else -> "${summary.openTodos} open"
                }, { onPage("actions") }, badge = summary.dueToday.takeIf { it > 0 }?.toString())
                val h = summary.health
                ListRow(Icons.Outlined.FavoriteBorder, t.danger, "Health", h?.let { d ->
                    "%,d kcal".format(d.eaten) + (d.target?.let { " of %,d".format(it) } ?: "") + " · %,d of %,d steps".format(d.steps, d.stepGoal)
                } ?: "Meals, movement and goals", { onPage("health") }, last = summary.toCheck == 0)
                if (summary.toCheck > 0) ListRow(Icons.Outlined.HelpOutline, t.violet, "Check what Kept learned",
                    "${summary.toCheck} ${if (summary.toCheck == 1) "fact" else "facts"} Kept wasn't sure it read right", { onPage("review") },
                    badge = summary.toCheck.toString(), last = true)
            }
            GroupTitle("Your things")
            ListGroup {
                ListRow(Icons.AutoMirrored.Outlined.Notes, t.link, "Notes", "${summary.notes} notes" + (summary.lastNote?.let { " · latest: $it" } ?: ""), { onPage("notes") })
                ListRow(Icons.Outlined.Description, t.mint, "Documents", if (summary.documents == 0) "Receipts, letters and tickets you keep" else
                    "${summary.documents} receipts, letters and photos", { onPage("documents") }, last = true)
            }
        }
        item { brief() }
    }
}

/** A note as a white card: kind, time, a title from its first sentence, the rest with Kept's highlights. */
@Composable
fun NoteCard(n: NoteRow, spans: List<IntRange>, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalTokens.current
    val (title, rest) = noteTitle(n.text)
    val shift = n.text.trim().length - rest.length
    Column(modifier.fillMaxWidth().softCard(t).clickable(onClick = onClick).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconDisc(kindIcon(n.kind), kindTint(n.kind, t), 36.dp)
            Spacer(Modifier.width(10.dp))
            Text("${kindLabel(n.kind)} · ${Instant.ofEpochMilli(n.createdAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a", Locale.UK)).lowercase()}",
                style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.weight(1f))
            Icon(Icons.Outlined.ChevronRight, null, tint = t.faint, modifier = Modifier.size(20.dp))
        }
        n.mediaPath?.takeIf { n.kind == Note.Kind.PHOTO }?.let { PhotoView(it, maxHeight = 150.dp, maxSide = 512) }
        if (n.text.isBlank()) Text(if (n.kind == Note.Kind.PHOTO) "Reading the photo…" else "Transcribing…", style = MaterialTheme.typography.bodyLarge, color = t.muted)
        else {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (rest.isNotBlank()) HighlightedWords(rest, spans.map { (it.first - shift)..(it.last - shift) }.filter { it.last > 0 }, maxLines = 2,
                style = MaterialTheme.typography.bodyMedium)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (n.status) {
                Note.Status.PROCESSED -> Pill(if (n.factCount == 0) "Nothing to remember" else "${n.factCount} remembered", t.fill, t.muted)
                Note.Status.FAILED -> Pill("Couldn't organise · tap to retry", t.dangerBg, t.danger)
                else -> { CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp); Spacer(Modifier.width(6.dp))
                    Text("Organising on this phone", style = MaterialTheme.typography.bodySmall, color = t.muted) }
            }
        }
    }
}

@Composable
fun Pill(text: String, bg: Color, fg: Color) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = fg, modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 12.dp, vertical = 6.dp))
}

