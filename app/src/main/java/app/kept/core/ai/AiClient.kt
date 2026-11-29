package app.kept.core.ai

import android.os.SystemClock
import app.kept.core.privacy.CloudPayload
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
enum class AiFailure { BUSY, QUOTA, BACKGROUND_BLOCKED, MODEL_UNAVAILABLE, POLICY, CLOUD_UNAVAILABLE, OTHER }

class AiException(val failure: AiFailure, cause: Throwable) : Exception("${failure.name}: ${cause.message}", cause)

/**
 * Kept's one door to Gemini, through Firebase AI Logic: Gemini Nano on the phone and Gemini in the cloud.
 *
 * It knows no feature. Each feature keeps its prompts, answer schemas and typed calls next to its own code, as
 * extension functions built from the building blocks here: [onDevice] (Gemini Nano, one call at a time, with short
 * retries), [cloud] (the policy's cloud model, with a lighter fallback when it is overloaded), [cloudWithFallback] (for
 * calls that build their own model, e.g. with tools) and the plain-text calls [onDeviceText] and [cloudText].
 * Raw text only goes to Gemini Nano; a cloud call takes a [CloudPayload], which only redaction can make, so raw notes
 * cannot reach the cloud by construction (design.md §6.2).
 */
class AiClient(
    /** False until google-services.json exists; cloud routes then fail fast instead of timing out. */
    private val cloudConfigured: Boolean = false,
    /** Read on every call, so a Remote Config change (model option, cloud model) applies without a restart. */
    private val policy: () -> ModelPolicy = { ModelPolicy() },
) {
    private val models = java.util.concurrent.ConcurrentHashMap<String, GenerativeModel>()
    private fun cached(mode: InferenceMode, cloudModel: String? = null): GenerativeModel {
        val p = policy()
        val cm = cloudModel ?: p.cloudModelName
        return models.getOrPut("$mode|${p.onDeviceModelOption}|$cm") { model(mode, p.modelOption(), cm) }
    }

    /** Cloud calls try the primary model, then the fallback when the service reports overload. */
    /** The cloud model that actually produced the last cloud response (for the ledger). */
    @Volatile var lastCloudModel: String = ""
        private set

    private suspend fun <T> cloudCall(modelName: String? = null, quick: Boolean = false, json: Boolean = false,
                                      block: suspend (GenerativeModel) -> T): T = try {
        val name = modelName ?: policy().cloudModelName
        block(if (quick || json) quickCloud(name, json) else cached(InferenceMode.ONLY_IN_CLOUD, name)).also { lastCloudModel = name }
    } catch (e: Exception) {
        val m = e.message.orEmpty().lowercase()
        // Overloaded, or it thought for so long that the request timed out: the lighter model answers instead.
        if ("high demand" in m || "overloaded" in m || "unavailable" in m || "503" in m || "allotted time" in m || "timed out" in m) {
            val fb = policy().cloudFallbackModel
            android.util.Log.w("KeptAi", "${modelName ?: policy().cloudModelName} failed (${m.take(200)}); using $fb")
            block(if (quick || json) quickCloud(fb, json) else cached(InferenceMode.ONLY_IN_CLOUD, fb)).also { lastCloudModel = fb }
        } else throw e
    }
    /**
     * A cloud model set to think as little as it can (Gemini 3 models can't turn thinking off) and to answer the same
     * way every time: for extraction, where a long think only adds delay and timeouts. With [json] it must answer with
     * JSON, which also keeps it from trying a native function call when a prompt describes tools in words.
     */
    private fun quickCloud(cloudModel: String, json: Boolean = false): GenerativeModel = models.getOrPut("quick|$json|$cloudModel") {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = cloudModel,
            generationConfig = com.google.firebase.ai.type.generationConfig {
                temperature = 0f
                thinkingConfig = com.google.firebase.ai.type.thinkingConfig { thinkingLevel = com.google.firebase.ai.type.ThinkingLevel.LOW }
                if (json) responseMimeType = "application/json"
            },
            onDeviceConfig = OnDeviceConfig(mode = InferenceMode.ONLY_IN_CLOUD, modelOption = policy().modelOption()),
        )
    }
    private val onDevice get() = cached(InferenceMode.ONLY_ON_DEVICE)
    private val preferOnDevice get() = cached(InferenceMode.PREFER_ON_DEVICE)
    private val cloudModelName get() = policy().cloudModelName

    /** The on-device model is a shared, quota-limited resource: one call at a time from this app. */
    private val nano = Mutex()
    @Volatile private var cachedModelName: String? = null

    private fun model(mode: InferenceMode, option: OnDeviceModelOption, cloudModel: String) =
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = cloudModel,
            onDeviceConfig = OnDeviceConfig(mode = mode, modelOption = option),
        )

    suspend fun onDeviceModelName(): String = cachedModelName?.takeIf { it.isNotEmpty() }
        ?: runCatching { onDevice.onDeviceExtension?.getModelName() }.getOrNull()?.also { cachedModelName = it }
        ?: "gemini-nano"

    /** Which Gemini Nano setup a call uses. */
    enum class Nano {
        /** On the phone only (ONLY_ON_DEVICE). */
        STANDARD,
        /** On the phone when it can, else the cloud (PREFER_ON_DEVICE): only for a sealed [CloudPayload]. */
        PREFER_ON_DEVICE,
        /** On the phone only, at temperature 0 with top-k 1 and a fixed seed, so the same input gives the same output. */
        EXACT,
    }

    /** How a Gemini Nano call is retried while the user waits. */
    enum class Retry {
        /** Not retried. */
        NONE,
        /** Retried when Nano is busy (its burst rate limit, ErrorCode 9). */
        BUSY,
        /** Retried when Nano is busy or refuses (ErrorCode 11), which can be a passing blip. */
        BUSY_OR_REFUSED,
    }

    /**
     * Runs one call to Gemini Nano. Nano is a shared, quota-limited resource, so calls from Kept run one at a time.
     *
     * @param model Which setup, e.g. [Nano.EXACT] for extraction.
     * @param retry What is retried: up to 3 tries in all, waiting [firstWaitMs] and then twice as long each time.
     * @param firstWaitMs The wait before the second try, e.g. 1500.
     * @param call The request, given the model.
     * @return What [call] returned.
     * @throws AiException If the call failed and won't be retried, with the kind of failure.
     */
    suspend fun <T> onDevice(model: Nano = Nano.STANDARD, retry: Retry = Retry.BUSY_OR_REFUSED, firstWaitMs: Long = 1_500,
                             call: suspend (GenerativeModel) -> T): T = nano.withLock {
        val m = when (model) { Nano.STANDARD -> onDevice; Nano.PREFER_ON_DEVICE -> preferOnDevice; Nano.EXACT -> onDeviceExact }
        var wait = firstWaitMs
        repeat(3) { attempt ->
            try { return@withLock call(m) } catch (e: Exception) {
                val f = classify(e)
                val again = when (retry) {
                    Retry.NONE -> false
                    Retry.BUSY -> f == AiFailure.BUSY
                    Retry.BUSY_OR_REFUSED -> f == AiFailure.BUSY || f == AiFailure.POLICY
                }
                if (!again || attempt == 2) throw AiException(f, e)
                kotlinx.coroutines.delay(wait); wait *= 2
            }
        }
        error("unreachable")
    }

    /**
     * Runs one call to cloud Gemini: the policy's model, or the lighter fallback model if that one is overloaded or
     * times out. The caller sends only a sealed [CloudPayload]'s text.
     *
     * @param model Another cloud model for this call, e.g. "gemini-3.8-flash"; null uses the policy's.
     * @param quick Think as little as possible and answer the same way every time (for extraction).
     * @param json Answer with JSON only.
     * @param call The request, given the model.
     * @return What [call] returned.
     * @throws AiException If the cloud isn't configured or the call failed.
     */
    suspend fun <T> cloud(model: String? = null, quick: Boolean = false, json: Boolean = false,
                          call: suspend (GenerativeModel) -> T): T {
        requireCloud()
        try {
            return cloudCall(model, quick, json, call)
        } catch (e: Exception) { throw AiException(classify(e), e) }
    }

    /**
     * For cloud calls that build their own model (with tools, e.g. Google Search or function declarations): runs
     * [call] with the policy's model name, and again with the fallback model if [fallbackWhen] says so. Records which
     * model answered in [lastCloudModel].
     *
     * @param fallbackWhen Whether a failure of the main model should be retried on the fallback, e.g. when overloaded.
     * @param call The request, given the model name to use.
     * @return What [call] returned.
     * @throws AiException If the cloud isn't configured.
     * @throws Exception What [call] threw, when there is no fallback for it: callers turn it into an [AiException].
     */
    suspend fun <T> cloudWithFallback(fallbackWhen: (Exception) -> Boolean, call: suspend (modelName: String) -> T): T {
        requireCloud()
        val main = cloudModelName
        return try { call(main).also { lastCloudModel = main } } catch (e: Exception) {
            if (!fallbackWhen(e)) throw e
            val fb = policy().cloudFallbackModel
            call(fb).also { lastCloudModel = fb }
        }
    }

    /**
     * Plain text from Gemini Nano on the phone (raw text, ONLY_ON_DEVICE), retried while it is busy or refuses.
     *
     * @param prompt The whole prompt, e.g. the general agent's.
     * @return The reply, trimmed; empty if Nano gave none.
     * @throws AiException If Nano failed after the retries.
     */
    suspend fun onDeviceText(prompt: String): AiResult<String> {
        val t0 = SystemClock.elapsedRealtime()
        return onDevice { m ->
            val r = m.generateContent(prompt)
            AiResult(r.text?.trim().orEmpty(), sourceOf(r.inferenceSource), SystemClock.elapsedRealtime() - t0)
        }
    }

    /**
     * The on-device model for exact calls (memory extraction, names): temperature 0, top-k 1 and a fixed seed, so the
     * same message gives the same output every time (what is extracted is stored for good).
     */
    private val onDeviceExact: GenerativeModel
        get() {
            val p = policy()
            return models.getOrPut("exact|${p.onDeviceModelOption}") {
                Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                    modelName = p.cloudModelName,
                    onDeviceConfig = OnDeviceConfig(mode = InferenceMode.ONLY_ON_DEVICE, maxOutputTokens = 1024, temperature = 0f,
                        topK = 1, seed = 1, modelOption = p.modelOption()),
                )
            }
        }

    /**
     * Plain text from cloud Gemini over a sealed, redacted payload (a text task the user sent to the cloud).
     * [model] names another cloud model for this call, e.g. "gemini-3.8-flash"; null uses the policy's cloud model.
     * [quick] asks that model to think as little as it can and answer deterministically (for extraction).
     */
    suspend fun cloudText(payload: CloudPayload, model: String? = null, quick: Boolean = false, json: Boolean = false): AiResult<String> {
        val t0 = SystemClock.elapsedRealtime()
        val text = cloud(model, quick, json) { it.generateContent(payload.text).text }
        return AiResult(text?.trim().orEmpty(), Source.IN_CLOUD, SystemClock.elapsedRealtime() - t0)
    }

    // ---- on-device model lifecycle (R11) ----
    suspend fun modelStatus(): String = runCatching { onDevice.onDeviceExtension?.checkStatus()?.toString() ?: "UNAVAILABLE" }
        .getOrElse { "ERROR: ${it.message?.take(80)}" }
    fun downloadModel(): kotlinx.coroutines.flow.Flow<com.google.firebase.ai.DownloadStatus>? = onDevice.onDeviceExtension?.download()
    suspend fun warmUp(): Long { val t0 = SystemClock.elapsedRealtime(); onDevice.onDeviceExtension?.warmUp(); return SystemClock.elapsedRealtime() - t0 }

    val cloudModel get() = cloudModelName

    private fun requireCloud() {
        if (!cloudConfigured) throw AiException(AiFailure.CLOUD_UNAVAILABLE, IllegalStateException("Firebase project not configured"))
    }

    companion object {
        fun sourceOf(s: InferenceSource?) = if (s == InferenceSource.IN_CLOUD) Source.IN_CLOUD else Source.ON_DEVICE

        fun classify(e: Throwable): AiFailure {
            val m = buildString { var c: Throwable? = e; while (c != null) { append(c.message ?: ""); append(' '); c = c.cause } }
            return when {
                "BACKGROUND_USE_BLOCKED" in m -> AiFailure.BACKGROUND_BLOCKED
                "QUOTA_EXCEEDED" in m || "BATTERY_USE_QUOTA" in m || e is com.google.firebase.ai.type.QuotaExceededException ||
                    "exceeded your current quota" in m -> AiFailure.QUOTA
                "ErrorCode 9]" in m || "BUSY" in m -> AiFailure.BUSY
                "ErrorCode 11]" in m -> AiFailure.POLICY
                "606" in m || "FEATURE_NOT_FOUND" in m || "NOT_AVAILABLE" in m || "not downloaded" in m.lowercase() -> AiFailure.MODEL_UNAVAILABLE
                else -> AiFailure.OTHER
            }
        }
    }
}
