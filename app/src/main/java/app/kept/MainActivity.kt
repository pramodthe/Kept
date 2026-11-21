package app.kept

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kept.spike.SpikeRunner
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.OnDeviceModelOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Phase 0 "spike lab". Can also be driven from adb:
 *   adb shell am start -n app.kept/.MainActivity --es spike extract --es option PREVIEW_FAST
 * spike ∈ {status, download, warmup, hello, extract}; option ∈ {STABLE, PREVIEW, PREVIEW_FAST}
 */
class MainActivity : ComponentActivity() {

    private val lines = mutableStateListOf<String>()
    private val log: (String) -> Unit = { msg -> Log.i(KeptApplication.TAG, msg); runOnUiThread { lines += msg } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runner = SpikeRunner(applicationContext, log)
        val cloud = (application as KeptApplication).cloudConfigured
        // Run an adb-requested spike only on first creation (not on configuration-change recreation),
        // otherwise two runs overlap and trip the on-device quota.
        val autoSpike = if (savedInstanceState == null) intent.getStringExtra("spike") else null
        // On the reference device STABLE already resolves to nano-v4-fast (Gemini Nano 4 Fast).
        val autoOption = intent.getStringExtra("option")?.let(::optionOf) ?: OnDeviceModelOption.STABLE

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    SpikeLab(runner, cloud, lines, autoSpike, autoOption)
                }
            }
        }
    }

    companion object {
        fun optionOf(s: String): OnDeviceModelOption = when (s.uppercase()) {
            "STABLE" -> OnDeviceModelOption.STABLE
            "PREVIEW" -> OnDeviceModelOption.PREVIEW
            "PREVIEW_FAST" -> OnDeviceModelOption.PREVIEW_FAST
            else -> OnDeviceModelOption.STABLE
        }
    }
}

@Composable
private fun SpikeLab(
    runner: SpikeRunner,
    cloud: Boolean,
    lines: List<String>,
    autoSpike: String?,
    autoOption: OnDeviceModelOption,
) {
    val scope = rememberCoroutineScope()
    var option by remember { mutableStateOf(autoOption) }
    var busy by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch { try { block() } catch (e: Exception) { Log.e("Kept", "spike failed", e) } finally { busy = false } }
    }

    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) listState.animateScrollToItem(lines.size - 1) }
    LaunchedEffect(autoSpike) {
        if (autoSpike != null) runSpike(scope, autoSpike, runner, autoOption)
    }

    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Kept · spike lab", style = MaterialTheme.typography.headlineSmall)
        Text(if (cloud) "Firebase project: configured" else "Firebase project: NOT configured (on-device only)",
            style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(OnDeviceModelOption.STABLE, OnDeviceModelOption.PREVIEW, OnDeviceModelOption.PREVIEW_FAST).forEach { o ->
                FilterChip(selected = option == o, onClick = { option = o }, label = { Text(o.toString()) })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(enabled = !busy, onClick = { run { runner.status(option) } }) { Text("Status") }
            OutlinedButton(enabled = !busy, onClick = { run { runner.download(option) } }) { Text("Download") }
            OutlinedButton(enabled = !busy, onClick = { run { runner.warmUp(option) } }) { Text("Warm up") }
            OutlinedButton(enabled = !busy, onClick = { run { runner.hello(InferenceMode.ONLY_ON_DEVICE, option) } }) { Text("Hello on-device") }
            OutlinedButton(enabled = !busy && cloud, onClick = { run { runner.hello(InferenceMode.ONLY_IN_CLOUD, option) } }) { Text("Hello cloud") }
            Button(enabled = !busy, onClick = { run { runner.extractionBenchmark(option) } }) { Text("Run extraction spike") }
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
        }
    }
}

private fun runSpike(scope: CoroutineScope, spike: String, runner: SpikeRunner, option: OnDeviceModelOption) {
    scope.launch {
        try {
            when (spike) {
                "status" -> runner.status(option)
                "download" -> runner.download(option)
                "warmup" -> runner.warmUp(option)
                "hello" -> { runner.hello(InferenceMode.ONLY_ON_DEVICE, option); runner.hello(InferenceMode.ONLY_IN_CLOUD, option) }
                "extract" -> runner.extractionBenchmark(option)
            }
        } catch (e: Exception) {
            Log.e("Kept", "auto spike failed", e)
        }
    }
}
