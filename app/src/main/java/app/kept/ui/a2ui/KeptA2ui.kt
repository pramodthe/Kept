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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Kept's A2UI catalog (R30, design.md §14.1). A2UI surfaces are declarative JSON (v0.9); this catalog maps each
 * component name to native Compose UI. Visual language follows the A2UI / Lynx GenUI catalog: one card shell
 * (18 dp radius, hairline border, 18 dp padding and gaps), a header row (tinted icon · bold title · muted meta),
 * hero values, label-over-value stats, quiet rows with a muted date column, pills instead of chips.
 * The model never writes these values: [SurfaceCompiler] binds every value from the context graph.
 */
object KeptCatalog {
    const val ID = "https://kept.app/a2ui/catalogs/kept/v1"

    // ------------------------------------------------------------------ properties
    private val children = A2uiProperty.childList("children", true, "Child component ids, top to bottom")
    private val child = A2uiProperty.componentId("child", true, "The single child component id")
    private val text = A2uiProperty.dynamicString("text", true, "Text, or a data-model binding {\"path\": …}")
    private val variant = A2uiProperty.stringEnum("variant", listOf("h1", "h2", "h3", "body", "caption"), false, "Text style")
    private val label = A2uiProperty.dynamicString("label", true, "Button label")
    private val action = A2uiProperty.action("action", true, "Event sent back to Kept when pressed")
    private val emphasis = A2uiProperty.stringEnum("emphasis", listOf("primary", "secondary", "borderless"), false, "Button style")
    private val personName = A2uiProperty.dynamicString("name", true, "Person's name")
    private val subtitle = A2uiProperty.dynamicString("subtitle", false, "How they relate to you")
    private val title = A2uiProperty.dynamicString("title", false, "Card heading")
    private val meta = A2uiProperty.dynamicString("meta", false, "Muted text at the right of the header")
    private val hero = A2uiProperty.dynamicString("hero", false, "One large value")
    private val stats = A2uiProperty.dynamicValue("stats", false, "List of {label, value}")
    private val tags = A2uiProperty.dynamicValue("tags", false, "List of {label, name}")
    private val items = A2uiProperty.dynamicValue("items", false, "List of {date, text, note, amount?}")
    private val steps = A2uiProperty.dynamicValue("steps", true, "Path: list of {name, edge?} — edge links to the previous step")

    @Suppress("UNCHECKED_CAST")
    private fun rows(v: Any?): List<Map<String, Any?>> = (v as? List<*>)?.mapNotNull { it as? Map<String, Any?> }.orEmpty()
    private fun event(name: String, context: Map<String, Any?>) = mapOf("event" to mapOf("name" to name, "context" to context))

    // ------------------------------------------------------------------ design system
    private object K {
        val radius = RoundedCornerShape(18.dp)
        val pad = 18.dp
        val gap = 18.dp
        @Composable fun surface() = MaterialTheme.colorScheme.surfaceContainer
        @Composable fun hairline() = MaterialTheme.colorScheme.outlineVariant
        @Composable fun muted() = MaterialTheme.colorScheme.onSurfaceVariant
        @Composable fun subtle() = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        private val avatarHues = listOf(0xFF7FA88F, 0xFFC9A26B, 0xFF8E9AD6, 0xFFD08C7A, 0xFF6FB0B8, 0xFFB48CC4)
        fun tint(seed: String) = Color(avatarHues[(seed.hashCode() and 0x7fffffff) % avatarHues.size])
    }

    /** The card shell every Kept surface uses. */
    @Composable
    private fun Shell(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
        Column(
            modifier.fillMaxWidth()
                .shadow(10.dp, K.radius, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
                .clip(K.radius).background(K.surface()).border(BorderStroke(1.dp, K.hairline()), K.radius)
                .padding(K.pad),
            verticalArrangement = Arrangement.spacedBy(K.gap),
            content = content,
        )
    }

    @Composable
    private fun Header(icon: ImageVector, title: String, meta: String? = null, tint: Color = MaterialTheme.colorScheme.primary) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!meta.isNullOrBlank()) Text(meta, style = MaterialTheme.typography.bodySmall, color = K.muted())
        }
    }

    @Composable private fun Hairline() = Box(Modifier.fillMaxWidth().height(1.dp).background(K.hairline().copy(alpha = 0.7f)))

    @Composable
    private fun SectionLabel(t: String) =
        Text(t.uppercase(), style = MaterialTheme.typography.labelSmall, letterSpacing = 1.2.sp, color = K.subtle(), fontWeight = FontWeight.SemiBold)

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
    private fun Pill(text: String, color: Color) {
        Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(text, style = MaterialTheme.typography.labelLarge, color = color)
        }
    }

    @Composable
    private fun Avatar(name: String, size: Int = 44) {
        val c = K.tint(name)
        Box(Modifier.size(size.dp).clip(CircleShape).background(c.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
            Text(name.split(' ').mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""),
                color = c, fontWeight = FontWeight.Bold, fontSize = (size * 0.38).sp)
        }
    }

    /** A quiet list row: muted date column · text (· trailing). */
    @Composable
    private fun DatedRow(date: String, text: String, onClick: (() -> Unit)?, trailing: @Composable (() -> Unit)? = null) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
            Text(date, style = MaterialTheme.typography.bodySmall, color = K.muted(), modifier = Modifier.width(52.dp).padding(top = 2.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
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

    // ------------------------------------------------------------------ basic components
    private object ColumnC : A2uiComponent {
        override val name = "Column"
        override val description = "Vertical stack of children"
        override val properties: List<A2uiProperty<*>> = listOf(children)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                properties.bindChildReferences(children).orEmpty().forEach { ref -> Child(ref.id) }
            }
        }
    }

    private object TextC : A2uiComponent {
        override val name = "Text"
        override val description = "Text with an A2UI variant (h1–h3, body, caption)"
        override val properties: List<A2uiProperty<*>> = listOf(text, variant)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val t = properties.bind(text) ?: ""
            val ty = MaterialTheme.typography
            when (properties[variant]) {
                "h1" -> Text(t, modifier, style = ty.headlineSmall, fontWeight = FontWeight.Bold)
                "h2" -> Text(t, modifier, style = ty.titleLarge, fontWeight = FontWeight.Bold)
                "h3" -> Text(t, modifier, style = ty.titleMedium, fontWeight = FontWeight.Bold)
                "caption" -> SectionLabel(t)
                else -> Text(t, modifier, style = ty.bodyMedium)
            }
        }
    }

    private object CardC : A2uiComponent {
        override val name = "Card"
        override val description = "The Kept card shell around one child"
        override val properties: List<A2uiProperty<*>> = listOf(child)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            Shell(modifier) { Child(properties[child] ?: return@Shell) }
        }
    }

    private object ButtonC : A2uiComponent {
        override val name = "Button"
        override val description = "A button that sends an event back to Kept"
        override val properties: List<A2uiProperty<*>> = listOf(label, action, emphasis)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val l = properties.bind(label) ?: ""
            val a = properties[action]
            val c = MaterialTheme.colorScheme
            when (properties[emphasis]) {
                "borderless" -> Row(modifier.clip(RoundedCornerShape(8.dp)).clickable { a?.let(::dispatchAction) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(l, color = c.primary, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(6.dp)); Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = c.primary, modifier = Modifier.size(16.dp))
                }
                else -> {
                    val primary = properties[emphasis] != "secondary"
                    Surface(onClick = { a?.let(::dispatchAction) }, modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp), color = if (primary) c.primaryContainer else K.surface(),
                        border = BorderStroke(1.dp, if (primary) c.primary.copy(alpha = 0.35f) else K.hairline()),
                        shadowElevation = if (primary) 6.dp else 0.dp) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(l, fontWeight = FontWeight.SemiBold, color = if (primary) c.onPrimaryContainer else c.onSurface)
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ Kept components

    /** A person from the context graph: identity, how long you've known them, typed relationships, recent memories. */
    private object PersonCardC : A2uiComponent {
        override val name = "PersonCard"
        override val description = "A person: avatar, relationship, stats, relationship pills and recent facts"
        override val properties: List<A2uiProperty<*>> = listOf(personName, subtitle, stats, tags, items)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val n = properties.bind(personName) ?: ""
            val sub = properties.bind(subtitle)
            val rels = rows(properties.bind(tags)); val fs = rows(properties.bind(items))
            Shell(modifier) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(n, 52)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(n, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        if (!sub.isNullOrBlank()) Text(sub.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium, color = K.muted())
                    }
                }
                Hairline()
                Stats(rows(properties.bind(stats)))
                if (rels.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionLabel("Relationships")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            rels.forEach { r ->
                                val nm = "${r["name"] ?: ""}"
                                Pill(if (nm.isBlank()) "${r["label"]}" else "${r["label"]} · $nm", K.tint(nm.ifBlank { "${r["label"]}" }))
                            }
                        }
                    }
                }
                if (fs.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionLabel("Recent")
                        fs.forEach { r ->
                            DatedRow("${r["date"]}", "${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) })
                        }
                    }
                }
            }
        }
    }

    /** How two people are connected: a vertical chain of people joined by typed relationships. */
    private object PathViewC : A2uiComponent {
        override val name = "PathView"
        override val description = "A path through the context graph as a vertical chain"
        override val properties: List<A2uiProperty<*>> = listOf(title, meta, steps)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val s = rows(properties.bind(steps))
            Shell(modifier) {
                Header(Icons.Outlined.Hub, properties.bind(title) ?: "How you're connected", properties.bind(meta))
                Column {
                    s.forEachIndexed { i, step ->
                        val nm = "${step["name"]}"
                        if (i > 0) Row(Modifier.height(IntrinsicSize.Min)) {
                            Box(Modifier.width(40.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                Box(Modifier.width(2.dp).fillMaxHeight().background(K.hairline()))
                            }
                            Text("${step["edge"] ?: "mentioned together"}", style = MaterialTheme.typography.labelMedium, color = K.muted(),
                                modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(nm, 40)
                            Spacer(Modifier.width(14.dp))
                            Text(nm, style = MaterialTheme.typography.titleMedium, fontWeight = if (i == 0 || i == s.lastIndex) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }

    /** Open promises, each with a muted date, "Remind me" (→ agent preview, confirm first) and tap-for-source. */
    private object PromiseListC : A2uiComponent {
        override val name = "PromiseList"
        override val description = "Open commitments with a remind action"
        override val properties: List<A2uiProperty<*>> = listOf(title, meta, items)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val rs = rows(properties.bind(items))
            Shell(modifier) {
                Header(Icons.Outlined.TaskAlt, properties.bind(title) ?: "Open promises", properties.bind(meta), MaterialTheme.colorScheme.secondary)
                if (rs.isEmpty()) Text("Nothing open — you're clear.", style = MaterialTheme.typography.bodyMedium, color = K.muted())
                Column {
                    rs.forEachIndexed { i, r ->
                        if (i > 0) Hairline()
                        Row(Modifier.fillMaxWidth().clickable { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.Top) {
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

    /** What happened, as a dotted vertical timeline; tap a row to open its note. */
    private object TimelineC : A2uiComponent {
        override val name = "Timeline"
        override val description = "Dated facts on a vertical timeline, each linked to its note"
        override val properties: List<A2uiProperty<*>> = listOf(title, meta, items)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val rs = rows(properties.bind(items))
            Shell(modifier) {
                Header(Icons.Outlined.Schedule, properties.bind(title) ?: "Timeline", properties.bind(meta), MaterialTheme.colorScheme.tertiary)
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
                                Text("${r["text"]}", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }

    /** Money: header · hero total · stats · the purchases behind it (amount right-aligned). */
    private object MoneySummaryC : A2uiComponent {
        override val name = "MoneySummary"
        override val description = "Total spent, stats and the purchases behind it"
        override val properties: List<A2uiProperty<*>> = listOf(title, meta, hero, stats, items)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val rs = rows(properties.bind(items))
            Shell(modifier) {
                Header(Icons.Outlined.AccountBalanceWallet, properties.bind(title) ?: "Spending", properties.bind(meta))
                Text(properties.bind(hero) ?: "", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Stats(rows(properties.bind(stats)))
                Hairline()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rs.forEach { r ->
                        DatedRow("${r["date"]}", "${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }) {
                            Text("${r["amount"]}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    val components: List<A2uiComponent> = listOf(ColumnC, TextC, CardC, ButtonC, PersonCardC, PathViewC, PromiseListC, TimelineC, MoneySummaryC)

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
