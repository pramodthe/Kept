package app.kept.agent

import android.os.SystemClock
import app.kept.core.ai.AiClient
import app.kept.core.ai.AiResult
import app.kept.core.ai.fillPrompt
import com.google.firebase.ai.annotations.Generable
import com.google.firebase.ai.annotations.Guide
import kotlinx.serialization.Serializable

// What the router sends to Gemini Nano, for messages its rules can't place.

/** The router's prompt, versioned. */
object RouterPrompts {
    const val ROUTE_VERSION = "route.v4"

    /**
     * Router (spec/agent-architecture.md §3.1): only for messages the rules could not place. [withSave] false leaves out
     * `save`, for a message that is a request or a question (asked again when Nano chose `save` for one).
     */
    fun route(message: String, withSave: Boolean = true): String = fillPrompt("""
        Kept is a private assistant on the user's phone. Decide which helper should handle this message.
        - device: the user wants the phone to DO something now: alarm, timer, flashlight, calendar, call, text, email, maps, directions, settings, music, volume, open an app, take a photo.
        - memory: the user ASKS about their OWN life: their notes, people they know, what they did, said, decided, bought or promised, or plans they made.
        - health: the user's own food, calories, diet, weight, steps, exercise or fitness.{{save}}
        - general: anything else: facts about the world, explanations, advice, writing help, maths, jokes, chit-chat.

        Message: {{message}}
    """, "message" to message, "save" to if (withSave) "\n- save: the user TELLS Kept something about their life to keep, and asks nothing: a fact, a plan, what happened, a promise, a number, where they put something. Never a request or a command." else "")
}

@Serializable
@Generable(description = "Which helper should handle the user's message")
data class RouteDecision(
    @Guide(description = "One of: device, memory, health, save, general")
    val intent: String,
)

/** Router (raw message, so ONLY_ON_DEVICE): device | memory | health | save | general. */
suspend fun AiClient.route(message: String, withSave: Boolean = true): AiResult<RouteDecision> {
    val t0 = SystemClock.elapsedRealtime()
    return onDevice { m ->
        val r = m.generateObject(RouteDecision.firebaseAISchema(), RouterPrompts.route(message, withSave))
        AiResult(r.getObject() ?: RouteDecision("memory"), AiClient.sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
    }
}
