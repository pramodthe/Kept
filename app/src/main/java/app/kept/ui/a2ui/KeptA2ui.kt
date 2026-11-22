package app.kept.ui.a2ui

import android.util.Log
import androidx.a2ui.compose.runtime.A2uiComponentProperties
import androidx.a2ui.compose.runtime.A2uiComponentReference
import androidx.a2ui.compose.runtime.A2uiComponentScope
import androidx.a2ui.compose.runtime.A2uiComponentState
import androidx.a2ui.compose.runtime.A2uiMessageParser
import androidx.a2ui.compose.runtime.A2uiProperty
import androidx.a2ui.compose.runtime.observeA2uiComponentState
import androidx.a2ui.compose.ui.A2uiCatalog
import androidx.a2ui.compose.ui.A2uiComponent
import androidx.a2ui.compose.ui.A2uiMessageProcessor
import androidx.a2ui.model.processor.A2uiMessageProcessor
import androidx.a2ui.model.protocol.A2uiClientEventMessage
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AltRoute
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Snooze
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TableRows
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Kept's A2UI catalog (R30, design.md §14.1). The GenUI writer composes screens from these components; each takes
 * one record (`data`, a binding into the dataset the phone gathered) and an optional `title`. Visual language follows
 * the A2UI / Lynx GenUI catalogs: one card shell (18 dp radius, hairline border, 18 dp padding and gaps), a header row
 * (tinted icon · bold title · muted meta), hero values, label-over-value stats, quiet dated rows, pills, avatars.
 * Forms keep their fields locally and send one `submit` event; the app validates and the user confirms.
 */
object KeptCatalog {
    const val ID = "https://kept.app/a2ui/catalogs/kept/v2"

    // ------------------------------------------------------------------ properties
    private val children = A2uiProperty.childList("children", true, "Child component ids, top to bottom")
    private val data = A2uiProperty.dynamicValue("data", false, "The record this component shows: {\"path\": \"/person\"}")
    private val title = A2uiProperty.string("title", false, "Optional short title")

    @Suppress("UNCHECKED_CAST")
    private fun obj(v: Any?): Map<String, Any?> = (v as? Map<String, Any?>).orEmpty()
    @Suppress("UNCHECKED_CAST")
    private fun list(v: Any?): List<Map<String, Any?>> = ((v as? Map<String, Any?>)?.get("items") as? List<*> ?: v as? List<*>)
        ?.mapNotNull { it as? Map<String, Any?> }.orEmpty()
    private fun s(m: Map<String, Any?>, k: String) = m[k]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
    private fun event(name: String, context: Map<String, Any?>) = mapOf("event" to mapOf("name" to name, "context" to context))

    // ------------------------------------------------------------------ design system
    private object K {
        val radius = RoundedCornerShape(18.dp)
        val pad = 18.dp
        val gap = 16.dp
        @Composable fun surface() = MaterialTheme.colorScheme.surfaceContainer
        @Composable fun raised() = MaterialTheme.colorScheme.surfaceContainerHigh
        @Composable fun hairline() = MaterialTheme.colorScheme.outlineVariant
        @Composable fun muted() = MaterialTheme.colorScheme.onSurfaceVariant
        @Composable fun subtle() = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        private val hues = listOf(0xFF7FA88F, 0xFFC9A26B, 0xFF8E9AD6, 0xFFD08C7A, 0xFF6FB0B8, 0xFFB48CC4)
        fun tint(seed: String) = Color(hues[(seed.hashCode() and 0x7fffffff) % hues.size])
    }

    @Composable
    private fun Shell(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
        Column(
            modifier.fillMaxWidth()
                .shadow(10.dp, K.radius, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
                .clip(K.radius).background(K.surface()).border(BorderStroke(1.dp, K.hairline()), K.radius).padding(K.pad),
            verticalArrangement = Arrangement.spacedBy(K.gap), content = content,
        )
    }

    @Composable
    private fun Header(icon: ImageVector, title: String, meta: String? = null, tint: Color = MaterialTheme.colorScheme.primary) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!meta.isNullOrBlank()) Text(meta, style = MaterialTheme.typography.bodySmall, color = K.muted())
        }
    }

    @Composable private fun Hairline() = Box(Modifier.fillMaxWidth().height(1.dp).background(K.hairline().copy(alpha = 0.7f)))

    @Composable
    private fun SectionLabel(t: String) =
        Text(t.uppercase(), style = MaterialTheme.typography.labelSmall, letterSpacing = 1.2.sp, color = K.subtle(), fontWeight = FontWeight.SemiBold)

    @Composable
    private fun Avatar(name: String, size: Int = 44) {
        val c = K.tint(name)
        Box(Modifier.size(size.dp).clip(CircleShape).background(c.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
            Text(name.split(' ').mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""), color = c, fontWeight = FontWeight.Bold, fontSize = (size * 0.38).sp)
        }
    }

    @Composable
    private fun Pill(text: String, color: Color) {
        Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(text, style = MaterialTheme.typography.labelLarge, color = color)
        }
    }

    @Composable
    private fun Stats(rs: List<Map<String, Any?>>) {
        if (rs.isEmpty()) return
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            rs.forEachIndexed { i, r ->
                Column(horizontalAlignment = when (i) { 0 -> Alignment.Start; rs.lastIndex -> Alignment.End; else -> Alignment.CenterHorizontally },
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${r["label"]}", style = MaterialTheme.typography.bodySmall, color = K.muted())
                    Text("${r["value"]}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    @Composable
    private fun Bars(rs: List<Map<String, Any?>>, caption: String?, color: Color = MaterialTheme.colorScheme.primary) {
        if (rs.isEmpty()) return
        val values = rs.map { (it["value"] as? Number)?.toDouble() ?: 0.0 }
        val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
        val peak = values.indexOf(values.max())
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(caption ?: ""); Spacer(Modifier.weight(1f))
                if (values[peak] > 0) Text("Peak ${rs[peak]["display"] ?: values[peak].toInt()}", style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                values.forEachIndexed { i, v ->
                    Box(Modifier.weight(1f).fillMaxHeight(((v / max).toFloat()).coerceAtLeast(0.03f)).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                        .background(if (i == peak) color else color.copy(alpha = if (v > 0) 0.35f else 0.12f)))
                }
            }
            Row(Modifier.fillMaxWidth().height(20.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                rs.forEach { r ->
                    Box(Modifier.weight(1f).wrapContentWidth(Alignment.Start, unbounded = true)) {
                        Text("${r["label"] ?: ""}", style = MaterialTheme.typography.labelSmall, color = K.subtle(), maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }

    /** A fact that a later one replaced: struck through, muted, with "changed Oct 27" (R25.4 — history stays visible). */
    @Composable
    private fun FactText(text: String, changed: String?, modifier: Modifier = Modifier) {
        if (changed == null) { Text(text, style = MaterialTheme.typography.bodyMedium, modifier = modifier); return }
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = K.muted(),
                textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)
            Box(Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Text(changed, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            }
        }
    }

    @Composable
    private fun DatedRow(date: String, text: String, onClick: (() -> Unit)?, changed: String? = null, trailing: @Composable (() -> Unit)? = null) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.Top) {
            Text(date, style = MaterialTheme.typography.bodySmall, color = K.muted(), modifier = Modifier.width(52.dp).padding(top = 2.dp))
            FactText(text, changed, Modifier.weight(1f))
            if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
        }
    }

    @Composable
    private fun A2uiComponentScope.Child(id: String, modifier: Modifier = Modifier) {
        when (val st = observeA2uiComponentState(A2uiComponentReference(id))) {
            is A2uiComponentState.Success -> A2uiComponent(st.component, modifier)
            is A2uiComponentState.Error -> Text("⚠ ${st.exception.message}", color = MaterialTheme.colorScheme.error)
            else -> Unit
        }
    }

    /** Base for record components: binds `data` and `title`, then draws [Draw]. */
    private abstract class RecordComponent(override val name: String, override val description: String) : A2uiComponent {
        override val properties: List<A2uiProperty<*>> = listOf(data, title)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            Draw(properties.bind(data), properties[title], modifier)
        }
        @Composable abstract fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier)
    }

    // ------------------------------------------------------------------ layout
    private object ColumnC : A2uiComponent {
        override val name = "Column"; override val description = "Vertical stack of children"
        override val properties: List<A2uiProperty<*>> = listOf(children)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                properties.bindChildReferences(children).orEmpty().forEach { ref -> Child(ref.id) }
            }
        }
    }

    private object HeadingC : A2uiComponent {
        override val name = "Heading"; override val description = "A section heading"
        override val properties: List<A2uiProperty<*>> = listOf(title)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            Text(properties[title] ?: "", modifier.padding(top = 6.dp, start = 4.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }

    // ------------------------------------------------------------------ people
    private object PersonCardC : RecordComponent("PersonCard", "Everything about one person") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val p = obj(d); val n = s(p, "name") ?: return
            val rels = list(p["relations"]); val fs = list(p["recent"])
            Shell(modifier) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(n, 52); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(n, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        s(p, "subtitle")?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = K.muted()) }
                    }
                }
                Hairline()
                Stats(list(p["stats"]))
                obj(p["activity"]).let { a -> Bars(list(a), s(a, "label"), K.tint(n)) }
                if (rels.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel("Relationships")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rels.forEach { r -> val nm = s(r, "name") ?: ""; Pill(if (nm.isBlank()) "${r["label"]}" else "${r["label"]} · $nm", K.tint(nm.ifBlank { "${r["label"]}" })) }
                    }
                }
                if (fs.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Recent")
                    fs.take(4).forEach { r -> DatedRow("${r["date"]}", "${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }, changed = s(r, "changed")) }
                }
            }
        }
    }

    private object PersonHeaderC : RecordComponent("PersonHeader", "A compact person header") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val p = obj(d); val n = s(p, "name") ?: return
            Row(modifier.fillMaxWidth().clip(K.radius).background(K.surface()).border(BorderStroke(1.dp, K.hairline()), K.radius)
                .clickable { dispatchAction(event("open_entity", mapOf("entityId" to p["id"]))) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(n, 40); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(n, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    s(p, "subtitle")?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = K.muted()) }
                }
                list(p["stats"]).lastOrNull()?.let { Text("${it["value"]}", style = MaterialTheme.typography.bodySmall, color = K.muted()) }
            }
        }
    }

    private object RelationChipsC : RecordComponent("RelationChips", "Relationships as pills") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            Shell(modifier) {
                Header(Icons.Outlined.People, title ?: "Relationships", s(obj(d), "about"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rs.forEach { r -> val nm = s(r, "name") ?: ""; Pill(if (nm.isBlank()) "${r["label"]}" else "${r["label"]} · $nm", K.tint(nm.ifBlank { "${r["label"]}" })) }
                }
            }
        }
    }

    private object PeopleTableC : RecordComponent("PeopleTable", "A table of people") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            Shell(modifier) {
                Header(Icons.Outlined.TableRows, title ?: "People in your life", "${rs.size} people")
                Column {
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        listOf("Name" to 1.3f, "Relationship" to 1f, "Last seen" to 1f).forEachIndexed { i, (h, w) ->
                            Text(h, style = MaterialTheme.typography.bodySmall, color = K.muted(), modifier = Modifier.weight(w), textAlign = if (i == 2) TextAlign.End else TextAlign.Start)
                        }
                    }
                    Hairline()
                    rs.forEachIndexed { i, r ->
                        if (i > 0) Hairline()
                        val nm = s(r, "name") ?: ""
                        Row(Modifier.fillMaxWidth().clickable { dispatchAction(event("open_entity", mapOf("entityId" to r["entity"]))) }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1.3f), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(nm, 28); Spacer(Modifier.width(10.dp))
                                Text(nm, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(s(r, "relationship") ?: "—", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(s(r, "lastSeen") ?: "", style = MaterialTheme.typography.bodyMedium, color = K.muted(), modifier = Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    private object PathViewC : RecordComponent("PathView", "How two people are connected") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val st = list(d); val o = obj(d)
            Shell(modifier) {
                Header(Icons.Outlined.Hub, title ?: if (st.size > 1) "${o["from"]} → ${o["to"]}" else "No connection found", if (st.size > 1) "${st.size - 1} steps" else null)
                Column {
                    st.forEachIndexed { i, step ->
                        val nm = "${step["name"]}"
                        if (i > 0) Row(Modifier.height(IntrinsicSize.Min)) {
                            Box(Modifier.width(40.dp).fillMaxHeight(), contentAlignment = Alignment.Center) { Box(Modifier.width(2.dp).fillMaxHeight().background(K.hairline())) }
                            Text(s(step, "edge") ?: "mentioned together", style = MaterialTheme.typography.labelMedium, color = K.muted(), modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(nm, 40); Spacer(Modifier.width(14.dp))
                            Text(nm, style = MaterialTheme.typography.titleMedium, fontWeight = if (i == 0 || i == st.lastIndex) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }

    /** Why: the decision, the reason in the user's words, what it led to, and whether it changed (decision trace). */
    private object DecisionCardC : RecordComponent("DecisionCard", "A decision with its reasons and consequences") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val dec = obj(d); val text = s(dec, "text") ?: return
            val c = MaterialTheme.colorScheme
            val replacedBy = list(dec["replacedBy"]); val replaces = list(dec["replaces"])
            Shell(modifier) {
                Header(Icons.Outlined.AltRoute, title ?: "Why you decided", s(dec, "date"), c.tertiary)
                Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    color = if (replacedBy.isNotEmpty()) K.muted() else c.onSurface,
                    textDecoration = if (replacedBy.isNotEmpty()) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                val reasons = listOfNotNull(s(dec, "reason")) + list(dec["because"]).mapNotNull { s(it, "text") }
                if (reasons.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Because")
                    reasons.forEach { r ->
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable { dispatchAction(event("open_note", mapOf("noteId" to dec["note"]))) }) {
                            Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(c.tertiary.copy(alpha = 0.6f)))
                            Spacer(Modifier.width(12.dp))
                            Text("“$r”", style = MaterialTheme.typography.bodyLarge, fontStyle = FontStyle.Italic)
                        }
                    }
                }
                list(dec["ledTo"]).takeIf { it.isNotEmpty() }?.let { led ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionLabel("Led to")
                        led.forEach { r -> DatedRow("${r["date"]}", "${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }) }
                    }
                }
                if (replaces.isNotEmpty() || replacedBy.isNotEmpty()) {
                    Hairline()
                    replaces.forEach { r -> DatedRow("${r["date"]}", "Before: ${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }, changed = "replaced by this") }
                    replacedBy.forEach { r ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SectionLabel("Later you changed your mind")
                            DatedRow("${r["date"]}", "${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) })
                        }
                    }
                }
            }
        }
    }

    /** The daily brief: up to five things Kept brings to you, each with why, and Done / Later. */
    private object DailyBriefC : RecordComponent("DailyBrief", "Today's brief") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d); val c = MaterialTheme.colorScheme
            Shell(modifier) {
                Header(Icons.Outlined.WbSunny, title ?: "Your day", s(obj(d), "date"), c.secondary)
                Column {
                    rs.forEachIndexed { i, r ->
                        if (i > 0) Hairline()
                        val kind = s(r, "kind") ?: ""
                        val (icon, tint) = when (kind) {
                            "overdue" -> Icons.Outlined.ErrorOutline to c.error
                            "today", "soon" -> Icons.Outlined.Schedule to c.secondary
                            "week" -> Icons.Outlined.CalendarMonth to c.primary
                            "changed" -> Icons.Outlined.AltRoute to c.tertiary
                            "kept" -> Icons.Outlined.TaskAlt to c.primary
                            "quiet" -> Icons.Outlined.People to K.muted()
                            else -> Icons.Outlined.RadioButtonUnchecked to K.muted()
                        }
                        Row(Modifier.fillMaxWidth().clickable {
                            (r["entity"] as? Number)?.let { dispatchAction(event("open_entity", mapOf("entityId" to it))) }
                                ?: dispatchAction(event("open_note", mapOf("noteId" to r["note"])))
                        }.padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                                Icon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("${r["title"]}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                Text("${r["reason"]}", style = MaterialTheme.typography.bodySmall, color = if (kind == "overdue") c.error else K.muted())
                            }
                            if (kind != "kept") {
                                Box(Modifier.clip(CircleShape).clickable { dispatchAction(event("brief", mapOf("key" to r["key"], "action" to "later"))) }.padding(6.dp)) {
                                    Icon(Icons.Outlined.Snooze, "Later", tint = K.muted(), modifier = Modifier.size(20.dp))
                                }
                            }
                            Box(Modifier.clip(CircleShape).clickable { dispatchAction(event("brief", mapOf("key" to r["key"], "action" to "done"))) }.padding(6.dp)) {
                                Icon(Icons.Outlined.Check, "Done", tint = c.primary, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ memories
    private object StatTilesC : RecordComponent("StatTiles", "Headline numbers as tiles") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                title?.let { SectionLabel(it) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rs.take(3).forEach { r ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(K.surface()).border(BorderStroke(1.dp, K.hairline()), RoundedCornerShape(14.dp)).padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${r["label"]}", style = MaterialTheme.typography.bodySmall, color = K.muted(), maxLines = 1)
                            Text("${r["value"]}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    private object FactListC : RecordComponent("FactList", "Dated memories") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            Shell(modifier) {
                Header(Icons.Outlined.EditNote, title ?: "Memories", s(obj(d), "about"), MaterialTheme.colorScheme.tertiary)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rs.forEach { r -> DatedRow("${r["date"]}", "${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }, changed = s(r, "changed")) }
                }
            }
        }
    }

    private object TimelineC : RecordComponent("Timeline", "Dated memories on a timeline") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            Shell(modifier) {
                Header(Icons.Outlined.Schedule, title ?: if (rs.isEmpty()) "Nothing recorded" else "What happened", s(obj(d), "about"), MaterialTheme.colorScheme.tertiary)
                Column {
                    rs.forEachIndexed { i, r ->
                        Row(Modifier.height(IntrinsicSize.Min).fillMaxWidth().clickable { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }) {
                            Box(Modifier.width(20.dp).fillMaxHeight()) {
                                if (i < rs.lastIndex) Box(Modifier.padding(top = 10.dp).width(2.dp).fillMaxHeight().align(Alignment.TopCenter).background(K.hairline()))
                                Box(Modifier.padding(top = 4.dp).size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary).align(Alignment.TopCenter))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("${r["date"]}", style = MaterialTheme.typography.bodySmall, color = K.muted())
                                FactText("${r["text"]}", s(r, "changed"))
                            }
                        }
                    }
                }
            }
        }
    }

    private object QuoteCardC : RecordComponent("QuoteCard", "Your own words as evidence") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            Shell(modifier) {
                Header(Icons.Outlined.FormatQuote, title ?: "In your words", s(obj(d), "about"), MaterialTheme.colorScheme.secondary)
                rs.forEach { r ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }) {
                        Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)))
                        Spacer(Modifier.width(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("“${r["quote"]}”", style = MaterialTheme.typography.bodyLarge, fontStyle = FontStyle.Italic)
                            s(r, "date")?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = K.muted()) }
                        }
                    }
                }
            }
        }
    }

    private object PromiseListC : RecordComponent("PromiseList", "Open promises with a remind button") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d); val who = s(obj(d), "about")
            Shell(modifier) {
                val kept = (obj(d)["kept"] as? Number)?.toInt() ?: 0
                Header(Icons.Outlined.TaskAlt, title ?: if (who != null && who != "you") "Open with $who" else "You said you'd…",
                    "${rs.size} open" + if (kept > 0) " · $kept kept" else "", MaterialTheme.colorScheme.secondary)
                if (rs.isEmpty()) Text("Nothing open — you're clear.", style = MaterialTheme.typography.bodyMedium, color = K.muted())
                Column {
                    rs.forEachIndexed { i, r ->
                        if (i > 0) Hairline()
                        Row(Modifier.fillMaxWidth().clickable { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }.padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Outlined.RadioButtonUnchecked, null, tint = K.muted(), modifier = Modifier.size(20.dp).padding(top = 1.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${r["text"]}", style = MaterialTheme.typography.bodyLarge)
                                Text("${r["date"]}", style = MaterialTheme.typography.bodySmall, color = K.muted())
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.clip(CircleShape).clickable { dispatchAction(event("remind", mapOf("text" to r["text"]))) }.padding(6.dp)) {
                                Icon(Icons.Outlined.NotificationsNone, "Remind me", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ money
    private object MoneySummaryC : RecordComponent("MoneySummary", "Spending summary") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val m = obj(d)
            Shell(modifier) {
                Header(Icons.Outlined.AccountBalanceWallet, title ?: "Spending", s(m, "period"))
                Text(s(m, "total") ?: "", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Stats(list(m["stats"]))
                obj(m["byWeek"]).let { Bars(list(it), s(it, "label")) }
                Hairline()
                Purchases(list(m["purchases"]))
            }
        }
    }

    @Composable
    private fun A2uiComponentScope.Purchases(rs: List<Map<String, Any?>>) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rs.forEach { r ->
                DatedRow("${r["date"]}", "${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }) {
                    Text("${r["amount"]}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    private object PurchaseListC : RecordComponent("PurchaseList", "Purchases with amounts") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            Shell(modifier) { Header(Icons.Outlined.Receipt, title ?: "Purchases"); Purchases(list(d)) }
        }
    }

    private object BarChartC : RecordComponent("BarChart", "A bar chart") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val o = obj(d)
            Shell(modifier) { Header(Icons.Outlined.BarChart, title ?: s(o, "label") ?: "Chart", s(o, "about")); Bars(list(o), null) }
        }
    }

    // ------------------------------------------------------------------ forms
    @Composable
    private fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, singleLine: Boolean = true,
                      keyboard: KeyboardType = KeyboardType.Text, prefix: String? = null) {
        OutlinedTextField(value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = singleLine, minLines = if (singleLine) 1 else 3,
            shape = RoundedCornerShape(12.dp), keyboardOptions = KeyboardOptions(keyboardType = keyboard), prefix = prefix?.let { p -> { Text(p) } },
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = K.hairline(), focusedContainerColor = K.raised(), unfocusedContainerColor = K.raised()))
    }

    /** A tappable value box that opens a picker (date or time). */
    @Composable
    private fun PickerBox(label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
        Column(modifier.clip(RoundedCornerShape(12.dp)).background(K.raised()).border(BorderStroke(1.dp, K.hairline()), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = K.muted())
            Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun WhenPicker(at: LocalDateTime, onChange: (LocalDateTime) -> Unit, withTime: Boolean = true) {
        var pickDate by remember { mutableStateOf(false) }; var pickTime by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PickerBox("Date", at.format(DATE_FMT), Modifier.weight(1.4f)) { pickDate = true }
            if (withTime) PickerBox("Time", at.format(TIME_FMT), Modifier.weight(1f)) { pickTime = true }
        }
        if (pickDate) {
            val st = rememberDatePickerState(initialSelectedDateMillis = at.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
            DatePickerDialog(onDismissRequest = { pickDate = false }, confirmButton = {
                TextButton(onClick = {
                    st.selectedDateMillis?.let { ms -> onChange(LocalDateTime.of(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate(), at.toLocalTime())) }
                    pickDate = false
                }) { Text("OK") }
            }, dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } }) { DatePicker(st) }
        }
        if (pickTime) {
            val st = rememberTimePickerState(at.hour, at.minute, is24Hour = false)
            AlertDialog(onDismissRequest = { pickTime = false }, title = { Text("Time") }, text = { TimePicker(st) },
                confirmButton = { TextButton(onClick = { onChange(LocalDateTime.of(at.toLocalDate(), LocalTime.of(st.hour, st.minute))); pickTime = false }) { Text("OK") } },
                dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } })
        }
    }

    /** Primary form button. Locks after one tap so a double tap can never create the thing twice. */
    @Composable
    private fun Submit(label: String, enabled: Boolean, doneLabel: String = "Done ✓", onClick: () -> Unit) {
        val c = MaterialTheme.colorScheme
        var done by remember { mutableStateOf(false) }
        val active = enabled && !done
        Surface(onClick = { if (!done) { done = true; onClick() } }, enabled = active, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp), shape = RoundedCornerShape(12.dp),
            color = if (active) c.primary else c.surfaceVariant, shadowElevation = if (active) 6.dp else 0.dp) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(12.dp)) {
                Text(if (done) doneLabel else label, fontWeight = FontWeight.Bold, color = if (active) c.onPrimary else K.muted())
            }
        }
    }

    @Composable
    private fun FormNote(t: String) = Text(t, style = MaterialTheme.typography.bodySmall, color = K.muted())

    private fun parseAt(v: Any?, fallback: LocalDateTime) = runCatching { LocalDateTime.parse(v.toString()) }.getOrDefault(fallback)

    private object ReminderFormC : RecordComponent("ReminderForm", "An editable reminder") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val f = obj(d)
            var text by remember(f) { mutableStateOf(s(f, "text") ?: "") }
            var at by remember(f) { mutableStateOf(parseAt(f["when"], LocalDateTime.now().plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0))) }
            Shell(modifier) {
                Header(Icons.Outlined.NotificationsNone, title ?: "New reminder", s(f, "person"))
                Field("Remind me to", text, { text = it })
                WhenPicker(at, { at = it })
                Submit("Set reminder", text.isNotBlank()) { dispatchAction(event("submit", mapOf("form" to "reminder", "text" to text.trim(), "when" to at.toString()))) }
                FormNote("Saved on this phone. Nothing happens until you tap Set reminder.")
            }
        }
    }

    private object EventFormC : RecordComponent("EventForm", "An editable calendar event") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val f = obj(d)
            var name by remember(f) { mutableStateOf(s(f, "title") ?: "") }
            var at by remember(f) { mutableStateOf(parseAt(f["when"], LocalDateTime.now().plusDays(1).withHour(19).withMinute(0).withSecond(0).withNano(0))) }
            var place by remember(f) { mutableStateOf(s(f, "place") ?: "") }
            var who by remember(f) { mutableStateOf(s(f, "invitee") ?: "") }
            Shell(modifier) {
                Header(Icons.Outlined.CalendarMonth, title ?: "New event", null, MaterialTheme.colorScheme.tertiary)
                Field("What", name, { name = it })
                WhenPicker(at, { at = it })
                Field("Where", place, { place = it })
                Field("With", who, { who = it })
                Submit("Add to calendar", name.isNotBlank()) {
                    dispatchAction(event("submit", mapOf("form" to "event", "title" to name.trim(), "when" to at.toString(), "place" to place.trim(), "with" to who.trim())))
                }
                FormNote("Opens your calendar with this filled in — you save it there. Kept never sends invites.")
            }
        }
    }

    private object NoteFormC : RecordComponent("NoteForm", "An editable new note") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val f = obj(d)
            var text by remember(f) { mutableStateOf(s(f, "text") ?: "") }
            Shell(modifier) {
                Header(Icons.Outlined.EditNote, title ?: "New note")
                Field("Note", text, { text = it }, singleLine = false)
                Submit("Save note", text.isNotBlank()) { dispatchAction(event("submit", mapOf("form" to "note", "text" to text.trim()))) }
            }
        }
    }

    private object ExpenseFormC : RecordComponent("ExpenseForm", "An editable expense") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val f = obj(d)
            var amount by remember(f) { mutableStateOf(s(f, "amount") ?: "") }
            var what by remember(f) { mutableStateOf(s(f, "what") ?: "") }
            var at by remember(f) { mutableStateOf(runCatching { LocalDate.parse(s(f, "date")) }.getOrDefault(LocalDate.now()).atTime(12, 0)) }
            Shell(modifier) {
                Header(Icons.Outlined.Receipt, title ?: "Log expense", null, MaterialTheme.colorScheme.secondary)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field("Amount", amount, { amount = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.weight(0.8f), keyboard = KeyboardType.Decimal, prefix = "£")
                    Field("What", what, { what = it }, Modifier.weight(1.2f))
                }
                WhenPicker(at, { at = it }, withTime = false)
                Submit("Log expense", amount.toDoubleOrNull() != null && what.isNotBlank()) {
                    dispatchAction(event("submit", mapOf("form" to "expense", "amount" to amount, "what" to what.trim(), "date" to at.toLocalDate().toString())))
                }
            }
        }
    }

    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.UK)

    val components: List<A2uiComponent> = listOf(
        ColumnC, HeadingC, PersonCardC, PersonHeaderC, RelationChipsC, PeopleTableC, PathViewC, StatTilesC, FactListC, TimelineC,
        QuoteCardC, PromiseListC, DecisionCardC, DailyBriefC, MoneySummaryC, PurchaseListC, BarChartC, ReminderFormC, EventFormC, NoteFormC, ExpenseFormC,
    )

    fun catalog(): A2uiCatalog = androidx.a2ui.compose.ui.A2uiCatalog(ID, components, emptyList(), null, false)
}

/** Renders A2UI v0.9 messages (JSON strings) with the Kept catalog; user actions come back through [onEvent]. */
@Composable
fun KeptSurfaceHost(messages: List<String>, onEvent: (A2uiClientEventMessage) -> Unit, modifier: Modifier = Modifier) {
    val processor: A2uiMessageProcessor = remember { A2uiMessageProcessor(listOf(KeptCatalog.catalog()), emptyList()) }
    LaunchedEffect(processor) { withContext(Dispatchers.Default) { processor.collectMessages() } }
    LaunchedEffect(processor) {
        processor.outboundEvents.collect { e -> if (e is A2uiClientEventMessage) onEvent(e) else Log.i("KeptA2ui", "outbound: $e") }
    }
    LaunchedEffect(messages) {
        val parser = A2uiMessageParser()
        messages.forEach { m ->
            runCatching { processor.processMessage(parser.parse(m)) }.onFailure { Log.w("KeptA2ui", "bad A2UI message", it) }
            // Wait for createSurface to land before sending the rest (the engine routes each surface to its own actor).
            Regex("\"createSurface\"\\s*:\\s*\\{\\s*\"surfaceId\"\\s*:\\s*\"([^\"]+)\"").find(m)?.groupValues?.get(1)?.let { sid ->
                kotlinx.coroutines.withTimeoutOrNull(2_000) { processor.activeSurfaces.first { list -> list.any { it.id == sid } } }
            }
        }
    }
    val surfaces by processor.activeSurfaces.collectAsState()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        surfaces.forEach { s ->
            when (val st = observeA2uiComponentState(s)) {
                is A2uiComponentState.Success -> A2uiComponent(st.component, Modifier.fillMaxWidth())
                is A2uiComponentState.Error -> Text("⚠ ${st.exception.message}", color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
        }
    }
}
