package app.kept.config

import android.util.Log
import app.kept.retrieval.RankerWeights
import com.google.firebase.Firebase
import com.google.firebase.ai.OnDeviceModelOption
import com.google.firebase.auth.auth
import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException
import com.google.firebase.remoteconfig.remoteConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** Runtime policy (design.md §11, R18). Every value has a bundled default; Remote Config overrides when available. */
data class Policy(
    val cloudModelName: String = "gemini-3.8-flash",
    /** Used when the primary cloud model reports overload (free tier "high demand", measured Day 6). */
    val cloudFallbackModel: String = "gemini-3.5-flash-lite",
    /**
     * The cloud model that extracts facts for memory. What it extracts is stored for good, so this is the stronger
     * model even where [cloudModelName] is set to a lighter one; [cloudFallbackModel] takes over if it is overloaded.
     */
    val memoryModelName: String = "gemini-3.8-flash",
    /** Design default was PREVIEW_FAST; on the reference device STABLE already is Nano 4 Fast and PREVIEW_* return 606. */
    val onDeviceModelOption: String = "STABLE",
    val reflectEnabled: Boolean = true,
    val deeplookEnabled: Boolean = true,
    val reflectIncludeRelationshipLabels: Boolean = true,
    val askContextChars: Int = 5_000,
    val ranker: RankerWeights = RankerWeights(),
    val source: String = "bundled defaults",
) {
    fun modelOption(): OnDeviceModelOption = when (onDeviceModelOption.uppercase()) {
        "PREVIEW" -> OnDeviceModelOption.PREVIEW
        "PREVIEW_FAST" -> OnDeviceModelOption.PREVIEW_FAST
        else -> OnDeviceModelOption.STABLE
    }

    fun asMap(): Map<String, String> = linkedMapOf(
        "cloud_model_name" to cloudModelName, "cloud_fallback_model" to cloudFallbackModel, "ondevice_model_option" to onDeviceModelOption,
        "reflect_enabled" to "$reflectEnabled", "deeplook_enabled" to "$deeplookEnabled",
        "reflect_include_relationship_labels" to "$reflectIncludeRelationshipLabels",
        "ask_context_chars" to "$askContextChars",
        "ranker_weights" to """{"vector":${ranker.vector},"lexical":${ranker.lexical},"graph":${ranker.graph},"tau_days":${ranker.tauDays},"recency_floor":${ranker.recencyFloor}}""",
    )
}

class PolicyRepository(private val cloudConfigured: Boolean) {
    private val defaults = Policy()
    private val _policy = MutableStateFlow(defaults)
    val policy: StateFlow<Policy> = _policy
    val current get() = _policy.value

    /** Fetch-and-activate on start plus real-time updates; anonymous install identity (R18.1, R24). */
    fun start() {
        if (!cloudConfigured) { Log.i(TAG, "no Firebase project — using bundled defaults"); return }
        runCatching { if (Firebase.auth.currentUser == null) Firebase.auth.signInAnonymously() }
            .onFailure { Log.w(TAG, "anonymous auth unavailable: ${it.message}") }
        val rc = Firebase.remoteConfig
        rc.setDefaultsAsync(defaults.asMap())
        rc.fetchAndActivate().addOnCompleteListener { publish("remote config") }
        rc.addOnConfigUpdateListener(object : ConfigUpdateListener {
            override fun onUpdate(configUpdate: ConfigUpdate) { rc.activate().addOnCompleteListener { publish("remote config (live)") } }
            override fun onError(error: FirebaseRemoteConfigException) { Log.w(TAG, "config update error: ${error.message}") }
        })
    }

    private fun publish(source: String) {
        val rc = Firebase.remoteConfig
        fun str(k: String, d: String) = rc.getString(k).ifBlank { d }
        val w = runCatching { JSONObject(rc.getString("ranker_weights")) }.getOrNull()
        _policy.value = Policy(
            cloudModelName = str("cloud_model_name", defaults.cloudModelName),
            cloudFallbackModel = str("cloud_fallback_model", defaults.cloudFallbackModel),
            memoryModelName = str("memory_cloud_model", defaults.memoryModelName),
            onDeviceModelOption = str("ondevice_model_option", defaults.onDeviceModelOption),
            reflectEnabled = rc.getBoolean("reflect_enabled"),
            deeplookEnabled = rc.getBoolean("deeplook_enabled"),
            reflectIncludeRelationshipLabels = rc.getBoolean("reflect_include_relationship_labels"),
            askContextChars = rc.getLong("ask_context_chars").toInt().takeIf { it > 0 } ?: defaults.askContextChars,
            ranker = w?.let {
                RankerWeights(it.optDouble("vector", 1.0), it.optDouble("lexical", 1.0), it.optDouble("graph", 1.2),
                    it.optDouble("tau_days", 365.0), it.optDouble("recency_floor", 0.5))
            } ?: defaults.ranker,
            source = source,
        )
        Log.i(TAG, "policy from $source: ${_policy.value.asMap()}")
    }

    companion object { const val TAG = "KeptPolicy" }
}
