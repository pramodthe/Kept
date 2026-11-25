package app.kept.ai

import com.google.firebase.ai.annotations.Generable
import com.google.firebase.ai.annotations.Guide
import kotlinx.serialization.Serializable

/**
 * On-device extraction schema (design.md §6.4). On-device structured output requires
 * @Generable data classes; KSP generates `Extraction.firebaseAISchema()`.
 */
@Serializable
@Generable(description = "People, things and facts extracted from one personal diary note")
data class Extraction(
    @Guide(description = "Every person, project, organization, place, health item, resource or topic mentioned")
    val entities: List<XEntity> = emptyList(),
    @Guide(description = "Facts stated in the note. Only include facts that are explicitly written.")
    val facts: List<XFact> = emptyList(),
    @Guide(description = "Relationships between people, places and organisations that the note states. Use \"me\" for the writer.")
    val relations: List<XRelation> = emptyList(),
) {
    companion object
}

@Serializable
@Generable(description = "An entity mentioned in the note")
data class XEntity(
    @Guide(description = "Name exactly as written in the note, e.g. 'Priya', 'Mum', 'Halcyon'")
    val name: String,
    @Guide(description = "One of: Person, Project, Organization, Place, HealthItem, Resource, Topic")
    val type: String,
    @Guide(description = "Relationship to the writer if stated, e.g. 'mother', 'friend', 'manager', 'doctor'")
    val relationship: String? = null,
) {
    companion object
}

@Serializable
@Generable(description = "One fact from the note, backed by an exact quote")
data class XFact(
    @Guide(description = "One of: Event, Decision, Commitment, Instruction, Feeling, Observation, Purchase")
    val type: String,
    @Guide(description = "Short neutral summary, at most 20 words")
    val summary: String,
    @Guide(description = "Names of entities involved, exactly as written in the note")
    val entities: List<String> = emptyList(),
    @Guide(description = "A short phrase copied EXACTLY, character for character, from the note that supports this fact")
    val quote: String,
    @Guide(description = "Date of the fact as YYYY-MM-DD if stated or inferable from the note date, else null")
    val date: String? = null,
    @Guide(description = "For a Commitment: when it is due, as written (e.g. 'Thursday', 'Sunday night'), else null")
    val due: String? = null,
    @Guide(description = "For a Decision: the reason given, else null")
    val reason: String? = null,
    @Guide(description = "high, medium or low")
    val confidence: String = "medium",
) {
    companion object
}

@Serializable
@Generable(description = "A structured reading of the user's question about their own diary")
data class ParsedQuery(
    @Guide(description = "Names of people, places, organizations or things in the question, exactly as written")
    val entities: List<String> = emptyList(),
    @Guide(description = "Start of the time range the question asks about, as YYYY-MM-DD, or null if none")
    val timeStart: String? = null,
    @Guide(description = "End of the time range the question asks about, as YYYY-MM-DD, or null if none")
    val timeEnd: String? = null,
    @Guide(description = "One of: recall_fact, recall_decision, people, commitments, money, period_summary")
    val intent: String = "recall_fact",
    @Guide(description = "2 to 6 important search words from the question, lowercase")
    val keywords: List<String> = emptyList(),
) {
    companion object
}

@Serializable
@Generable(description = "Patterns noticed across weeks of the user's redacted memory outline")
data class Reflection(
    @Guide(description = "2 to 5 observations, each supported by fact ids from the outline")
    val claims: List<Claim> = emptyList(),
) {
    companion object
}

@Serializable
@Generable(description = "One observation about the user's life")
data class Claim(
    @Guide(description = "A short headline for this observation, at most 6 words, in plain words. Keep tokens like [PERSON_n] unchanged.")
    val headline: String = "",
    @Guide(description = "One or two sentences addressed to the user as 'you'. Keep tokens like [PERSON_n] unchanged.")
    val text: String,
    @Guide(description = "Ids of the facts that support this observation, exactly as written in the outline, e.g. f12")
    val factRefs: List<String> = emptyList(),
) {
    companion object
}

@Serializable
@Generable(description = "One action the user asked Kept to take on their notes or to-dos")
data class AgentCall(
    @Guide(description = "One of: create_note, append_to_note, rename_note, trash_note, restore_note, add_action, complete_action, set_due_date, list_actions, search, none")
    val tool: String,
    @Guide(description = "Text to write: the note text, the text to append, or the to-do itself (e.g. 'Call Daniel'). Null if not needed.")
    val text: String? = null,
    @Guide(description = "Words identifying the EXISTING note or to-do this acts on (e.g. 'the Leeds note', 'call Daniel'). Null if not needed.")
    val target: String? = null,
    @Guide(description = "When, copied exactly as the user said it (e.g. 'Thursday at 6', 'tomorrow'). Never compute a date. Null if none.")
    val time: String? = null,
    @Guide(description = "A person named in the request, exactly as written, or null")
    val person: String? = null,
    @Guide(description = "New title for rename_note, else null")
    val title: String? = null,
    @Guide(description = "If the request is unclear, a short question to ask the user; else null")
    val clarification: String? = null,
) {
    companion object
}

@Serializable
@Generable(description = "Key fields of a receipt or document photo")
data class ReceiptFields(
    @Guide(description = "Shop or organisation name exactly as printed, or null")
    val merchant: String? = null,
    @Guide(description = "Date on the receipt as YYYY-MM-DD, or null")
    val date: String? = null,
    @Guide(description = "Total amount paid exactly as printed including currency symbol, e.g. '£24.00', or null")
    val total: String? = null,
    @Guide(description = "Short category: groceries, household, transport, eating out, health, bills, document, other")
    val category: String? = null,
    @Guide(description = "One short sentence describing what this is, e.g. 'Receipt for a desk lamp from Lighthouse Home Store'")
    val caption: String = "",
) {
    companion object
}

@Serializable
@Generable(description = "A typed relationship stated in the note (context graph edge)")
data class XRelation(
    @Guide(description = "Who or what the relationship is about, exactly as written in the note, or \"me\" for the writer")
    val subject: String,
    @Guide(description = "One of: family_of, partner_of, ex_partner_of, friend_of, colleague_of, manages, works_at, client_of, lives_in, owns, located_in, part_of")
    val predicate: String,
    @Guide(description = "For family_of: the subject's role, e.g. sister, mother, aunt, cousin. Otherwise null.")
    val qualifier: String? = null,
    @Guide(description = "The other side, exactly as written in the note, or \"me\" for the writer")
    val obj: String,
    @Guide(description = "A short phrase copied EXACTLY from the note that states this relationship")
    val quote: String,
) {
    companion object
}

@Serializable
@Generable(description = "Which helper should handle the user's message")
data class RouteDecision(
    @Guide(description = "One of: device, memory, health, save, general")
    val intent: String,
)

/** One camera for everything: Gemini Nano sorts the photo on the phone before anything else happens. */
@Serializable
@Generable(description = "What a photo mainly shows")
data class PhotoKind(
    @Guide(description = "One of: meal (food or a drink on a plate, in a bowl, a box or a cup, ready to eat), document (a receipt, letter, bill, ticket, form, label, screen or any page with writing), other (anything else)")
    val kind: String,
) {
    companion object
}

/**
 * Gemini Nano has no function calling on Android (Firebase AI Logic hybrid, on-device), so device actions use
 * structured output: one tool name plus flat, copied arguments. The validator resolves everything on the phone.
 */
@Serializable
@Generable(description = "One action to take on the user's Android phone")
data class DeviceIntent(
    @Guide(description = "One of: turn_on_flashlight, turn_off_flashlight, set_timer, set_alarm, show_alarms, create_calendar_event, read_calendar, find_free_time, create_contact, call, send_message, send_email, show_map, get_directions, open_wifi_settings, open_settings, control_media, set_volume, open_app, take_photo, open_website, search_in_app, none")
    val tool: String,
    @Guide(description = "The title of a calendar event, the subject of an email, what a timer or alarm is for, or what to search for. Null if none.")
    val title: String? = null,
    @Guide(description = "When, copied exactly as the user said it (e.g. 'tomorrow at 1pm', '6:30', 'Friday'). Never compute a date. Null if none.")
    val time: String? = null,
    @Guide(description = "How long, copied exactly as said (e.g. '10 minutes', '2 hours'). Null if none.")
    val duration: String? = null,
    @Guide(description = "A person's name, phone number or email address, exactly as written. Null if none.")
    val person: String? = null,
    @Guide(description = "The words of a text message or email body, exactly as the user wants them sent. Null if none.")
    val message: String? = null,
    @Guide(description = "A place, address or destination, or a web address or site name, exactly as written. Null if none.")
    val place: String? = null,
    @Guide(description = "open_settings: wifi, bluetooth, internet, volume, nfc, battery, display or location. control_media: play, pause, next or previous. set_volume: up, down, mute, unmute or max. get_directions: driving, walking, bicycling or transit. Null otherwise.")
    val option: String? = null,
    @Guide(description = "For open_app: the app's name. For search_in_app: the app or site to search. Null otherwise.")
    val app: String? = null,
    @Guide(description = "If the request is unclear, one short question to ask the user; else null")
    val clarification: String? = null,
)

/** What a saved photo or document is (Gemini Nano reads the text *and* the image, on the phone). Superset of ReceiptFields. */
@Serializable
@Generable(description = "What a saved photo or document is, and its key details")
data class DocFields(
    @Guide(description = "One of: receipt, medical, prescription, ticket, invoice, warranty, letter, id, photo, other")
    val type: String = "other",
    @Guide(description = "Shop, clinic, company or organisation name exactly as printed, or null")
    val merchant: String? = null,
    @Guide(description = "The date printed on it as YYYY-MM-DD, or null")
    val date: String? = null,
    @Guide(description = "Total amount paid exactly as printed including currency symbol, e.g. '£24.00', or null")
    val total: String? = null,
    @Guide(description = "An appointment, test, departure or deadline it mentions, copied exactly as printed with its date and time (e.g. 'Blood test: Thursday 4 December 2026 at 9:15'), or null")
    val appointment: String? = null,
    @Guide(description = "One short sentence saying what this is, e.g. 'Receipt for a kettle from Argos' or 'Clinic letter about a blood test'")
    val caption: String = "",
) {
    companion object
}

/** A meal photo (or a typed meal), analysed by Gemini: what's on the plate and its nutrition (task 54). */
@Serializable
@Generable(description = "The food in a photo of a meal, with estimated nutrition")
data class FoodAnalysis(
    @Guide(description = "true if the photo shows food or drink someone is about to eat; false otherwise")
    val isFood: Boolean = true,
    @Guide(description = "A short name for the meal, e.g. 'Pepperoni pizza, 2 slices' or 'Porridge with banana'")
    val dish: String = "",
    @Guide(description = "Each food or drink visible, with its estimated portion and nutrition")
    val items: List<FoodItem> = emptyList(),
    @Guide(description = "Total energy in kcal for everything in the photo")
    val kcal: Int = 0,
    @Guide(description = "A realistic lower bound for the total kcal, allowing for hidden oil, sauces and portion size")
    val kcalLow: Int = 0,
    @Guide(description = "A realistic upper bound for the total kcal")
    val kcalHigh: Int = 0,
    @Guide(description = "Total protein in grams") val proteinG: Double = 0.0,
    @Guide(description = "Total carbohydrate in grams") val carbsG: Double = 0.0,
    @Guide(description = "Total fat in grams") val fatG: Double = 0.0,
    @Guide(description = "Total fibre in grams") val fiberG: Double = 0.0,
    @Guide(description = "Total sugars in grams") val sugarG: Double = 0.0,
    @Guide(description = "Total sodium in milligrams") val sodiumMg: Int = 0,
    @Guide(description = "high, medium or low: how sure the estimate is, given what the photo shows")
    val confidence: String = "medium",
    @Guide(description = "One short, neutral sentence about this meal's nutrition, e.g. 'High in protein; most of the fat is from the cheese.' No advice about weight or medical conditions.")
    val note: String = "",
) {
    companion object
}

@Serializable
@Generable(description = "One food or drink in the meal")
data class FoodItem(
    @Guide(description = "Food name, e.g. 'pepperoni pizza'") val name: String,
    @Guide(description = "The portion in everyday words, e.g. '2 slices', '1 cup', '1 medium'") val portion: String = "",
    @Guide(description = "Estimated weight in grams") val grams: Int = 0,
    @Guide(description = "Estimated energy in kcal") val kcal: Int = 0,
) {
    companion object
}
