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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Kept's A2UI catalog (R30, design.md §14.1). A2UI surfaces are declarative JSON (v0.9: createSurface,
 * updateComponents, updateDataModel); this catalog maps each component name to native Compose UI.
 * The model never writes these values: [SurfaceCompiler] binds every value from the context graph.
 */
object KeptCatalog {
    const val ID = "https://kept.app/a2ui/catalogs/kept/v1"

    private val children = A2uiProperty.childList("children", true, "Child component ids, top to bottom")
    private val child = A2uiProperty.componentId("child", true, "The single child component id")
    private val text = A2uiProperty.dynamicString("text", true, "Text, or a data-model binding {\"path\": …}")
    private val variant = A2uiProperty.stringEnum("variant", listOf("title", "body", "caption", "quote"), false, "Text style")
    private val label = A2uiProperty.dynamicString("label", true, "Button label")
    private val action = A2uiProperty.action("action", true, "Event sent back to Kept when pressed")
    private val emphasis = A2uiProperty.stringEnum("emphasis", listOf("primary", "secondary"), false, "Button emphasis")
    private val personName = A2uiProperty.dynamicString("name", true, "Person's name")
    private val subtitle = A2uiProperty.dynamicString("subtitle", false, "How they relate to you")
    private val relations = A2uiProperty.dynamicStringList("relations", false, "Typed relationships, one per line")
    private val facts = A2uiProperty.dynamicStringList("facts", false, "Recent facts with dates")
    private val steps = A2uiProperty.dynamicStringList("steps", true, "Path: node, edge, node, edge, …")

    @Composable
    private fun A2uiComponentScope.Child(id: String, modifier: Modifier = Modifier) {
        when (val st = observeA2uiComponentState(A2uiComponentReference(id))) {
            is A2uiComponentState.Success -> A2uiComponent(st.component, modifier)
            is A2uiComponentState.Error -> Text("⚠ ${st.exception.message}", color = MaterialTheme.colorScheme.error)
            else -> Unit
        }
    }

    private object ColumnC : A2uiComponent {
        override val name = "Column"
        override val description = "Vertical stack of children"
        override val properties: List<A2uiProperty<*>> = listOf(children)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                properties.bindChildReferences(children).orEmpty().forEach { ref -> Child(ref.id) }
            }
        }
    }

    private object TextC : A2uiComponent {
        override val name = "Text"
        override val description = "A line or paragraph of text"
        override val properties: List<A2uiProperty<*>> = listOf(text, variant)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val t = properties.bind(text) ?: ""
            when (properties[variant]) {
                "title" -> Text(t, modifier, style = MaterialTheme.typography.titleLarge)
                "caption" -> Text(t, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                "quote" -> Text("“$t”", modifier, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic)
                else -> Text(t, modifier, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    private object CardC : A2uiComponent {
        override val name = "Card"
        override val description = "A card around one child"
        override val properties: List<A2uiProperty<*>> = listOf(child)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            Card(modifier.fillMaxWidth()) { Child(properties[child] ?: return@Card, Modifier.padding(16.dp)) }
        }
    }

    private object ButtonC : A2uiComponent {
        override val name = "Button"
        override val description = "A button that sends an event back to Kept"
        override val properties: List<A2uiProperty<*>> = listOf(label, action, emphasis)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val l = properties.bind(label) ?: ""
            val a = properties[action]
            if (properties[emphasis] == "secondary") OutlinedButton(onClick = { a?.let(::dispatchAction) }, modifier) { Text(l) }
            else Button(onClick = { a?.let(::dispatchAction) }, modifier) { Text(l) }
        }
    }

    /** A person from the context graph: name, how they relate to you, typed relationships, recent facts. */
    private object PersonCardC : A2uiComponent {
        override val name = "PersonCard"
        override val description = "A person from the context graph with relationships and recent facts"
        override val properties: List<A2uiProperty<*>> = listOf(personName, subtitle, relations, facts)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val n = properties.bind(personName) ?: ""
            val sub = properties.bind(subtitle)
            val rels = properties.bind(relations).orEmpty()
            val fs = properties.bind(facts).orEmpty()
            Card(modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(n, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    if (!sub.isNullOrBlank()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    if (rels.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rels.forEach { AssistChip(onClick = {}, label = { Text(it) }) }
                    }
                    if (fs.isNotEmpty()) {
                        HorizontalDivider()
                        fs.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
    }

    /** How two people are connected: alternating node / typed edge. */
    private object PathViewC : A2uiComponent {
        override val name = "PathView"
        override val description = "A path through the context graph: node, edge, node, …"
        override val properties: List<A2uiProperty<*>> = listOf(steps)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            val s = properties.bind(steps).orEmpty()
            FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                s.forEachIndexed { i, step ->
                    if (i % 2 == 0) AssistChip(onClick = {}, label = { Text(step, fontWeight = FontWeight.SemiBold) })
                    else Row(Modifier.padding(top = 14.dp)) {
                        Text("— $step —", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    val components: List<A2uiComponent> = listOf(ColumnC, TextC, CardC, ButtonC, PersonCardC, PathViewC)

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
                else -> Text("…", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
