package app.kept.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kept.AppGraph
import app.kept.data.LedgerItem
import app.kept.privacy.CloudFeatures
import app.kept.privacy.CloudResult
import app.kept.privacy.ConsentPreview
import app.kept.privacy.leakedChars
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

// ====================================================================== Ledger (R10)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(graph: AppGraph, onBack: () -> Unit) {
    val items by graph.db.ledger().observe().collectAsState(initial = emptyList())
    val extractions by graph.db.ledger().observeOnDeviceExtractions().collectAsState(initial = 0)
    val leaked by produceState(0, items) {
        // Identifying names only: a later-learned "Thing" like "sofa" or "£950" is not a leak of who or where.
        val aliases = graph.db.retrieval().aliases().filter { it.type in app.kept.privacy.IDENTIFYING_TYPES }.map { it.alias }
        value = items.filter { it.status == "sent" }.sumOf { leakedChars(it.payloadText, aliases) }
    }
    var open by remember { mutableStateOf<LedgerItem?>(null) }
    val onDevice = extractions + items.count { it.status == "on_device" }
    val sent = items.count { it.status == "sent" }
    val blocked = items.count { it.status == "blocked" }

    val t = LocalTokens.current
    LazyColumn(Modifier.fillMaxSize().pageWash(t, Fur.privacy).statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageHeader("What left this phone", "Every request that could have reached the cloud", onBack = onBack) }
        // The one number that matters, raised: names or contact details that left the phone without being hidden.
        item {
            val clean = leaked == 0
            Column(Modifier.fillMaxWidth().softCard(t).background(if (clean) t.ok.copy(alpha = 0.08f) else t.amber.copy(alpha = 0.10f)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Names and contact details sent without hiding", style = MaterialTheme.typography.labelLarge, color = t.muted)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$leaked", style = MaterialTheme.typography.displaySmall, color = if (clean) t.ok else t.text)
                    Text(if (leaked == 1) "  character" else "  characters", style = MaterialTheme.typography.titleMedium, color = t.muted, modifier = Modifier.padding(bottom = 5.dp))
                }
                Text("Checked again over everything ever sent, against every name Kept knows today (people, places, organisations, health items) and against phone numbers, emails, addresses and card or ID numbers.",
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Stat("answered on this phone", "$onDevice", Icons.Outlined.Lock, t.ok, Modifier.weight(1f))
                Stat("sent, names hidden", "$sent", Icons.Outlined.Cloud, t.link, Modifier.weight(1f))
                Stat("stopped by Kept", "$blocked", Icons.Outlined.Shield, t.amber, Modifier.weight(1f))
            }
        }
        item { GroupTitle("Every request") }
        if (items.isEmpty()) item { Text("Nothing yet. Everything so far was answered on this phone.", style = MaterialTheme.typography.bodyMedium, color = t.muted) }
        else item {
            Column(Modifier.fillMaxWidth().flatCard(t).padding(vertical = 4.dp)) {
                items.take(200).forEachIndexed { i, li ->
                    val (icon, tint) = when (li.status) {
                        "sent" -> Icons.Outlined.Cloud to t.link; "blocked" -> Icons.Outlined.Shield to t.amber
                        "failed" -> Icons.Outlined.CloudOff to t.muted; "on_device" -> Icons.Outlined.Lock to t.ok; else -> Icons.Outlined.Cloud to t.muted
                    }
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = li }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconDisc(icon, tint, 38.dp); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(featureLabel(li.feature), style = MaterialTheme.typography.titleSmall)
                            Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(li.at)) + " · ${li.payloadBytes} characters",
                                style = MaterialTheme.typography.bodySmall, color = t.muted)
                        }
                        Text(statusLabel(li.status), style = MaterialTheme.typography.labelMedium, color = if (li.status == "blocked") t.amber else t.muted)
                    }
                    if (i < minOf(items.size, 200) - 1) Box(Modifier.fillMaxWidth().padding(start = 64.dp).height(1.dp).background(t.line))
                }
            }
        }
    }
    open?.let { li ->
        ModalBottomSheet(onDismissRequest = { open = null }, containerColor = LocalTokens.current.canvas) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(featureLabel(li.feature), style = MaterialTheme.typography.headlineSmall)
                Text(statusLabel(li.status).replaceFirstChar { it.uppercase() } + " · " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(li.at)) +
                    (if (li.status == "sent") " · ${li.model}" else ""), style = MaterialTheme.typography.bodySmall, color = LocalTokens.current.muted)
                Text("Checks: " + if (li.assertionReportJson == "[]") "all passed (no names, no contact details, size OK)" else li.assertionReportJson,
                    style = MaterialTheme.typography.bodySmall)
                Text(when (li.status) {
                    "sent" -> "Exactly what was sent:"
                    "on_device" -> "Answered on this phone. Nothing was sent."
                    "blocked" -> "Kept stopped this before it left the phone. Nothing was sent."
                    "failed" -> if (li.payloadText.isNotEmpty()) "Kept tried to send this, but no answer came back (the cloud may have refused it). What was sent:"
                        else "Kept tried to send this, but no answer came back."
                    else -> "Waiting for an answer. What was sent:"
                }, style = MaterialTheme.typography.labelLarge)
                if (li.payloadText.isNotEmpty()) Text(li.payloadText, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(LocalTokens.current.card).padding(14.dp))
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    val t = LocalTokens.current
    Column(modifier.flatCard(t).padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = tint)
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.labelSmall, color = t.muted, maxLines = 2)
    }
}

private fun featureLabel(f: String) = when (f) {
    "ask" -> "Question about your notes"; "reflect" -> "Reflect"; "web_search" -> "Web search"; "general" -> "General question"
    "deep_look" -> "Deep look"; "genui" -> "Answer layout"; "food_photo" -> "Meal photo"; "food_text" -> "Meal estimate"; "device" -> "Phone command"
    else -> f.replace('_', ' ').replaceFirstChar { it.uppercase() }
}
private fun statusLabel(s: String) = when (s) {
    "on_device" -> "stayed on phone"; "sent" -> "sent · redacted"; "blocked" -> "blocked"; "failed" -> "no answer"; "pending" -> "sending"; else -> s
}

// ====================================================================== Consent preview (shared)

@Composable
fun ConsentSheetContent(preview: ConsentPreview, onSend: () -> Unit, onCancel: () -> Unit, extra: @Composable () -> Unit = {}) {
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (preview.blocked) "Blocked before sending" else "This is exactly what will be sent", style = MaterialTheme.typography.titleLarge)
        Text(preview.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        extra()
        Box(Modifier.fillMaxWidth().heightIn(max = 340.dp).clip(RoundedCornerShape(18.dp)).background(LocalTokens.current.fill)) {
            Text(preview.payloadText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(14.dp).verticalScroll(rememberScrollState()))
        }
        if (preview.blocked) {
            val o = preview.outcome as app.kept.privacy.CloudPayload.Outcome.Blocked
            Text("Kept refused to send this: ${o.report.failures.joinToString("; ")}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Not now", style = MaterialTheme.typography.labelLarge, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onCancel)
                .padding(horizontal = 16.dp, vertical = 12.dp))
            Spacer(Modifier.weight(1f))
            InkPill("Send, names hidden", enabled = !preview.blocked, onClick = onSend)
        }
    }
}

@Composable
fun CloudFailure(r: CloudResult.Failed) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(10.dp))
        Text(if (r.offline) "Cloud isn't set up yet, so nothing was sent. Everything on-device still works." else "Couldn't complete: ${r.reason}",
            style = MaterialTheme.typography.bodyMedium)
    }
}

// ====================================================================== Deep look (R17)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeepLookSheet(graph: AppGraph, noteText: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var question by remember { mutableStateOf("What should I make of this?") }
    var flagged by remember { mutableStateOf(emptyList<String>()) }
    var redactExtra by remember { mutableStateOf(emptySet<String>()) }
    var preview by remember { mutableStateOf<ConsentPreview?>(null) }
    var result by remember { mutableStateOf<CloudResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(noteText) { flagged = graph.cloud.possibleNames(noteText) }
    LaunchedEffect(question, redactExtra) { preview = graph.cloud.prepareDeepLook(noteText, question, redactExtra) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = LocalTokens.current.card) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Deep look", style = MaterialTheme.typography.headlineSmall)
                SoftField(question, { question = it }, "Ask about this note", Modifier.fillMaxWidth(), onCard = true)
            }
            when (val r = result) {
                is CloudResult.Text -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SourceBadge("IN_CLOUD"); Text(r.text, style = MaterialTheme.typography.bodyLarge)
                }
                is CloudResult.Failed -> Column(Modifier.padding(20.dp)) { CloudFailure(r) }
                else -> preview?.let { p ->
                    ConsentSheetContent(p, onCancel = onDismiss, onSend = {
                        busy = true; scope.launch { result = graph.cloud.sendDeepLook(p); busy = false }
                    }) {
                        if (flagged.isNotEmpty()) {
                            Text("Possible names Kept doesn't know — tap to hide them too", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                flagged.forEach { w -> ChoicePill(w, w in redactExtra) { redactExtra = if (w in redactExtra) redactExtra - w else redactExtra + w } }
                            }
                        }
                    }
                }
            }
            if (busy) CircularProgressIndicator(Modifier.padding(20.dp))
        }
    }
}
