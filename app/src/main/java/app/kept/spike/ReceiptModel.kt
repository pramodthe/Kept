package app.kept.spike

import android.os.SystemClock
import app.kept.core.ai.AiClient
import app.kept.core.ai.AiResult
import app.kept.core.ai.fillPrompt
import app.kept.core.time.DateResolver
import com.google.firebase.ai.annotations.Generable
import com.google.firebase.ai.annotations.Guide
import kotlinx.serialization.Serializable

// Receipt reading, used only by the B6 benchmark (documents use pipeline/DocModel.kt).

/** The receipt prompt, versioned. */
object ReceiptPrompts {
    const val RECEIPT_VERSION = "receipt.v1"

    fun receipt(ocrText: String): String = fillPrompt("""
        This is a photo the user saved in their private notes app, usually a receipt or a document.
        Use the image and the text read from it to fill the fields. Copy names and amounts exactly as printed.
        If a field is not visible, use null. Never invent values.

        Text read from the photo:
        {{ocr}}
    """, "ocr" to ocrText.take(3_000))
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

/** Receipt/document structuring with OCR text + the bitmap (on-device multimodal, design.md §6.1). */
suspend fun AiClient.receipt(ocrText: String, image: android.graphics.Bitmap): AiResult<ReceiptFields> {
    val t0 = SystemClock.elapsedRealtime()
    return onDevice(retry = AiClient.Retry.NONE) { m ->
        val prompt = com.google.firebase.ai.type.content { image(image); text(ReceiptPrompts.receipt(ocrText)) }
        val r = m.generateObject(ReceiptFields.firebaseAISchema(), prompt)
        val f = r.getObject() ?: ReceiptFields()
        // Dates are normalised on-device (design.md §9.2 principle): the model copies what is printed.
        val fixed = f.copy(date = DateResolver.normalizeDate(f.date) ?: f.date)
        AiResult(fixed, AiClient.sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
    }
}
