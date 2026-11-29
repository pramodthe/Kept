package app.kept.capture

import android.util.Log
import app.kept.core.ai.AiClient
import app.kept.pipeline.OcrWorker
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One camera for everything. Gemini Nano looks at the photo on the phone first: a meal goes to the health agent (and
 * only then to Gemini in the cloud for calories); a receipt, a letter or anything else is kept as a note and read on
 * the phone. Nothing leaves the phone to decide this.
 */
object PhotoSort {
    enum class Kind { MEAL, DOCUMENT, OTHER }

    /** Null when Gemini Nano couldn't look just now (busy, or not downloaded yet): the user picks instead. */
    suspend fun kind(ai: AiClient, file: File): Kind? {
        val bmp = withContext(Dispatchers.IO) { runCatching { OcrWorker.loadBitmap(file, 768) }.getOrNull() } ?: return null
        val r = runCatching { ai.photoKind(bmp) }.onFailure { Log.w("KeptPhoto", "sort failed: ${it.message}") }.getOrNull() ?: return null
        Log.i("KeptPhoto", "${file.name} → ${r.value.kind} (${r.latencyMs} ms, ${r.source})")
        return of(r.value.kind)
    }

    fun of(kind: String): Kind = when (kind.trim().lowercase()) { "meal", "food" -> Kind.MEAL; "document" -> Kind.DOCUMENT; else -> Kind.OTHER }

    /** Moves a photo into another private folder (photos/ ↔ food/), so "Delete everything" still finds it. */
    suspend fun moveTo(file: File, dest: File): File = withContext(Dispatchers.IO) {
        if (file.renameTo(dest)) dest else { file.copyTo(dest, overwrite = true); file.delete(); dest }
    }
}
