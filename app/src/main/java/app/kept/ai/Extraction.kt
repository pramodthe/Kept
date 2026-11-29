package app.kept.ai

import com.google.firebase.ai.annotations.Generable
import com.google.firebase.ai.annotations.Guide
import kotlinx.serialization.Serializable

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
    @Guide(description = "One of: turn_on_flashlight, turn_off_flashlight, set_timer, set_alarm, show_alarms, create_calendar_event, read_calendar, find_free_time, create_contact, call, send_message, send_email, show_map, get_directions, open_wifi_settings, open_settings, control_media, set_volume, open_app, take_photo, open_website, search_in_app, vibrate_phone, ring_phone, set_ringer_mode, battery_status, dismiss_alarm, snooze_alarm, record_video, play_music, share_text, copy_text, lookup_contact, set_flashlight_brightness, do_not_disturb, set_brightness, set_auto_rotate, move_calendar_event, delete_calendar_event, share_location, none")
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
    @Guide(description = "open_settings: wifi, bluetooth, internet, volume, nfc, battery, display or location. control_media: play, pause, next or previous. set_volume: up, down, mute, unmute or max. get_directions: driving, walking, bicycling or transit. Null otherwise. set_ringer_mode: ring, vibrate or silent. do_not_disturb and set_auto_rotate: on or off. set_brightness: up, down, max, min or a percentage. set_flashlight_brightness: low, medium, high, brighter, dimmer or a percentage. lookup_contact: number or email.")
    val option: String? = null,
    @Guide(description = "For open_app: the app's name. For search_in_app: the app or site to search. For play_music: the music app, if said. Null otherwise.")
    val app: String? = null,
    @Guide(description = "For set_volume: which sound, one of media, ringtone, alarm or notification. Null if not said.")
    val sound: String? = null,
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
