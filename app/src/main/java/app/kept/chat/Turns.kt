package app.kept.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.kept.agent.device.DeviceResult
import app.kept.agent.device.Understanding
import app.kept.agent.general.GeneralAgent
import app.kept.agent.tasks.AgentOutcome
import app.kept.health.Health
import app.kept.health.HealthMath
import app.kept.retrieval.AskOutcome
import java.io.File

/*
 * The conversation's state: one Turn per message, with Kept's side filled in by whichever agent handled it.
 * Every property is Compose state, so a card redraws as its work finishes.
 */

/** One exchange in the conversation. Kept's side fills in as the work finishes. */
class Turn(val question: String, photo: String? = null, val at: Long = System.currentTimeMillis()) {
    /** A photo the user added (shown in their bubble); moves with the file when a meal goes to the food folder. */
    var photo by mutableStateOf(photo)
    /** The device agent's question this message answers ("What time?"), if it is a reply to one. */
    var answersQuestion: String? = null
    /** The Home suggestion this turn came from: marked done when the user confirms (Cancel keeps the suggestion). */
    var briefKey: String? = null
    /** Told, not asked: what Kept kept. */
    var saved by mutableStateOf<SavedTurn?>(null)
    var choice by mutableStateOf<PhotoChoice?>(null)
    var busy by mutableStateOf(true)
    var status by mutableStateOf("Searching your notes on this phone")
    var outcome by mutableStateOf<AskOutcome?>(null)
    var screen by mutableStateOf<app.kept.genui.GenUiEngine.Screen?>(null)
    var agent by mutableStateOf<AgentOutcome?>(null)
    var auditId by mutableStateOf<Long?>(null)
    var undone by mutableStateOf(false)
    var done by mutableStateOf<String?>(null)
    /** What memory learned from something the user told Kept, as sentences ("You work at a construction company"). */
    var learned by mutableStateOf<List<String>>(emptyList())
    /** While memory is still learning from what the user told Kept, or if it couldn't yet: a line saying so. */
    var learning by mutableStateOf<String?>(null)
    /** True once a form in this turn's card was submitted; false again if it failed and came back to fix. */
    var formSent = false
    /** Set when the router sent this turn to the device agent or the general agent. */
    var device by mutableStateOf<DeviceTurn?>(null)
    var general by mutableStateOf<GeneralTurn?>(null)
    var health by mutableStateOf<HealthTurn?>(null)
    /** The second and later steps when one message became several phone commands. */
    val moreDevices = androidx.compose.runtime.mutableStateListOf<DeviceTurn>()
    /** The user's verdict on this answer: "up", "down" or null. */
    var feedback by mutableStateOf<String?>(null)
    /** After a thumbs-down: the stored facts the answer relied on, each with whether it is still current. */
    var factsUsed by mutableStateOf<List<Pair<String, Boolean>>?>(null)
    /** Loaded from the saved conversation: shown as it was, with citations opening their notes. */
    var restored = false
    /** "Asking about: …" — where a note or insight was pinned; drawn as a marker in the stream, not a question. */
    var marker: String? = null
    /** A saved turn's one-line record of what can't come back live (a phone command, a health answer…). */
    var pastReply: String? = null
    var pastFoot: String? = null
    /** Summarise / rewrite / translate / proofread a text (a pinned note, Kept's last result, or text after a colon). */
    var task by mutableStateOf<TaskTurn?>(null)
    /** Part of the debug catalogue tour ([CatalogTour]): shown, never saved. */
    var tour = false
}

/** A text task in the conversation: what was asked, on which text, and the result once it's written. */
class TaskTurn(val request: app.kept.agent.tasks.TextTask.Request, val source: String, val of: String) {
    var result by mutableStateOf<app.kept.agent.tasks.TextTaskAgent.Result?>(null)
    var working by mutableStateOf(false)
}

/** The one conversation: kept in memory while the app runs and saved on the phone ([ConversationStore]). */
object Conversation { val turns = mutableStateListOf<Turn>() }

/** A device turn in the conversation: what was understood, and what happened. */
class DeviceTurn(val request: String) {
    /** "Step 2 of 3" when one message became several commands. */
    var step by mutableStateOf<String?>(null)
    var understanding by mutableStateOf<Understanding?>(null)
    var result by mutableStateOf<DeviceResult?>(null)
    var auditId by mutableStateOf<Long?>(null)
    var undone by mutableStateOf(false)
    /** Set when Undo couldn't put things back, e.g. Android keeps the alarm volume above a minimum. */
    var undoFailed by mutableStateOf(false)
    var working by mutableStateOf(false)
    var cancelled by mutableStateOf(false)
}

/** A general-agent turn: the on-device answer, and the cloud answer if the user asked for it. */
class GeneralTurn(val message: String) {
    var reply by mutableStateOf<GeneralAgent.Reply?>(null)
    /** The web search's answer (or why it failed), once the user tapped Search. */
    var web by mutableStateOf<GeneralAgent.Reply?>(null)
    var webBusy by mutableStateOf(false)
    /** The search panel is open: it shows exactly what will be searched before anything is sent. */
    var webOpen by mutableStateOf(false)
    /** Names from the user's notes they chose to include in the search (entity ids). */
    var include by mutableStateOf(setOf<Long>())
}

/** Something the user told Kept to keep: saved at once as a note, then shown with what Kept learned from it. */
class SavedTurn(val noteId: Long, val text: String, val photoPath: String? = null, val sortedBy: String? = null, val reading: Boolean = photoPath != null) {
    var undone by mutableStateOf(false)
}

/** A photo Gemini Nano couldn't sort: the user says what it is. */
class PhotoChoice(val file: File) { var picked by mutableStateOf(false) }

/** A health turn: the answer from the user's own logs, or a meal or weight being logged. */
class HealthTurn(val request: app.kept.health.HealthRequest) {
    var text by mutableStateOf<String?>(null)
    var day by mutableStateOf<HealthMath.Day?>(null)
    var outcome by mutableStateOf<Health.Outcome?>(null)
    var weightId by mutableStateOf<Long?>(null)
    var undone by mutableStateOf(false)
    var logged by mutableStateOf<String?>(null)
    /** True when Gemini Nano wrote the answer (over the health log); false when code did. */
    var byModel by mutableStateOf(false)
}
