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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class Route { ONLY_ON_DEVICE, PREFER_ON_DEVICE, ONLY_IN_CLOUD }
enum class Source { ON_DEVICE, IN_CLOUD }

data class AiResult<T>(val value: T, val source: Source, val latencyMs: Long)

/** Failure classes the pipeline reacts to differently (design.md §5.3, §13). */
enum class AiFailure { BUSY, QUOTA, BACKGROUND_BLOCKED, MODEL_UNAVAILABLE, POLICY, OTHER }

class AiException(val failure: AiFailure, cause: Throwable) : Exception("${failure.name}: ${cause.message}", cause)

/**
 * Firebase AI Logic wrapper (design.md §6.2). Today it exposes only the raw-text, on-device route
 * used by extraction; cloud-capable routes arrive with the Redactor/CloudPayload on Day 4 so that a
 * raw note can never reach them.
 */
class AiClient(
    private val cloudModelName: String = "gemini-3.8-flash",
    private val modelOption: OnDeviceModelOption = OnDeviceModelOption.STABLE,
) {
    private val onDevice: GenerativeModel by lazy { model(InferenceMode.ONLY_ON_DEVICE) }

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
