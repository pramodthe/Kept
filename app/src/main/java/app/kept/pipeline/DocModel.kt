package app.kept.pipeline

import android.os.SystemClock
import app.kept.core.ai.AiClient
import app.kept.core.ai.AiResult
import app.kept.core.ai.fillPrompt
import app.kept.core.time.DateResolver
import com.google.firebase.ai.annotations.Generable
import com.google.firebase.ai.annotations.Guide
import kotlinx.serialization.Serializable

// What document reading sends to Gemini Nano: the text and the image of a saved photo or document.

/** The document prompt, versioned. */
object DocPrompts {
    const val DOC_VERSION = "doc.v1"

    /** Documents and photos (receipts, clinic letters, tickets…): Nano sees the text and the image (first page for PDFs). */
    fun doc(ocrText: String): String = fillPrompt("""
        This is a photo or document the user saved in their private notes app: for example a receipt, a letter from a clinic,
        a prescription, a ticket, a bill or a warranty. Use the image and the text read from it to fill the fields.
        Copy names, amounts, dates and times exactly as printed. If a field is not there, use null. Never invent values.

        Text read from it:
        {{ocr}}
    """, "ocr" to ocrText.take(3_000))
}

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

/** Document or photo structuring (raw text + one bitmap, ONLY_ON_DEVICE). */
suspend fun AiClient.docFields(ocrText: String, image: android.graphics.Bitmap): AiResult<DocFields> {
    val t0 = SystemClock.elapsedRealtime()
    return onDevice { m ->
        val prompt = com.google.firebase.ai.type.content { image(image); text(DocPrompts.doc(ocrText)) }
        val r = m.generateObject(DocFields.firebaseAISchema(), prompt)
        val f = r.getObject() ?: DocFields()
        AiResult(f.copy(date = DateResolver.normalizeDate(f.date) ?: f.date), AiClient.sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
    }
}
