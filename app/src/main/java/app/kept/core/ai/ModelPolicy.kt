package app.kept.core.ai

import com.google.firebase.ai.OnDeviceModelOption

/**
 * The models [AiClient] calls: the part of Kept's Remote Config policy that is about models (see `config.Policy`).
 *
 * @property cloudModelName The cloud model for most calls, e.g. "gemini-3.8-flash".
 * @property cloudFallbackModel The lighter model used when the main one reports overload, e.g. "gemini-3.5-flash-lite".
 * @property onDeviceModelOption Which Gemini Nano build: "STABLE", "PREVIEW" or "PREVIEW_FAST".
 */
data class ModelPolicy(
    val cloudModelName: String = "gemini-3.8-flash",
    val cloudFallbackModel: String = "gemini-3.5-flash-lite",
    val onDeviceModelOption: String = "STABLE",
) {
    /** [onDeviceModelOption] as Firebase's option; anything unknown is STABLE. */
    fun modelOption(): OnDeviceModelOption = when (onDeviceModelOption.uppercase()) {
        "PREVIEW" -> OnDeviceModelOption.PREVIEW
        "PREVIEW_FAST" -> OnDeviceModelOption.PREVIEW_FAST
        else -> OnDeviceModelOption.STABLE
    }
}
