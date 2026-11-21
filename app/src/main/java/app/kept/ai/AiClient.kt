package app.kept.ai

import android.os.SystemClock
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.InferenceSource
import com.google.firebase.ai.OnDeviceConfig
import com.google.firebase.ai.OnDeviceModelOption
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import app.kept.privacy.CloudPayload
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class Route { ONLY_ON_DEVICE, PREFER_ON_DEVICE, ONLY_IN_CLOUD }
enum class Source { ON_DEVICE, IN_CLOUD }

data class AiResult<T>(val value: T, val source: Source, val latencyMs: Long)

/** Failure classes the pipeline reacts to differently (design.md §5.3, §13). */
enum class AiFailure { BUSY, QUOTA, BACKGROUND_BLOCKED, MODEL_UNAVAILABLE, POLICY, CLOUD_UNAVAILABLE, OTHER }

class AiException(val failure: AiFailure, cause: Throwable) : Exception("${failure.name}: ${cause.message}", cause)

/**
 * Firebase AI Logic wrapper (design.md §6.2). Raw-text calls (extract, parse) are ONLY_ON_DEVICE and take
 * strings; every cloud-capable call (answer, reflect, deep look) takes a [CloudPayload], which can only be
 * produced by redaction + leak assertions — so raw notes cannot reach the cloud by construction.
 */
class AiClient(
    /** False until google-services.json exists; cloud routes then fail fast instead of timing out. */
    private val cloudConfigured: Boolean = false,
    private val cloudModelName: String = "gemini-3.8-flash",
    private val modelOption: OnDeviceModelOption = OnDeviceModelOption.STABLE,
) {
    private val onDevice: GenerativeModel by lazy { model(InferenceMode.ONLY_ON_DEVICE) }
    private val preferOnDevice: GenerativeModel by lazy { model(InferenceMode.PREFER_ON_DEVICE) }
    private val cloud: GenerativeModel by lazy { model(InferenceMode.ONLY_IN_CLOUD) }

    /** The on-device model is a shared, quota-limited resource: one call at a time from this app. */
    private val nano = Mutex()
    @Volatile private var cachedModelName: String? = null

    private fun model(mode: InferenceMode) = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
        modelName = cloudModelName,
        onDeviceConfig = OnDeviceConfig(mode = mode, modelOption = modelOption),
    )

    suspend fun onDeviceModelName(): String = cachedModelName
        ?: runCatching { onDevice.onDeviceExtension?.getModelName() }.getOrNull()?.also { cachedModelName = it }
        ?: "gemini-nano"

    suspend fun extract(noteDate: String, text: String): AiResult<Extraction> = nano.withLock {
        val t0 = SystemClock.elapsedRealtime()
        try {
            val r = onDevice.generateObject(Extraction.firebaseAISchema(), Prompts.extract(noteDate, text))
            val obj = r.getObject() ?: throw IllegalStateException("model returned no object")
            AiResult(obj, sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
        } catch (e: AiException) { throw e } catch (e: Exception) {
            throw AiException(classify(e), e)
        }
    }

    /** Question → ParsedQuery. Raw question text, so ONLY_ON_DEVICE (design.md §6.1). */
    suspend fun parse(today: String, question: String): AiResult<ParsedQuery> = nano.withLock {
        val t0 = SystemClock.elapsedRealtime()
        try {
            val r = onDevice.generateObject(ParsedQuery.firebaseAISchema(), Prompts.parse(today, question))
            AiResult(r.getObject() ?: ParsedQuery(), sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
        } catch (e: Exception) { throw AiException(classify(e), e) }
    }

    /**
     * Answer over numbered sources. The route can fall back to the cloud, so it only accepts a [CloudPayload]
     * (redacted + leak-checked); there is no overload that takes raw text.
     */
    suspend fun answer(payload: CloudPayload): AiResult<String> = nano.withLock {
        val t0 = SystemClock.elapsedRealtime()
        var wait = 2_000L
        repeat(3) { attempt ->
            try {
                val r = preferOnDevice.generateContent(payload.text)
                return@withLock AiResult(r.text?.trim().orEmpty(), sourceOf(r.inferenceSource), SystemClock.elapsedRealtime() - t0)
            } catch (e: Exception) {
                val f = classify(e)
                // The user is waiting: retry short BUSY/POLICY blips (ErrorCode 9 is a burst rate limit) before giving up.
                if ((f != AiFailure.BUSY && f != AiFailure.POLICY) || attempt == 2) throw AiException(f, e)
                kotlinx.coroutines.delay(wait); wait *= 2
            }
        }
        error("unreachable")
    }

    val cloudModel get() = cloudModelName
    val isCloudConfigured get() = cloudConfigured

    /** Reflect: ONLY_IN_CLOUD over a sealed, quote-free structure payload (design.md §6.1). */
    suspend fun reflect(payload: CloudPayload): AiResult<Reflection> {
        requireCloud()
        val t0 = SystemClock.elapsedRealtime()
        try {
            val r = cloud.generateObject(Reflection.firebaseAISchema(), payload.text)
            return AiResult(r.getObject() ?: Reflection(), sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
        } catch (e: Exception) { throw AiException(classify(e), e) }
    }

    /** Deep look: ONLY_IN_CLOUD over one sealed, redacted item. */
    suspend fun deepLook(payload: CloudPayload): AiResult<String> {
        requireCloud()
        val t0 = SystemClock.elapsedRealtime()
        try {
            val r = cloud.generateContent(payload.text)
            return AiResult(r.text?.trim().orEmpty(), sourceOf(r.inferenceSource), SystemClock.elapsedRealtime() - t0)
        } catch (e: Exception) { throw AiException(classify(e), e) }
    }

    private fun requireCloud() {
        if (!cloudConfigured) throw AiException(AiFailure.CLOUD_UNAVAILABLE, IllegalStateException("Firebase project not configured"))
    }

    companion object {
        fun sourceOf(s: InferenceSource?) = if (s == InferenceSource.IN_CLOUD) Source.IN_CLOUD else Source.ON_DEVICE

        fun classify(e: Throwable): AiFailure {
            val m = buildString { var c: Throwable? = e; while (c != null) { append(c.message ?: ""); append(' '); c = c.cause } }
            return when {
                "BACKGROUND_USE_BLOCKED" in m -> AiFailure.BACKGROUND_BLOCKED
                "QUOTA_EXCEEDED" in m || "BATTERY_USE_QUOTA" in m -> AiFailure.QUOTA
                "ErrorCode 9]" in m || "BUSY" in m -> AiFailure.BUSY
                "ErrorCode 11]" in m -> AiFailure.POLICY
                "606" in m || "FEATURE_NOT_FOUND" in m || "NOT_AVAILABLE" in m || "not downloaded" in m.lowercase() -> AiFailure.MODEL_UNAVAILABLE
                else -> AiFailure.OTHER
            }
        }
    }
}
