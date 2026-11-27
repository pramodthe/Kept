package app.kept.ui

import androidx.compose.ui.semantics.Role
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.kept.AppGraph
import app.kept.privacy.CloudFeatures
import app.kept.privacy.CloudResult
import app.kept.privacy.ConsentPreview
import app.kept.privacy.ReflectClaim
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Reflect (R8): Maya looking at her own weeks from above. Not a chat: she picks a lens (what's draining her, what's
 * going well, her people, what's unfinished) over a window, sees exactly what Gemini in the cloud will get (a redacted
 * outline of the graph, never her words or names), and gets back a short reflection: a few insights, each with the
 * people in it and the notes behind it. The last reflection is kept on the phone.
 */

private data class Lens(val key: String, val title: String, val result: String, val question: String, val icon: ImageVector,
                        val tint: (KeptTokens) -> Color, val detail: (CloudFeatures.Glance) -> String)

private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

private val LENSES = listOf(
    Lens("draining", "What's draining me", "What's been draining you", "What's been draining me lately?", Icons.Outlined.BatteryAlert, { it.amber }) { g ->
        if (g.feelings + g.decisions == 0) "Nothing noted yet" else "From ${plural(g.feelings, "feeling")} and ${plural(g.decisions, "decision")} you noted"
    },
    Lens("well", "What's going well", "What's been going well", "What has been going well for me lately?", Icons.Outlined.WbSunny, { it.mint }) { g ->
        if (g.facts == 0) "Nothing noted yet" else listOfNotNull(g.kept.takeIf { it > 0 }?.let { plural(it, "promise") + " kept" }, plural(g.facts, "thing") + " noted").joinToString(" · ")
    },
    Lens("people", "My people", "Your people", "Who have I been spending time with, and how are those relationships going?", Icons.Outlined.People, { it.violet }) { g ->
        when {
            g.people.isEmpty() -> "No one yet"
            g.peopleCount <= 2 -> g.people.joinToString(" and ")
            else -> g.people.take(2).joinToString(", ") + " and " + plural(g.peopleCount - 2, "other")
        }
    },
    Lens("unfinished", "What's unfinished", "What's still unfinished", "What keeps coming up that I haven't dealt with?", Icons.Outlined.PendingActions, { it.link }) { g ->
        if (g.openPromises == 0) "No open promises" else plural(g.openPromises, "promise") + " still open"
    },
)

private val WINDOWS = listOf(4 to "4 weeks", 12 to "3 months", 52 to "1 year")
private val SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
private val CHIP_DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

/** The last reflection, kept on the phone (prefs), so it doesn't vanish when the page is left. */
@Serializable private data class SavedClaim(val headline: String, val text: String, val factIds: List<Long>)
@Serializable private data class SavedReflection(val title: String, val question: String, val weeks: Int, val start: String, val end: String,
                                                 val at: Long, val model: String, val facts: Int, val claims: List<SavedClaim>)

private object ReflectStore {
    private val json = Json { ignoreUnknownKeys = true }
    private fun prefs(c: android.content.Context) = c.getSharedPreferences("kept_reflect", android.content.Context.MODE_PRIVATE)
    fun last(c: android.content.Context): SavedReflection? = prefs(c).getString("last", null)?.let { runCatching { json.decodeFromString(SavedReflection.serializer(), it) }.getOrNull() }
    fun save(c: android.content.Context, r: SavedReflection) = prefs(c).edit().putString("last", json.encodeToString(SavedReflection.serializer(), r)).apply()
}

/** While the app runs, the open reflection and window survive a trip to a note and back. */
private object ReflectSession { var shown: Shown? = null; var weeks = 4 }

/** A finished reflection on screen. */
private data class Shown(val title: String, val weeks: Int, val start: LocalDate, val end: LocalDate, val claims: List<ReflectClaim>,
                         val model: String, val facts: Int, val at: Long)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReflectScreen(graph: AppGraph, initialQuestion: String? = null, onBack: () -> Unit, onOpenNote: (Long) -> Unit, onQuestionUsed: () -> Unit = {},
                  onAskAbout: (app.kept.retrieval.Focus) -> Unit = {}) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var weeks by remember { mutableStateOf(ReflectSession.weeks) }
    val end = remember { LocalDate.now() }
    val start = end.minusWeeks(weeks.toLong())
    val glance by produceState<CloudFeatures.Glance?>(null, weeks) { value = runCatching { graph.cloud.glance(start, end) }.getOrNull() }
    var saved by remember { mutableStateOf(ReflectStore.last(ctx)) }

    var question by remember { mutableStateOf<Pair<String, String>?>(null) }   // title on the result page → question sent
    var exclude by remember { mutableStateOf(setOf(CloudFeatures.Category.HEALTH)) }
    var preview by remember { mutableStateOf<ConsentPreview?>(null) }
    var preparing by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(ReflectSession.shown) }
    LaunchedEffect(shown, weeks) { ReflectSession.shown = shown; ReflectSession.weeks = weeks }
    var failed by remember { mutableStateOf<String?>(null) }
    var own by remember { mutableStateOf(initialQuestion.orEmpty()) }
    var ownOpen by remember { mutableStateOf(initialQuestion != null) }

    fun prepare(title: String, q: String) {
        question = title to q; preparing = true; failed = null
        scope.launch { preview = runCatching { graph.cloud.prepareReflect(q, start, end, exclude) }.getOrNull(); preparing = false }
    }
    fun send(p: ConsentPreview) {
        val (title, q) = question ?: return
        preview = null; sending = true
        scope.launch {
            when (val r = graph.cloud.sendReflect(p)) {
                is CloudResult.Reflection -> {
                    val now = System.currentTimeMillis()
                    shown = Shown(title, weeks, start, end, r.claims, r.model, r.facts, now)
                    val s = SavedReflection(title, q, weeks, start.toString(), end.toString(), now, r.model, r.facts,
                        r.claims.map { c -> SavedClaim(c.headline, c.text, c.facts.map { it.id }) })
                    ReflectStore.save(ctx, s); saved = s
                }
                is CloudResult.Failed -> failed = if (r.offline) "Gemini in the cloud isn't reachable right now, so nothing was sent. Try again when you're online."
                    else "Couldn't finish: ${r.reason}. Nothing else was sent."
                else -> {}
            }
            sending = false
        }
    }
    fun reopen(s: SavedReflection) {
        scope.launch {
            val claims = graph.cloud.claims(s.claims.map { Triple(it.headline, it.text, it.factIds) })
            shown = Shown(s.title, s.weeks, LocalDate.parse(s.start), LocalDate.parse(s.end), claims, s.model, s.facts, s.at)
        }
    }
    // Arriving from Ask with a question that spans weeks: straight to "what Gemini will see".
    LaunchedEffect(initialQuestion) { initialQuestion?.takeIf { it.isNotBlank() }?.let { prepare(it, it); onQuestionUsed() } }
    BackHandler(enabled = shown != null) { shown = null }

    Box(Modifier.fillMaxSize().pageWash(t, Fur.reflect, 0.26f)) {
        val s = shown
        if (s != null) ReflectionPage(s, onBack = { shown = null }, onOpenNote = onOpenNote, onAskAbout = onAskAbout)
        else LazyColumn(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { PageHeader("Reflect", "See your weeks from above", onBack = onBack) }
            item {
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WINDOWS.forEach { (w, label) -> WindowPill(label, w == weeks) { weeks = w } }
                }
                Text("${start.format(SHORT)} – ${end.format(SHORT)}" + (glance?.let { " · ${plural(it.facts, "thing")} Kept learned" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
            }
            when {
                sending -> item { Working("Gemini is looking across your weeks…", "Names are put back on your phone when it answers.") }
                preparing -> item { Working("Getting the outline ready on your phone…", "Nothing has been sent.") }
                else -> {
                    failed?.let { f -> item { Notice(f) } }
                    LENSES.chunked(2).forEach { pair ->
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { l -> LensCard(l, glance, Modifier.weight(1f)) { prepare(l.result, l.question) } }
                            }
                        }
                    }
                    item { OwnQuestion(own, ownOpen, onOpen = { ownOpen = true }, onChange = { own = it }) { if (own.isNotBlank()) prepare(own.trim(), own.trim()) } }
                    saved?.let { sv -> item { LastReflection(sv) { reopen(sv) } } }
                }
            }
            item { HowItWorks() }
        }
    }

    preview?.let { p ->
        ModalBottomSheet(onDismissRequest = { preview = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = t.canvas) {
            PreviewSheet(p, exclude, preparing,
                onExclude = { c, on -> exclude = if (on) exclude + c else exclude - c; question?.let { (ti, q) -> prepare(ti, q) } },
                onCancel = { preview = null }, onSend = { send(p) })
        }
    }
}

@Composable
private fun WindowPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val t = LocalTokens.current
    Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) t.inkLabel else t.text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (selected) t.ink else t.card).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp))
}

@Composable
private fun LensCard(l: Lens, g: CloudFeatures.Glance?, modifier: Modifier, onClick: () -> Unit) {
    val t = LocalTokens.current
    Column(modifier.heightIn(min = 164.dp).pressBounce().softCard(t).clickable(role = Role.Button, onClickLabel = l.title, onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween) {
        IconDisc(l.icon, l.tint(t), 42.dp)
        Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(l.title, style = MaterialTheme.typography.titleMedium)
            Text(g?.let(l.detail) ?: " ", style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2)
        }
    }
}

@Composable
private fun OwnQuestion(text: String, open: Boolean, onOpen: () -> Unit, onChange: (String) -> Unit, onGo: () -> Unit) {
    val t = LocalTokens.current
    if (!open) {
        Row(Modifier.fillMaxWidth().softCard(t).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconDisc(Icons.Outlined.Edit, t.muted, 36.dp); Spacer(Modifier.width(12.dp))
            Text("Something else on your mind", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        }
        return
    }
    Row(Modifier.fillMaxWidth().softCard(t).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
            if (text.isEmpty()) Text("For example: how have my weekends been?", style = MaterialTheme.typography.bodyLarge, color = t.faint)
            BasicTextField(text, onChange, textStyle = MaterialTheme.typography.bodyLarge.copy(color = t.text), cursorBrush = SolidColor(t.link),
                modifier = Modifier.fillMaxWidth())
        }
        RoundTool(Icons.AutoMirrored.Outlined.ArrowForward, "Reflect on this", 40.dp, solid = text.isNotBlank()) { onGo() }
    }
}

@Composable
private fun LastReflection(s: SavedReflection, onOpen: () -> Unit) {
    val t = LocalTokens.current
    val day = runCatching { java.time.Instant.ofEpochMilli(s.at).atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(CHIP_DAY) }.getOrDefault("")
    Column(Modifier.padding(top = 10.dp)) {
        Text("Last time", style = MaterialTheme.typography.titleSmall, color = t.muted, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Row(Modifier.fillMaxWidth().softCard(t).clickable(role = Role.Button, onClick = onOpen).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconDisc(Icons.Outlined.History, t.violet, 40.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.titleSmall)
                Text(listOfNotNull(day, s.claims.firstOrNull()?.headline).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Working(title: String, detail: String) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).softCard(t).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Mascot(56.dp, thinking = true); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
    }
}

@Composable
private fun Notice(text: String) {
    val t = LocalTokens.current
    Text(text, style = MaterialTheme.typography.bodyMedium, color = t.text,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(t.amber.copy(alpha = 0.12f)).padding(16.dp))
}

@Composable
private fun HowItWorks() {
    val t = LocalTokens.current
    Row(Modifier.padding(top = 14.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Outlined.Lock, null, tint = t.faint, modifier = Modifier.padding(top = 2.dp).size(16.dp)); Spacer(Modifier.width(10.dp))
        Text("Your notes stay on this phone. Weeks are too much for the model on your phone, so Reflect asks Gemini in the cloud: it gets one line per thing Kept learned, with names replaced and none of your words, after you've seen exactly what goes.",
            style = MaterialTheme.typography.bodySmall, color = t.muted)
    }
}

/**
 * "What Gemini will see": the numbers in plain words, what to leave out, and the exact payload with its tokens marked.
 * Your weeks come first; Kept's instructions to Gemini (the rest of the same request) fold underneath. Send stays in reach.
 */
@Composable
private fun PreviewSheet(p: ConsentPreview, exclude: Set<CloudFeatures.Category>, busy: Boolean,
                         onExclude: (CloudFeatures.Category, Boolean) -> Unit, onCancel: () -> Unit, onSend: () -> Unit) {
    val t = LocalTokens.current
    val text = p.payloadText
    val cut = text.indexOf("Outline:").takeIf { it >= 0 } ?: 0
    val instructions = text.substring(0, cut).trim()
    val outline = text.substring(cut).trim()
    var showInstructions by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (p.blocked) "Kept stopped this" else "What Gemini will see", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp))
            p.stats?.let { s ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat(Modifier.weight(1f), "${s.facts}", if (s.facts == 1) "thing Kept learned" else "things Kept learned")
                    Stat(Modifier.weight(1f), "${s.people}", if (s.people == 1) "person, as a token" else "people, as tokens")
                    Stat(Modifier.weight(1f), "0", "words of yours")
                }
                if (s.leftOut > 0) Text("${plural(s.leftOut, "smaller thing")} left out to keep it short.", style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(start = 4.dp))
            }
            Column(Modifier.fillMaxWidth().softCard(t).padding(horizontal = 16.dp, vertical = 4.dp)) {
                LeaveOut("Leave out health", "Seizures, medicines, doctors and appointments", CloudFeatures.Category.HEALTH in exclude) { onExclude(CloudFeatures.Category.HEALTH, it) }
                Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
                LeaveOut("Leave out money", "Purchases, bills and amounts", CloudFeatures.Category.MONEY in exclude) { onExclude(CloudFeatures.Category.MONEY, it) }
            }
            Column(Modifier.fillMaxWidth().softCard(t).padding(16.dp)) {
                Text("Exactly what will be sent", style = MaterialTheme.typography.titleSmall)
                Text("Blue tokens stand for names. They're turned back into names on your phone.", style = MaterialTheme.typography.bodySmall, color = t.muted,
                    modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
                Box(Modifier.fillMaxWidth().heightIn(max = 320.dp).clip(RoundedCornerShape(16.dp)).background(t.fill)) {
                    Text(tokensMarked(outline, t), style = MaterialTheme.typography.bodySmall, color = t.text,
                        modifier = Modifier.verticalScroll(rememberScrollState()).padding(12.dp))
                }
                if (instructions.isNotEmpty()) {
                    Text(if (showInstructions) "Hide Kept's instructions to Gemini" else "Plus Kept's instructions to Gemini",
                        style = MaterialTheme.typography.labelLarge, color = t.link,
                        modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { showInstructions = !showInstructions }.padding(vertical = 4.dp))
                    if (showInstructions) Text(instructions, style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(top = 6.dp))
                }
            }
            if (p.blocked) {
                val o = p.outcome as app.kept.privacy.CloudPayload.Outcome.Blocked
                Notice("Kept refused to send this because a check failed: ${o.report.failures.joinToString("; ")}. Nothing left your phone.")
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Not now", style = MaterialTheme.typography.labelLarge, color = t.text,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(t.card).clickable(role = Role.Button, onClick = onCancel).padding(horizontal = 20.dp, vertical = 14.dp))
            val can = !p.blocked && !busy
            Row(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (can) t.ink else t.fill2).clickable(role = Role.Button, enabled = can, onClick = onSend)
                .padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Cloud, null, tint = if (can) t.inkLabel else t.muted, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(if (busy) "Updating…" else "Send to Gemini", style = MaterialTheme.typography.labelLarge, color = if (can) t.inkLabel else t.muted)
            }
        }
    }
}

@Composable
private fun Stat(modifier: Modifier, big: String, small: String) {
    val t = LocalTokens.current
    Column(modifier.softCard(t).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(big, style = MaterialTheme.typography.headlineSmall)
        Text(small, style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2)
    }
}

@Composable
private fun LeaveOut(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onChange(!on) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Switch(on, onChange, colors = SwitchDefaults.colors(checkedTrackColor = t.ink, checkedThumbColor = t.inkLabel, uncheckedTrackColor = t.fill2,
            uncheckedThumbColor = t.card, uncheckedBorderColor = t.fill2))
    }
}

private val TOKEN = Regex("\\[(PERSON|PLACE|ORG|PROJECT|HEALTH|THING|NAME|EMAIL|URL|CARD|PHONE|POSTCODE|ADDRESS|NUMBER)_\\d+]")

/** The payload with its tokens picked out, so it's easy to see that no name is left. */
private fun tokensMarked(text: String, t: KeptTokens) = buildAnnotatedString {
    var i = 0
    TOKEN.findAll(text).forEach { m ->
        append(text.substring(i, m.range.first))
        withStyle(SpanStyle(color = t.link, fontWeight = FontWeight.SemiBold, background = t.link.copy(alpha = 0.10f))) { append(m.value) }
        i = m.range.last + 1
    }
    append(text.substring(i))
}

/** The reflection: a few insights, each with the people in it and the notes behind it. Not chat bubbles. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReflectionPage(s: Shown, onBack: () -> Unit, onOpenNote: (Long) -> Unit, onAskAbout: (app.kept.retrieval.Focus) -> Unit) {
    val t = LocalTokens.current
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            PageHeader(s.title, "${WINDOWS.firstOrNull { it.first == s.weeks }?.second?.let { "Last $it" } ?: "Your weeks"} · ${s.start.format(SHORT)} – ${s.end.format(SHORT)}", onBack = onBack)
        }
        if (s.claims.isEmpty()) item {
            Notice("Gemini didn't find a pattern in these weeks. A longer window, or a different lens, usually helps.")
        }
        items(s.claims.size) { i -> Insight(s.claims[i], first = i == 0, onOpenNote = onOpenNote, onAskAbout = onAskAbout) }
        item {
            Row(Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Outlined.Cloud, null, tint = t.faint, modifier = Modifier.padding(top = 2.dp).size(16.dp)); Spacer(Modifier.width(10.dp))
                Text("Made by Gemini in the cloud${s.model.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""} from ${plural(s.facts, "thing")} Kept learned, " +
                    "with every name replaced. Names were put back on this phone, and this reflection is kept only here.",
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
        item {
            Text("Reflect on something else", style = MaterialTheme.typography.labelLarge, color = t.text,
                modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(50)).background(t.card).clickable(role = Role.Button, onClick = onBack).padding(horizontal = 18.dp, vertical = 12.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Insight(c: ReflectClaim, first: Boolean, onOpenNote: (Long) -> Unit, onAskAbout: (app.kept.retrieval.Focus) -> Unit) {
    val t = LocalTokens.current
    val notes = c.facts.distinctBy { it.noteId }.take(4)
    Column(Modifier.fillMaxWidth().softCard(t)
        .then(if (first) Modifier.background(Brush.verticalGradient(listOf(t.violet.copy(alpha = 0.07f), Color.Transparent))) else Modifier)
        .padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (c.headline.isNotBlank()) Text(c.headline, style = MaterialTheme.typography.titleLarge)
        Text(c.text, style = MaterialTheme.typography.bodyLarge)
        if (c.people.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            c.people.take(5).forEach { p ->
                Text(p, style = MaterialTheme.typography.labelMedium, color = t.violet,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(t.violet.copy(alpha = 0.10f)).padding(horizontal = 10.dp, vertical = 5.dp))
            }
        }
        if (notes.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
            Text("From your notes", style = MaterialTheme.typography.labelMedium, color = t.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                notes.forEach { f ->
                    val day = runCatching { LocalDate.parse((f.factDate ?: f.noteDate).take(10)).format(CHIP_DAY) }.getOrDefault(f.noteDate)
                    Row(Modifier.clip(RoundedCornerShape(50)).border(1.dp, t.line, RoundedCornerShape(50)).clickable(role = Role.Button, onClickLabel = "Open the note") { onOpenNote(f.noteId) }
                        .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Outlined.Notes, null, tint = t.muted, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(6.dp))
                        Text(day, style = MaterialTheme.typography.labelMedium, color = t.text)
                    }
                }
            }
        }
        // Talk it through: the assistant opens with this insight and its notes pinned, answered on this phone.
        Row(Modifier.clip(RoundedCornerShape(50)).background(Brush.linearGradient(listOf(Fur.violet.copy(alpha = 0.16f), Fur.blue.copy(alpha = 0.12f))))
            .clickable(role = Role.Button, onClickLabel = "Ask about this") {
                onAskAbout(app.kept.retrieval.Focus(c.headline.ifBlank { c.text.take(60) }, noteIds = c.facts.map { it.noteId }.distinct(),
                    factIds = c.facts.map { it.id }, insight = c.text))
            }.padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Mascot(28.dp, glow = false); Spacer(Modifier.width(8.dp))
            Text("Ask about this", style = MaterialTheme.typography.labelLarge)
        }
    }
}
