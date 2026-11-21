package app.kept.spike

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.kept.ai.Extraction
import app.kept.ai.Prompts
import app.kept.ai.firebaseAISchema
import com.google.firebase.Firebase
import com.google.firebase.ai.DownloadStatus
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.OnDeviceConfig
import com.google.firebase.ai.OnDeviceModelOption
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Day-1 spikes (tasks.md §5): model status/download/warm-up, hello calls per route,
 * and the extraction benchmark (B1 partial + B8 partial).
 */
@OptIn(PublicPreviewAPI::class)
class SpikeRunner(private val context: Context, private val log: (String) -> Unit) {

    private val json = Json { prettyPrint = true; encodeDefaults = true }

    fun model(mode: InferenceMode, option: OnDeviceModelOption): GenerativeModel =
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = CLOUD_MODEL,
            onDeviceConfig = OnDeviceConfig(mode = mode, modelOption = option),
        )

    suspend fun status(option: OnDeviceModelOption) {
        val ext = model(InferenceMode.ONLY_ON_DEVICE, option).onDeviceExtension
        if (ext == null) { log("onDeviceExtension is null (on-device SDK missing?)"); return }
        val status = ext.checkStatus()
        log("[$option] status = $status")
        runCatching { ext.getModelName() }
            .onSuccess { log("[$option] model name = $it") }
            .onFailure { log("[$option] model name unavailable: ${it.javaClass.simpleName}: ${it.message}") }
    }

    suspend fun download(option: OnDeviceModelOption) {
        val ext = model(InferenceMode.ONLY_ON_DEVICE, option).onDeviceExtension ?: return log("no extension")
        var last = 0L
        ext.download().collect { s ->
            when (s) {
                is DownloadStatus.DownloadStarted -> log("download started: ${s.bytesToDownload / 1_000_000} MB")
                is DownloadStatus.DownloadInProgress -> {
                    val mb = s.totalBytesDownloaded / 1_000_000
                    if (mb - last >= 50) { last = mb; log("downloaded $mb MB") }
                }
                is DownloadStatus.DownloadCompleted -> log("download complete")
                is DownloadStatus.DownloadFailed -> log("download FAILED: $s")
                else -> log("download: $s")
            }
        }
    }

    suspend fun warmUp(option: OnDeviceModelOption) {
        val ext = model(InferenceMode.ONLY_ON_DEVICE, option).onDeviceExtension ?: return log("no extension")
        val t0 = SystemClock.elapsedRealtime()
        ext.warmUp()
        log("[$option] warm-up done in ${SystemClock.elapsedRealtime() - t0} ms")
    }

    suspend fun hello(mode: InferenceMode, option: OnDeviceModelOption) {
        val t0 = SystemClock.elapsedRealtime()
        try {
            val r = model(mode, option).generateContent("Reply with exactly one word: ready")
            log("[${modeName(mode)}/$option] ${src(r.inferenceSource)} in ${SystemClock.elapsedRealtime() - t0} ms: ${r.text?.trim()}")
        } catch (e: Exception) {
            log("[${modeName(mode)}/$option] FAILED after ${SystemClock.elapsedRealtime() - t0} ms: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** Runs extraction on the bundled spike notes and writes results to external files dir. */
    suspend fun extractionBenchmark(option: OnDeviceModelOption, mode: InferenceMode = InferenceMode.ONLY_ON_DEVICE): File {
        val notes = loadNotes()
        val model = model(mode, option)
        val schema = Extraction.firebaseAISchema()
        val results = mutableListOf<NoteResult>()
        log("extraction benchmark: ${notes.size} notes, $mode/$option")
        for (n in notes) {
            val t0 = SystemClock.elapsedRealtime()
            var attempts = 0
            val res = try {
                val r = withRetry { attempts++; model.generateObject(schema, Prompts.extract(n.date, n.text)) }
                val ms = SystemClock.elapsedRealtime() - t0
                val ex: Extraction? = r.getObject()
                if (ex == null) {
                    NoteResult(n.id, ok = false, ms = ms, source = src(r.response.inferenceSource), attempts = attempts,
                        error = "null object", raw = r.response.text)
                } else {
                    val quotes = ex.facts.map { it.quote }
                    NoteResult(
                        id = n.id, ok = true, ms = ms, source = src(r.response.inferenceSource), attempts = attempts,
                        entities = ex.entities.size, facts = ex.facts.size,
                        ungroundedEntities = ex.entities.count { !tolerant(n.text, it.name) } +
                            ex.facts.sumOf { f -> f.entities.count { !tolerant(n.text, it) } },
                        exactQuotes = quotes.count { exact(n.text, it) },
                        tolerantQuotes = quotes.count { !exact(n.text, it) && tolerant(n.text, it) },
                        extraction = ex,
                    )
                }
            } catch (e: Exception) {
                NoteResult(n.id, ok = false, ms = SystemClock.elapsedRealtime() - t0, attempts = attempts,
                    error = "${e.javaClass.simpleName}: ${e.message}")
            }
            results += res
            log("${n.id}: ${if (res.ok) "ok" else "FAIL"} ${res.ms} ms ${res.source ?: ""} " +
                "facts=${res.facts} exact=${res.exactQuotes}/${res.facts}" + (res.error?.let { " err=$it" } ?: ""))
        }
        val ok = results.filter { it.ok }
        val totalFacts = ok.sumOf { it.facts }
        val sorted = results.map { it.ms }.sorted()
        val summary = Summary(
            option = option.toString(), mode = modeName(mode), prompt = Prompts.EXTRACT_VERSION, notes = results.size,
            validityPct = pct(ok.size, results.size),
            exactQuotePct = pct(ok.sumOf { it.exactQuotes }, totalFacts),
            tolerantQuotePct = pct(ok.sumOf { it.tolerantQuotes }, totalFacts),
            factsPerNote = if (ok.isEmpty()) 0.0 else totalFacts.toDouble() / ok.size,
            p50Ms = sorted[sorted.size / 2], maxMs = sorted.last(),
            onDeviceCalls = results.count { it.source == "ON_DEVICE" },
            ungroundedEntities = ok.sumOf { it.ungroundedEntities },
            retries = results.sumOf { (it.attempts - 1).coerceAtLeast(0) },
        )
        log("SUMMARY $summary")
        Log.i(BENCH_TAG, json.encodeToString(Summary.serializer(), summary).replace("\n", " "))
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val dir = File(context.getExternalFilesDir(null), "bench").apply { mkdirs() }
        val file = File(dir, "extraction-$option-$stamp.json")
        file.writeText(json.encodeToString(BenchReport.serializer(), BenchReport(summary, results)))
        log("wrote ${file.absolutePath}")
        return file
    }

    /** Retries on-device "busy/quota" (code 9) and "policy check" (code 11) errors with backoff. */
    private suspend fun <T> withRetry(max: Int = 3, block: suspend () -> T): T {
        var delayMs = 2_000L
        repeat(max - 1) {
            try { return block() } catch (e: Exception) {
                val m = e.message ?: ""
                if (!(m.contains("ErrorCode 9]") || m.contains("ErrorCode 11]"))) throw e
                log("  retry after ${e.javaClass.simpleName}: ${m.take(60)}")
                kotlinx.coroutines.delay(delayMs); delayMs *= 2
            }
        }
        return block()
    }

    private fun src(s: com.google.firebase.ai.InferenceSource?) = when (s) {
        com.google.firebase.ai.InferenceSource.ON_DEVICE -> "ON_DEVICE"
        com.google.firebase.ai.InferenceSource.IN_CLOUD -> "IN_CLOUD"
        else -> s.toString()
    }

    private fun modeName(m: InferenceMode) = when (m) {
        InferenceMode.ONLY_ON_DEVICE -> "ONLY_ON_DEVICE"
        InferenceMode.PREFER_ON_DEVICE -> "PREFER_ON_DEVICE"
        InferenceMode.PREFER_IN_CLOUD -> "PREFER_IN_CLOUD"
        InferenceMode.ONLY_IN_CLOUD -> "ONLY_IN_CLOUD"
        else -> m.toString()
    }

    private fun loadNotes(): List<SpikeNote> =
        context.assets.open("spike/notes.jsonl").bufferedReader().readLines()
            .filter { it.isNotBlank() }
            .map { Json.decodeFromString(SpikeNote.serializer(), it) }

    private fun norm(s: String) = s.replace(Regex("\\s+"), " ").trim()
    private fun exact(src: String, q: String) = q.isNotBlank() && norm(src).contains(norm(q))
    private fun loose(s: String) = s.lowercase().replace(Regex("[^a-z0-9£ ]"), "").replace(Regex("\\s+"), " ").trim()
    private fun tolerant(src: String, q: String) = q.isNotBlank() && loose(src).contains(loose(q))
    private fun pct(a: Int, b: Int) = if (b == 0) 0.0 else Math.round(1000.0 * a / b) / 10.0

    @Serializable data class SpikeNote(val id: String, val date: String, val kind: String, val text: String)

    @Serializable data class NoteResult(
        val id: String, val ok: Boolean, val ms: Long, val source: String? = null, val attempts: Int = 1,
        val entities: Int = 0, val facts: Int = 0, val exactQuotes: Int = 0, val tolerantQuotes: Int = 0,
        val ungroundedEntities: Int = 0,
        val error: String? = null, val raw: String? = null, val extraction: Extraction? = null,
    )

    @Serializable data class Summary(
        val option: String, val mode: String, val prompt: String, val notes: Int, val validityPct: Double,
        val exactQuotePct: Double, val tolerantQuotePct: Double, val factsPerNote: Double,
        val p50Ms: Long, val maxMs: Long, val onDeviceCalls: Int, val ungroundedEntities: Int, val retries: Int,
    )

    @Serializable data class BenchReport(val summary: Summary, val results: List<NoteResult>)

    companion object {
        /** Cloud model used for PREFER_* / ONLY_IN_CLOUD (will move to Remote Config). */
        const val CLOUD_MODEL = "gemini-3.8-flash"
        const val BENCH_TAG = "KeptBench"
    }
}
