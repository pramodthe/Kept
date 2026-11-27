package app.kept.ui

import androidx.compose.ui.semantics.Role
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AlarmAdd
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.produceState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.kept.AppGraph
import app.kept.data.Note
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ---------------------------------------------------------------- one way in

/**
 * The front door: one box for everything. Say or type anything (something to keep, a question, a thing for the phone
 * to do) or add a photo; Kept works out where it goes. Sits at the top of Home.
 */
@Composable
fun TellBox(hint: String, onSend: (String) -> Unit, onListen: () -> Unit, photos: PhotoTaker, onDraftChange: (String) -> Unit = {}) {
    val t = LocalTokens.current
    var draft by rememberSaveable { mutableStateOf("") }
    fun send() { val s = draft.trim(); if (s.isNotEmpty()) { draft = ""; onSend(s) } }
    // The one dark, bold thing on the screen: the way in. Everything else on Home is light.
    // Ink, with the mascot's colours glowing out from behind it (violet under the mascot, blue and pink at the far corner).
    Column(Modifier.fillMaxWidth().shadow(22.dp, CardRadius, ambientColor = Color(0x333D6BFF), spotColor = Color(0x448B5CF6))
        .clip(CardRadius).background(t.ink).drawBehind {
            drawRect(Brush.radialGradient(listOf(Fur.violet.copy(alpha = 0.55f), Color.Transparent), center = Offset(36.dp.toPx(), 34.dp.toPx()), radius = 150.dp.toPx()))
            drawRect(Brush.radialGradient(listOf(Fur.blue.copy(alpha = 0.45f), Color.Transparent), center = Offset(size.width, size.height), radius = 190.dp.toPx()))
            drawRect(Brush.radialGradient(listOf(Fur.pink.copy(alpha = 0.22f), Color.Transparent), center = Offset(size.width * 0.62f, 0f), radius = 120.dp.toPx()))
        }
        .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Mascot(54.dp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f).heightIn(min = 28.dp), contentAlignment = Alignment.CenterStart) {
                if (draft.isEmpty()) Text("Tell Kept anything…", style = MaterialTheme.typography.titleLarge, color = Color.White.copy(alpha = 0.92f))
                BasicTextField(draft, { draft = it; onDraftChange(it) }, Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.titleLarge.copy(color = Color.White),
                    cursorBrush = SolidColor(Color.White), maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(hint, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.62f), modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(8.dp))
            AttachButton(photos, onDark = true)
            Spacer(Modifier.width(8.dp))
            if (draft.isBlank()) RoundTool(Icons.Outlined.Mic, "Speak to Kept", onDark = true, onClick = onListen)
            else RoundTool(Icons.Outlined.ArrowUpward, "Send", solid = true, onDark = true) { send() }
        }
    }
}

@Composable
fun RoundTool(icon: ImageVector, label: String, size: Dp = 40.dp, solid: Boolean = false, active: Boolean = false, onDark: Boolean = false, onClick: () -> Unit) {
    val t = LocalTokens.current
    // On the dark box: translucent white discs, and a white one for Send.
    val bg = when { onDark && solid -> Color.White; onDark -> Color.White.copy(alpha = 0.14f); solid -> t.ink; active -> t.link; else -> t.fill }
    val fg = when { onDark && solid -> t.ink; onDark -> Color.White; solid || active -> t.inkLabel; else -> t.text }
    Box(Modifier.size(size).clip(CircleShape).background(bg).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = fg, modifier = Modifier.size(20.dp))
    }
}

/** Something added to the conversation from outside it: a photo (sorted on the phone) or a file. */
sealed interface Attach {
    /** Words from the Home box or a suggestion. [id] makes the same words sent twice two requests. */
    data class Say(val text: String, val id: Long = System.nanoTime()) : Attach
    data class Photo(val path: String) : Attach
    data class Doc(val uri: Uri, val mime: String?) : Attach
    /** "Remind me" on a suggestion: a to-do with a reminder, shown for Confirm. [at] is an ISO local date-time. */
    data class Remind(val text: String, val at: String, val briefKey: String? = null) : Attach
    /** "Add to calendar" on a suggestion: the calendar event, shown for Confirm. */
    data class Event(val title: String, val at: String, val briefKey: String? = null) : Attach
    /** "Ask about this": a note or a Reflect insight pinned to the conversation, so questions are answered from it. */
    data class About(val focus: app.kept.retrieval.Focus, val id: Long = System.nanoTime()) : Attach

    companion object {
        /**
         * A suggestion's one tap ("ask:<words>", "remind:<at>", "calendar:<at>|<title>") as a request for the conversation.
         * [briefKey] is marked done only once the user confirms there; Cancel leaves the suggestion where it was.
         */
        fun ofAct(act: String, title: String, briefKey: String?): Attach? = when {
            act.startsWith("ask:") -> Say(act.removePrefix("ask:"))
            act.startsWith("remind:") -> Remind(title, act.removePrefix("remind:"), briefKey)
            act.startsWith("calendar:") -> act.removePrefix("calendar:").split('|', limit = 2).let { p -> Event(p.getOrElse(1) { title }, p[0], briefKey) }
            else -> null
        }

        /** Remind me and Add to calendar wait for Confirm; anything else (a photo, a message) just waits till tomorrow. */
        fun waitsForConfirm(act: String) = act.startsWith("remind:") || act.startsWith("calendar:")
    }
}

/** Camera, photo library or a file. Every photo goes through the same on-phone sorting. */
class PhotoTaker(val camera: () -> Unit, val gallery: () -> Unit, val file: () -> Unit)

@Composable
fun rememberPhotoTaker(onPhoto: (File) -> Unit, onFile: (Uri, String?) -> Unit): PhotoTaker {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Saveable: the camera app can push Kept out of memory while it's open.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending?.let(::File); pending = null
        if (f != null) { if (ok && f.length() > 0) onPhoto(f) else f.delete() }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val f = newPhoto(ctx)
            val ok = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } } }.isSuccess
            }
            if (ok) onPhoto(f) else f.delete()
        }
    }
    val doc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) onFile(uri, ctx.contentResolver.getType(uri))
    }
    return remember {
        PhotoTaker(
            camera = { val f = newPhoto(ctx); pending = f.absolutePath; camera.launch(FileProvider.getUriForFile(ctx, "app.kept.files", f)) },
            gallery = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            file = { doc.launch(arrayOf("application/pdf", "image/*")) },
        )
    }
}

private fun newPhoto(ctx: android.content.Context) = File(File(ctx.filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.jpg")

@Composable
fun AttachButton(photos: PhotoTaker, size: Dp = 40.dp, onDark: Boolean = false) {
    var menu by remember { mutableStateOf(false) }
    Box {
        RoundTool(Icons.Outlined.PhotoCamera, "Add a photo", size, onDark = onDark) { menu = true }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Take a photo") }, leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null) }, onClick = { menu = false; photos.camera() })
            DropdownMenuItem(text = { Text("Choose a photo") }, leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, null) }, onClick = { menu = false; photos.gallery() })
            DropdownMenuItem(text = { Text("Add a document") }, leadingIcon = { Icon(Icons.Outlined.Description, null) }, onClick = { menu = false; photos.file() })
        }
    }
}

// ---------------------------------------------------------------- "Kept it"

/** Something the user told Kept to keep: saved at once as a note, then shown with what Kept learned from it. */
class SavedTurn(val noteId: Long, val text: String, val photoPath: String? = null, val sortedBy: String? = null, val reading: Boolean = photoPath != null) {
    var undone by mutableStateOf(false)
}

/** A photo Gemini Nano couldn't sort: the user says what it is. */
class PhotoChoice(val file: File) { var picked by mutableStateOf(false) }

@Composable
fun SavedCard(s: SavedTurn, graph: AppGraph, onOpenNote: (Long) -> Unit, onAskInstead: (() -> Unit)?, onAsk: (String) -> Unit) {
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    val facts by remember(s.noteId) { graph.db.graph().observeFactsForNote(s.noteId).map { fs -> fs.filterNot { app.kept.extract.FactText.isEmpty(it.summary) } } }
        .collectAsState(initial = emptyList())
    val links by remember(s.noteId) { graph.db.graph().observeEntitiesForNote(s.noteId) }.collectAsState(initial = emptyList())
    val self by produceState<Long?>(null) { value = graph.db.graph().selfEntity()?.id }
    val note by remember(s.noteId) { graph.db.notes().observe(s.noteId) }.collectAsState(initial = null)
    val doc by remember(s.noteId) { graph.db.docs().observe(s.noteId) }.collectAsState(initial = null)
    val working = note != null && note?.status != Note.Status.PROCESSED && note?.status != Note.Status.FAILED
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false).softCard(t).padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(if (s.undone) t.fill else t.ok), contentAlignment = Alignment.Center) {
                    Icon(if (s.undone) Icons.AutoMirrored.Outlined.Undo else Icons.Outlined.Check, null, tint = if (s.undone) t.muted else t.inkLabel, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(when {
                    s.undone -> "Removed"
                    doc != null -> "Kept your ${doc!!.type.takeUnless { it == "other" || it == "photo" } ?: "photo"}"
                    s.photoPath != null -> "Kept your photo"
                    s.reading -> "Kept your document"
                    else -> "Kept it"
                }, style = MaterialTheme.typography.titleSmall)
            }
            if (s.photoPath == null && s.text.isNotBlank()) Text("“${s.text}”", style = MaterialTheme.typography.bodyLarge)
            when {
                s.undone -> Text("Nothing was kept.", style = MaterialTheme.typography.bodyMedium, color = t.muted)
                doc != null -> doc!!.let { d ->
                    Text(listOfNotNull(d.title, d.merchant?.takeIf { !d.title.contains(it, ignoreCase = true) }, d.total).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                    d.appointmentAt?.let { at ->
                        Text("Mentions ${d.appointmentWhat ?: "an appointment"}, ${at.replace('T', ' ').take(16)}", style = MaterialTheme.typography.bodySmall, color = t.link)
                    }
                }
                facts.isNotEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // What the on-device model did with it: the people and things it's now linked to in memory, and any
                    // promise in it. Nano's one-line summaries only when there's neither (the user's own words are above).
                    val names = links.filter { it.entityId != self }.distinctBy { it.entityId }
                        .sortedBy { if (it.type == "person") 0 else 1 }.take(5)
                    val promise = facts.firstOrNull { it.type == "Commitment" }
                    if (names.isNotEmpty()) {
                        Text("Linked in your memory to", style = MaterialTheme.typography.labelMedium, color = t.muted)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            names.forEach { e ->
                                Text(e.name.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge, color = t.link,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(t.link.copy(alpha = 0.10f)).padding(horizontal = 10.dp, vertical = 4.dp))
                            }
                        }
                    }
                    promise?.let { Text("To do: " + app.kept.genui.BriefRules.tidy(it.summary), style = MaterialTheme.typography.bodyMedium) }
                    if (names.isEmpty() && promise == null) {
                        Text("What Kept learned", style = MaterialTheme.typography.labelMedium, color = t.muted)
                        facts.take(3).forEach { f ->
                            Row(verticalAlignment = Alignment.Top) {
                                Box(Modifier.padding(top = 8.dp).size(5.dp).clip(CircleShape).background(t.link)); Spacer(Modifier.width(8.dp))
                                Text(app.kept.extract.FactText.clean(f.summary), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                working || note == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
                    Text(if (s.reading) "Reading it on this phone…" else "Organising it on this phone…", style = MaterialTheme.typography.bodySmall, color = t.muted)
                }
                else -> Text("Saved in your notes.", style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
            if (!s.undone) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // A promise or plan in what was said: one tap turns it into a reminder.
                facts.firstOrNull { it.type == "Commitment" }?.let { f ->
                    TellChip(Icons.Outlined.AlarmAdd, "Remind me") { onAsk("Remind me to " + app.kept.genui.BriefRules.tidy(f.summary).replaceFirstChar { it.lowercase() }) }
                }
                TellChip(Icons.Outlined.OpenInNew, "Open") { onOpenNote(s.noteId) }
                TellChip(Icons.AutoMirrored.Outlined.Undo, "Undo") { scope.launch { graph.notes.discard(s.noteId); s.undone = true } }
                onAskInstead?.let { TellChip(Icons.Outlined.Search, "I was asking") { scope.launch { graph.notes.discard(s.noteId); s.undone = true; it() } } }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.PhoneAndroid, null, tint = t.faint, modifier = Modifier.size(13.dp)); Spacer(Modifier.width(6.dp))
                Text(s.sortedBy ?: "Kept on this phone. Nothing left it.", style = MaterialTheme.typography.labelSmall, color = t.faint)
            }
        }
    }
}

/** Gemini Nano couldn't look at the photo: two plain choices. */
@Composable
fun PhotoChoiceCard(c: PhotoChoice, onMeal: () -> Unit, onKeep: () -> Unit) {
    val t = LocalTokens.current
    if (c.picked) return
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false).softCard(t).padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("What is this photo?", style = MaterialTheme.typography.bodyLarge)
            Text("Gemini Nano on this phone couldn't look just now.", style = MaterialTheme.typography.bodySmall, color = t.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TellChip(Icons.Outlined.Restaurant, "A meal: count the calories") { c.picked = true; onMeal() }
                TellChip(Icons.Outlined.Check, "Something to keep") { c.picked = true; onKeep() }
            }
        }
    }
}

@Composable
fun TellChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.clip(RoundedCornerShape(50)).background(t.fill).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = t.text, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
