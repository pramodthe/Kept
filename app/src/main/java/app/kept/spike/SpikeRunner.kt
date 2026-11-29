package app.kept.spike

import android.os.SystemClock
import com.google.firebase.Firebase
import com.google.firebase.ai.DownloadStatus
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.OnDeviceConfig
import com.google.firebase.ai.OnDeviceModelOption
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import kotlinx.serialization.json.Json

/**
 * Day-1 spikes:model status/download/warm-up, hello calls per route,
 * and the extraction benchmark (B1 partial + B8 partial).
 */
@OptIn(PublicPreviewAPI::class)
class SpikeRunner(private val log: (String) -> Unit) {

    private val json = Json { prettyPrint = true; encodeDefaults = true }

    fun model(mode: InferenceMode, option: OnDeviceModelOption, cloudModel: String = CLOUD_MODEL): GenerativeModel =
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = cloudModel,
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

    suspend fun hello(mode: InferenceMode, option: OnDeviceModelOption, cloudModel: String = CLOUD_MODEL) {
        val t0 = SystemClock.elapsedRealtime()
        try {
            val r = model(mode, option, cloudModel).generateContent("Reply with exactly one word: ready")
            log("[${modeName(mode)}/$option/$cloudModel] ${src(r.inferenceSource)} in ${SystemClock.elapsedRealtime() - t0} ms: ${r.text?.trim()}")
        } catch (e: Exception) {
            val chain = generateSequence(e as Throwable) { it.cause }.joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message?.take(160)}" }
            log("[${modeName(mode)}/$option/$cloudModel] FAILED after ${SystemClock.elapsedRealtime() - t0} ms: $chain")
        }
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

    companion object {
        /** Cloud model used for PREFER_* / ONLY_IN_CLOUD (will move to Remote Config). */
        const val CLOUD_MODEL = "gemini-3.8-flash"
    }
}
