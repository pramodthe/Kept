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
    /** Read on every call, so a Remote Config change (model option, cloud model) applies without a restart. */
    private val policy: () -> app.kept.config.Policy = { app.kept.config.Policy() },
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

    private suspend fun <T> cloudCall(modelName: String? = null, quick: Boolean = false, block: suspend (GenerativeModel) -> T): T = try {
        val name = modelName ?: policy().cloudModelName
        block(if (quick) quickCloud(name) else cached(InferenceMode.ONLY_IN_CLOUD, name)).also { lastCloudModel = name }
    } catch (e: Exception) {
        val m = e.message.orEmpty().lowercase()
        // Overloaded, or it thought for so long that the request timed out: the lighter model answers instead.
        if ("high demand" in m || "overloaded" in m || "unavailable" in m || "503" in m || "allotted time" in m || "timed out" in m) {
            val fb = policy().cloudFallbackModel
            android.util.Log.w("KeptAi", "${modelName ?: policy().cloudModelName} failed (${m.take(200)}); using $fb")
            block(cached(InferenceMode.ONLY_IN_CLOUD, fb)).also { lastCloudModel = fb }
        } else throw e
    }
    /**
     * A cloud model set to think as little as it can (Gemini 3 models can't turn thinking off) and to answer the same
     * way every time: for extraction, where a long think only adds delay and timeouts.
     */
    private fun quickCloud(cloudModel: String): GenerativeModel = models.getOrPut("quick|$cloudModel") {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = cloudModel,
            generationConfig = com.google.firebase.ai.type.generationConfig {
                temperature = 0f
                thinkingConfig = com.google.firebase.ai.type.thinkingConfig { thinkingLevel = com.google.firebase.ai.type.ThinkingLevel.LOW }
            },
            onDeviceConfig = OnDeviceConfig(mode = InferenceMode.ONLY_IN_CLOUD, modelOption = policy().modelOption()),
        )
    }
    private val onDevice get() = cached(InferenceMode.ONLY_ON_DEVICE)
    private val preferOnDevice get() = cached(InferenceMode.PREFER_ON_DEVICE)
    private val cloud get() = cached(InferenceMode.ONLY_IN_CLOUD)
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

    /** Action request → AgentCall. Raw request text, so ONLY_ON_DEVICE (design.md §9.2). */
    suspend fun agentCall(request: String): AiResult<AgentCall> = nano.withLock {
        val t0 = SystemClock.elapsedRealtime()
        var wait = 2_000L
        repeat(3) { attempt ->
            try {
                val r = onDevice.generateObject(AgentCall.firebaseAISchema(), Prompts.action(request))
                return@withLock AiResult(r.getObject() ?: AgentCall("none"), sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
            } catch (e: Exception) {
                val f = classify(e)
                if ((f != AiFailure.BUSY && f != AiFailure.POLICY) || attempt == 2) throw AiException(f, e)
                kotlinx.coroutines.delay(wait); wait *= 2
            }
        }
        error("unreachable")
    }

    /** Receipt/document structuring with OCR text + the bitmap (on-device multimodal, design.md §6.1). */
    suspend fun receipt(ocrText: String, image: android.graphics.Bitmap): AiResult<ReceiptFields> = nano.withLock {
        val t0 = SystemClock.elapsedRealtime()
        try {
            val prompt = com.google.firebase.ai.type.content { image(image); text(Prompts.receipt(ocrText)) }
            val r = onDevice.generateObject(ReceiptFields.firebaseAISchema(), prompt)
            val f = r.getObject() ?: ReceiptFields()
            // Dates are normalised on-device (design.md §9.2 principle): the model copies what is printed.
            val fixed = f.copy(date = app.kept.agent.DateResolver.normalizeDate(f.date) ?: f.date)
            AiResult(fixed, sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
        } catch (e: Exception) { throw AiException(classify(e), e) }
    }

    /** Runs an on-device structured call with the shared Nano lock and short BUSY/POLICY retries (the user is waiting). */
    private suspend fun <T> nanoRetry(retryPolicy: Boolean = true, block: suspend () -> T): T = nano.withLock {
        var wait = 1_500L
        repeat(3) { attempt ->
            try { return@withLock block() } catch (e: Exception) {
                val f = classify(e)
                if ((f != AiFailure.BUSY && !(retryPolicy && f == AiFailure.POLICY)) || attempt == 2) throw AiException(f, e)
                kotlinx.coroutines.delay(wait); wait *= 2
            }
        }
        error("unreachable")
    }

    /** Document or photo structuring (raw text + one bitmap, ONLY_ON_DEVICE). */
    suspend fun docFields(ocrText: String, image: android.graphics.Bitmap): AiResult<DocFields> {
        val t0 = SystemClock.elapsedRealtime()
        return nanoRetry {
            val prompt = com.google.firebase.ai.type.content { image(image); text(Prompts.doc(ocrText)) }
            val r = onDevice.generateObject(DocFields.firebaseAISchema(), prompt)
            val f = r.getObject() ?: DocFields()
            AiResult(f.copy(date = app.kept.agent.DateResolver.normalizeDate(f.date) ?: f.date), sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
        }
    }

    /** Router (raw message, so ONLY_ON_DEVICE): device | memory | general. */
    suspend fun route(message: String, withSave: Boolean = true): AiResult<RouteDecision> {
        val t0 = SystemClock.elapsedRealtime()
        return nanoRetry {
            val r = onDevice.generateObject(RouteDecision.firebaseAISchema(), Prompts.route(message, withSave))
            AiResult(r.getObject() ?: RouteDecision("memory"), sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
        }
    }

    /**
     * What a photo shows, decided by Gemini Nano on the phone (ONLY_ON_DEVICE), so only meals go on to the cloud:
     * receipts, letters and everything else never leave the phone.
     */
    suspend fun photoKind(photo: android.graphics.Bitmap): AiResult<PhotoKind> {
        val t0 = SystemClock.elapsedRealtime()
        return nanoRetry {
            val c = com.google.firebase.ai.type.content { image(photo); text(Prompts.photoKind()) }
            val r = onDevice.generateObject(PhotoKind.firebaseAISchema(), c)
            AiResult(r.getObject() ?: PhotoKind("other"), sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
        }
    }

    /** Device action with Gemini Nano (raw request, ONLY_ON_DEVICE): structured output stands in for function calling. */
    suspend fun deviceIntent(request: String, today: String): AiResult<DeviceIntent> {
        val t0 = SystemClock.elapsedRealtime()
        return nanoRetry {
            val r = onDevice.generateObject(DeviceIntent.firebaseAISchema(), Prompts.device(request, today))
            AiResult(r.getObject() ?: DeviceIntent("none"), sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
        }
    }

    /** General agent on the phone (raw message, ONLY_ON_DEVICE). */
    suspend fun general(prompt: String): AiResult<String> {
        val t0 = SystemClock.elapsedRealtime()
        return nanoRetry {
            val r = onDevice.generateContent(prompt)
            AiResult(r.text?.trim().orEmpty(), sourceOf(r.inferenceSource), SystemClock.elapsedRealtime() - t0)
        }
    }

    /**
     * The on-device model for memory extraction: temperature 0, top-k 1 and a fixed seed, so the same message gives the
     * same facts every time (what is extracted is stored for good).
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
     * Memory extraction with Gemini Nano (raw message text, so ONLY_ON_DEVICE), as structured output.
     *
     * @param prompt The memory library's extraction prompt followed by the message.
     * @return What Nano found, in the library's answer shape; empty lists if it found nothing.
     * @throws AiException If Nano is busy, out of quota, unavailable or refuses, after short retries.
     */
    suspend fun memoryExtract(prompt: String): AiResult<MemExtraction> {
        val t0 = SystemClock.elapsedRealtime()
        // At temperature 0 a safety refusal (ErrorCode 11) comes back the same every time: retrying only spends quota.
        return nanoRetry(retryPolicy = false) {
            val r = onDeviceExact.generateObject(MemExtraction.firebaseAISchema(), prompt)
            AiResult(r.getObject() ?: MemExtraction(), sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
        }
    }

    /**
     * Lists the names in a text with Gemini Nano (raw text, so ONLY_ON_DEVICE), before the text is redacted for the cloud.
     *
     * @param text The new text, e.g. "My sister Anna lives in Hove."
     * @return The names Nano found with their kind (person, place, org, other); empty if it found none.
     * @throws AiException If Nano is busy, out of quota, unavailable or refuses, after short retries.
     */
    suspend fun spotNames(text: String): AiResult<SpottedNames> {
        val t0 = SystemClock.elapsedRealtime()
        return nanoRetry(retryPolicy = false) {
            val r = onDeviceExact.generateObject(SpottedNames.firebaseAISchema(), Prompts.spotNames(text))
            AiResult(r.getObject() ?: SpottedNames(), sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
        }
    }

    /**
     * Web search (Firebase AI Logic grounding with Google Search, ONLY_IN_CLOUD) over a sealed, redacted payload; the user
     * tapped for it. Returns the answer with what Google requires an app to show: the sources, which sentence each one
     * supports, and the Search suggestions widget.
     */
    suspend fun webSearch(payload: CloudPayload): AiResult<WebGrounded> {
        requireCloud()
        val t0 = SystemClock.elapsedRealtime()
        suspend fun run(modelName: String) = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName, tools = listOf(com.google.firebase.ai.type.Tool.googleSearch()),
        ).generateContent(payload.text)
        try {
            // Search quota is per model on the Gemini API: when the main model's is used up (or it's busy), try the fallback.
            val r = try { run(cloudModelName).also { lastCloudModel = cloudModelName } } catch (e: Exception) {
                val m = e.message.orEmpty().lowercase()
                android.util.Log.w("KeptWeb", "$cloudModelName: ${e.javaClass.simpleName}: ${m.take(200)}")
                if (e is com.google.firebase.ai.type.QuotaExceededException || "quota" in m || "high demand" in m || "overloaded" in m || "unavailable" in m || "503" in m)
                    run(policy().cloudFallbackModel).also { lastCloudModel = policy().cloudFallbackModel }
                else throw e
            }
            val g = r.candidates.firstOrNull()?.groundingMetadata
            return AiResult(WebGrounded(
                text = r.text?.trim().orEmpty(),
                sources = g?.groundingChunks.orEmpty().map { c -> WebSource(c.web?.title ?: c.web?.domain ?: "Source", c.web?.uri, c.web?.domain) },
                supports = g?.groundingSupports.orEmpty().mapNotNull { s -> s.segment.text.takeIf { it.isNotBlank() }?.let { it to s.groundingChunkIndices } },
                queries = g?.webSearchQueries.orEmpty(),
                widget = g?.searchEntryPoint?.renderedContent,
            ), Source.IN_CLOUD, SystemClock.elapsedRealtime() - t0)
        } catch (e: Exception) { android.util.Log.w("KeptWeb", "web search failed: ${e.javaClass.simpleName}: ${e.message?.take(400)}"); throw AiException(classify(e), e) }
    }

    /**
     * Cloud function calling (Firebase AI Logic, ONLY_IN_CLOUD): the redacted request plus the device tool declarations.
     * Returns the first function call's name and string arguments (tokens like [PERSON_1] are restored by the caller).
     */
    suspend fun deviceCloud(payload: CloudPayload, declarations: List<com.google.firebase.ai.type.FunctionDeclaration>, system: String): AiResult<Pair<String, Map<String, String>>?> {
        requireCloud()
        val t0 = SystemClock.elapsedRealtime()
        suspend fun run(modelName: String): com.google.firebase.ai.type.GenerateContentResponse =
            Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = modelName,
                tools = listOf(com.google.firebase.ai.type.Tool.functionDeclarations(declarations)),
                toolConfig = com.google.firebase.ai.type.ToolConfig(com.google.firebase.ai.type.FunctionCallingConfig.any()),
                systemInstruction = com.google.firebase.ai.type.content { text(system) },
            ).generateContent(payload.text)
        try {
            val r = try { run(cloudModelName).also { lastCloudModel = cloudModelName } } catch (e: Exception) {
                val m = e.message.orEmpty().lowercase()
                if ("high demand" in m || "overloaded" in m || "unavailable" in m || "503" in m) run(policy().cloudFallbackModel).also { lastCloudModel = policy().cloudFallbackModel }
                else throw e
            }
            val call = r.functionCalls.firstOrNull()?.let { fc ->
                fc.name to fc.args.mapValues { (_, v) -> (v as? kotlinx.serialization.json.JsonPrimitive)?.content ?: v.toString() }
            }
            return AiResult(call, Source.IN_CLOUD, SystemClock.elapsedRealtime() - t0)
        } catch (e: Exception) { throw AiException(classify(e), e) }
    }

    /**
     * Meal photo → nutrition (task 54). The user chose to send food photos to the cloud: a plate identifies no one.
     * Only the downscaled photo and a fixed prompt go; never the profile, weight, goals or food history.
     */
    suspend fun foodCloud(photo: android.graphics.Bitmap, hint: String?): AiResult<FoodAnalysis> {
        requireCloud()
        val t0 = SystemClock.elapsedRealtime()
        try {
            val prompt = com.google.firebase.ai.type.content { image(photo); text(Prompts.food(hint)) }
            val r = cloudCall { it.generateObject(FoodAnalysis.firebaseAISchema(), prompt) }
            return AiResult(r.getObject() ?: FoodAnalysis(isFood = false), Source.IN_CLOUD, SystemClock.elapsedRealtime() - t0)
        } catch (e: Exception) { throw AiException(classify(e), e) }
    }

    /** A typed meal in the cloud, over a sealed payload (names redacted, like every other cloud call). */
    /**
     * Plain text from cloud Gemini over a sealed, redacted payload (a text task the user sent to the cloud).
     * [model] names another cloud model for this call, e.g. "gemini-3.8-flash"; null uses the policy's cloud model.
     * [quick] asks that model to think as little as it can and answer deterministically (for extraction).
     */
    suspend fun cloudText(payload: CloudPayload, model: String? = null, quick: Boolean = false): AiResult<String> {
        requireCloud()
        val t0 = SystemClock.elapsedRealtime()
        try {
            val r = cloudCall(model, quick) { it.generateContent(payload.text) }
            return AiResult(r.text?.trim().orEmpty(), Source.IN_CLOUD, SystemClock.elapsedRealtime() - t0)
        } catch (e: Exception) { throw AiException(classify(e), e) }
    }

    suspend fun foodTextCloud(payload: CloudPayload): AiResult<FoodAnalysis> {
        requireCloud()
        val t0 = SystemClock.elapsedRealtime()
        try {
            val r = cloudCall { it.generateObject(FoodAnalysis.firebaseAISchema(), payload.text) }
            return AiResult(r.getObject() ?: FoodAnalysis(isFood = false), Source.IN_CLOUD, SystemClock.elapsedRealtime() - t0)
        } catch (e: Exception) { throw AiException(classify(e), e) }
    }

    /** The fallback when the cloud is unavailable: Gemini Nano on the phone, with the photo when there is one. */
    suspend fun foodOnDevice(photo: android.graphics.Bitmap?, prompt: String): AiResult<FoodAnalysis> {
        val t0 = SystemClock.elapsedRealtime()
        return nanoRetry {
            val c = com.google.firebase.ai.type.content { if (photo != null) image(photo); text(prompt) }
            val r = onDevice.generateObject(FoodAnalysis.firebaseAISchema(), c)
            AiResult(r.getObject() ?: FoodAnalysis(isFood = false), sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
        }
    }

    // ---- on-device model lifecycle (R11) ----
    suspend fun modelStatus(): String = runCatching { onDevice.onDeviceExtension?.checkStatus()?.toString() ?: "UNAVAILABLE" }
        .getOrElse { "ERROR: ${it.message?.take(80)}" }
    fun downloadModel(): kotlinx.coroutines.flow.Flow<com.google.firebase.ai.DownloadStatus>? = onDevice.onDeviceExtension?.download()
    suspend fun warmUp(): Long { val t0 = SystemClock.elapsedRealtime(); onDevice.onDeviceExtension?.warmUp(); return SystemClock.elapsedRealtime() - t0 }

    val cloudModel get() = cloudModelName
    val isCloudConfigured get() = cloudConfigured

    /** Reflect: ONLY_IN_CLOUD over a sealed, quote-free structure payload (design.md §6.1). */
    suspend fun reflect(payload: CloudPayload): AiResult<Reflection> {
        requireCloud()
        val t0 = SystemClock.elapsedRealtime()
        try {
            val r = cloudCall { it.generateObject(Reflection.firebaseAISchema(), payload.text) }
            return AiResult(r.getObject() ?: Reflection(), sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
        } catch (e: Exception) { throw AiException(classify(e), e) }
    }

    /**
     * GenUI writer (R30): ONLY_IN_CLOUD over a sealed payload that holds the redacted request and the *shape* of the
     * gathered data (paths, kinds, counts) — never note text or values. Returns screen statements as plain text.
     */
    suspend fun genui(payload: CloudPayload): AiResult<String> {
        requireCloud()
        val t0 = SystemClock.elapsedRealtime()
        try {
            val r = cloudCall { it.generateContent(payload.text) }
            return AiResult(r.text?.trim().orEmpty(), sourceOf(r.inferenceSource), SystemClock.elapsedRealtime() - t0)
        } catch (e: Exception) { throw AiException(classify(e), e) }
    }

    /** Deep look: ONLY_IN_CLOUD over one sealed, redacted item. */
    suspend fun deepLook(payload: CloudPayload): AiResult<String> {
        requireCloud()
        val t0 = SystemClock.elapsedRealtime()
        try {
            val r = cloudCall { it.generateContent(payload.text) }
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

/** One web page Google Search grounded an answer on. [uri] opens it (a Google redirect to the page). */
data class WebSource(val title: String, val uri: String?, val domain: String?)

/** A grounded answer: text, sources, which sentence each source supports (segment text → source indices), the widget. */
data class WebGrounded(val text: String, val sources: List<WebSource>, val supports: List<Pair<String, List<Int>>>,
                       val queries: List<String>, val widget: String?)
