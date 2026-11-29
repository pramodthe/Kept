package app.kept.agent.device

import android.os.SystemClock
import app.kept.core.ai.AiClient
import app.kept.core.ai.AiException
import app.kept.core.ai.AiResult
import app.kept.core.ai.Source
import app.kept.core.ai.fillPrompt
import app.kept.core.privacy.CloudPayload
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.annotations.Generable
import com.google.firebase.ai.annotations.Guide
import com.google.firebase.ai.type.GenerativeBackend
import kotlinx.serialization.Serializable

// What the device agent sends to Gemini: structured output from Nano on the phone, or function calling in the cloud.

/** The device agent's prompts, versioned. */
object DevicePrompts {
    const val DEVICE_VERSION = "device.v4"

    /** Device actions with Gemini Nano (structured output). Times and durations are copied, never computed. */
    fun device(request: String, today: String): String = fillPrompt("""
        You turn ONE request into an action on the user's Android phone. Today is {{today}}.
        Tools:
        - turn_on_flashlight / turn_off_flashlight: the torch or light.
        - set_timer: a countdown. duration = how long.
        - set_alarm: an alarm clock. time = when; title = what it is for.
        - show_alarms: open the alarms list.
        - create_calendar_event: title, time (when it starts), duration, place.
        - read_calendar: what is on a day. time = the day.
        - find_free_time: free gaps on a day. time = the day; duration = how long.
        - create_contact: person = the name; message = phone number or email if given.
        - call: person = who to call.
        - send_message: a text message. person = who; message = the words to send.
        - send_email: person = who; title = subject; message = body.
        - show_map: place = what to show.
        - get_directions: place = destination; option = driving, walking, bicycling or transit.
        - open_wifi_settings; open_settings: option = which panel.
        - control_media: option = play, pause, next or previous.
        - set_volume: option = up, down, mute, unmute or max; sound = media, ringtone, alarm or notification.
        - open_app: app = the app's name.
        - take_photo.
        - open_website: place = the web address or the site's name; option = the browser, if said.
        - search_in_app: search inside an app or site. app = which one (YouTube, Spotify, Amazon, Google, "web"…); title = what to search for.
        - vibrate_phone: make the phone buzz. duration = how long, if said.
        - ring_phone: ring loudly so the user can find the phone.
        - set_ringer_mode: option = ring, vibrate or silent.
        - battery_status: how much battery is left, whether it is charging.
        - dismiss_alarm: turn off an alarm. time = which one, if said. snooze_alarm: snooze the ringing alarm; duration = how long.
        - record_video: open the camera for a video.
        - play_music: title = the song, artist, album or playlist; app = the music app, if said.
        - share_text: share some words through another app. message = what to share ("that" for your last answer); person = who, if said.
        - copy_text: message = what to copy ("that" for your last answer).
        - lookup_contact: person = whose details; option = number or email.
        - set_flashlight_brightness: option = low, medium, high, brighter, dimmer or a percentage.
        - do_not_disturb: option = on or off; time = until when, if said.
        - set_brightness: screen brightness. option = up, down, max, min or a percentage.
        - set_auto_rotate: option = on or off.
        - move_calendar_event: an event already in the calendar. title = which event; time = the new time.
        - delete_calendar_event: title = which event; time = which day, if said.
        - share_location: person = who to send the user's location to.
        - none: the request is not something to do on the phone.
        Asking or telling a person something ("ask Rosa if…", "tell Tom…", "let Priya know…") is send_message, never a calendar tool.
        Copy names, places, times, durations and message words exactly as the user wrote them. Never compute dates.

        Request: {{request}}
    """, "request" to request, "today" to today)

    /** The cloud fallback for device commands: native function calling over a redacted request. */
    fun deviceCloudSystem(today: String) = "You control the user's Android phone through the given functions. Today is $today. " +
        "Call exactly one function for the request. Copy names (including tokens like [PERSON_1]), places, times, durations and message words " +
        "exactly as written; never compute dates (copy phrases like 'tomorrow at 1pm' as they are)."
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

/** Device action with Gemini Nano (raw request, ONLY_ON_DEVICE): structured output stands in for function calling. */
suspend fun AiClient.deviceIntent(request: String, today: String): AiResult<DeviceIntent> {
    val t0 = SystemClock.elapsedRealtime()
    return onDevice { m ->
        val r = m.generateObject(DeviceIntent.firebaseAISchema(), DevicePrompts.device(request, today))
        AiResult(r.getObject() ?: DeviceIntent("none"), AiClient.sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
    }
}

/**
 * Cloud function calling (Firebase AI Logic, ONLY_IN_CLOUD): the redacted request plus the device tool declarations.
 * Returns the first function call's name and string arguments (tokens like [PERSON_1] are restored by the caller).
 */
suspend fun AiClient.deviceCloud(payload: CloudPayload, declarations: List<com.google.firebase.ai.type.FunctionDeclaration>, system: String): AiResult<Pair<String, Map<String, String>>?> {
    val t0 = SystemClock.elapsedRealtime()
    suspend fun run(modelName: String): com.google.firebase.ai.type.GenerateContentResponse =
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            tools = listOf(com.google.firebase.ai.type.Tool.functionDeclarations(declarations)),
            toolConfig = com.google.firebase.ai.type.ToolConfig(com.google.firebase.ai.type.FunctionCallingConfig.any()),
            systemInstruction = com.google.firebase.ai.type.content { text(system) },
        ).generateContent(payload.text)
    try {
        val r = cloudWithFallback({ e ->
            val m = e.message.orEmpty().lowercase()
            "high demand" in m || "overloaded" in m || "unavailable" in m || "503" in m
        }) { run(it) }
        val call = r.functionCalls.firstOrNull()?.let { fc ->
            fc.name to fc.args.mapValues { (_, v) -> (v as? kotlinx.serialization.json.JsonPrimitive)?.content ?: v.toString() }
        }
        return AiResult(call, Source.IN_CLOUD, SystemClock.elapsedRealtime() - t0)
    } catch (e: AiException) { throw e } catch (e: Exception) { throw AiException(AiClient.classify(e), e) }
}
