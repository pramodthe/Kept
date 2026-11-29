package app.kept.capture

import android.os.SystemClock
import app.kept.core.ai.AiClient
import app.kept.core.ai.AiResult
import app.kept.core.ai.fillPrompt
import com.google.firebase.ai.annotations.Generable
import com.google.firebase.ai.annotations.Guide
import kotlinx.serialization.Serializable

// What photo sorting sends to Gemini Nano: one camera for everything, sorted on the phone first.

/** The photo-sorting prompt, versioned. */
object PhotoPrompts {
    const val PHOTO_KIND_VERSION = "photokind.v1"

    /** Sorts a photo on the phone: a meal goes to the health agent, anything else is kept as a note. */
    fun photoKind(): String = fillPrompt("""
        Look at this photo and say what it mainly shows.
        - meal: food or a drink someone is about to eat or has just eaten (a plate, a bowl, a takeaway box, a snack, a coffee).
        - document: a receipt, letter, bill, ticket, form, prescription, label, screenshot or any page where the writing matters.
        - other: anything else (people, places, things, pets).
    """)
}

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
 * What a photo shows, decided by Gemini Nano on the phone (ONLY_ON_DEVICE), so only meals go on to the cloud:
 * receipts, letters and everything else never leave the phone.
 */
suspend fun AiClient.photoKind(photo: android.graphics.Bitmap): AiResult<PhotoKind> {
    val t0 = SystemClock.elapsedRealtime()
    return onDevice { m ->
        val c = com.google.firebase.ai.type.content { image(photo); text(PhotoPrompts.photoKind()) }
        val r = m.generateObject(PhotoKind.firebaseAISchema(), c)
        AiResult(r.getObject() ?: PhotoKind("other"), AiClient.sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
    }
}
