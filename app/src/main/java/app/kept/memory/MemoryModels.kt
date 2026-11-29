package app.kept.memory

import app.kept.core.ai.AiClient
import app.kept.core.privacy.CloudPayload

/**
 * The model calls memory makes: Gemini Nano on the phone, and cloud Gemini for a sealed payload. One place, so a test
 * can stand in for the models and see exactly what each one is given.
 */
interface MemoryModels {
    /** The usual cloud model, e.g. "gemini-3.8-flash" (for the privacy ledger). */
    val cloudModel: String

    /** The cloud model that answered the last call (the fallback when the usual one was overloaded); "" before one. */
    val lastCloudModel: String

    /**
     * Lists the names in a text, on the phone.
     *
     * @throws app.kept.core.ai.AiException If Gemini Nano can't answer.
     */
    suspend fun spotNames(text: String): SpottedNames

    /**
     * Extracts the facts of one message on the phone, as structured output.
     *
     * @param prompt The memory library's extraction prompt followed by the message.
     * @throws app.kept.core.ai.AiException If Gemini Nano can't answer.
     */
    suspend fun extractOnPhone(prompt: String): MemExtraction

    /**
     * Plain text from the phone's model.
     *
     * @throws app.kept.core.ai.AiException If Gemini Nano can't answer.
     */
    suspend fun textOnPhone(prompt: String): String

    /** The phone's model, e.g. "gemini-nano". */
    suspend fun phoneModelName(): String

    /**
     * Plain text from cloud Gemini over a sealed payload (names already hidden).
     *
     * @param model Another cloud model for this call; null uses the usual one.
     * @param quick Think as little as possible and answer the same way every time (for extraction).
     * @throws app.kept.core.ai.AiException If the cloud call failed.
     */
    suspend fun cloudText(payload: CloudPayload, model: String?, quick: Boolean): String
}

/** The app's models, through [AiClient]. */
class AiMemoryModels(private val ai: AiClient) : MemoryModels {
    override val cloudModel: String get() = ai.cloudModel
    override val lastCloudModel: String get() = ai.lastCloudModel
    override suspend fun spotNames(text: String) = ai.spotNames(text).value
    override suspend fun extractOnPhone(prompt: String) = ai.memoryExtract(prompt).value
    override suspend fun textOnPhone(prompt: String) = ai.onDeviceText(prompt).value
    override suspend fun phoneModelName() = ai.onDeviceModelName()
    override suspend fun cloudText(payload: CloudPayload, model: String?, quick: Boolean) = ai.cloudText(payload, model, quick = quick).value
}
