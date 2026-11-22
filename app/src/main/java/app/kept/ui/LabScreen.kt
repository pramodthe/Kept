package app.kept.ui

import androidx.compose.foundation.verticalScroll

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kept.demo.DemoMemoryLoader
import app.kept.spike.Day1Spikes
import app.kept.spike.real
import app.kept.spike.RetrievalBench
import app.kept.spike.SpikeRunner
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.OnDeviceModelOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Phase-0 model lab (benchmarks and spikes), reachable from the overflow menu or via adb `--es spike`. */
@Composable
fun SpikeLab(
    runner: SpikeRunner,
    day1: Day1Spikes,
    cloud: Boolean,
    lines: List<String>,
    autoSpike: String?,
    autoOption: OnDeviceModelOption,
) {
    // Benchmarks call Gemini Nano, which refuses work once the screen is off: keep this screen on while the lab is open.
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    if (autoSpike?.startsWith("a2ui") == true) { A2uiDemo(day1.context, autoSpike.substringAfter(":", "Daniel")); return }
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
        if (autoSpike != null) runSpike(scope, autoSpike, runner, day1, autoOption)
    }

    Column(Modifier.systemBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Kept · model lab", style = MaterialTheme.typography.headlineSmall)
        val policy = app.kept.AppGraph.get(day1.context).policy.policy.collectAsState().value
        Text("Policy (${policy.source}): " + policy.asMap().entries.joinToString(" · ") { "${it.key}=${it.value}" },
            style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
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
            OutlinedButton(enabled = !busy, onClick = { run { day1.sttStatus() } }) { Text("STT status") }
            OutlinedButton(enabled = !busy, onClick = { run { day1.sttDownload() } }) { Text("STT download") }
            OutlinedButton(enabled = !busy, onClick = { run { day1.sttTranscribe() } }) { Text("STT transcribe") }
            OutlinedButton(enabled = !busy, onClick = { run { day1.embedderBenchmark() } }) { Text("Embedder") }
            OutlinedButton(enabled = !busy, onClick = { run { day1.vectorBenchmark() } }) { Text("Vector 10k") }
            OutlinedButton(enabled = !busy, onClick = { run { benchLoad(day1) } }) { Text("Load 40 golden notes") }
            OutlinedButton(enabled = !busy, onClick = { run { day1.log(RetrievalBench(day1.context, day1.log).status()) } }) { Text("Bench status") }
            Button(enabled = !busy, onClick = { run { RetrievalBench(day1.context, day1.log).b2() } }) { Text("B2 retrieval") }
            Button(enabled = !busy, onClick = { run { RetrievalBench(day1.context, day1.log).b3() } }) { Text("B3 answers") }
            Button(enabled = !busy, onClick = { run { app.kept.spike.Day5Bench(day1.context, day1.log).b4() } }) { Text("B4 agent") }
            Button(enabled = !busy, onClick = { run { app.kept.spike.Day5Bench(day1.context, day1.log).b6() } }) { Text("B6 receipts") }
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
        }
    }
}

private fun runSpike(scope: CoroutineScope, spike: String, runner: SpikeRunner, day1: Day1Spikes, option: OnDeviceModelOption) {
    scope.launch {
        try {
            if (spike.startsWith("undo:")) {   // debug: undo an agent action by audit id (cleans up test actions)
                spike.removePrefix("undo:").split(',').mapNotNull { it.trim().toLongOrNull() }.forEach { id ->
                    Log.i("Kept", "undo $id → ${app.kept.AppGraph.get(day1.context).agent.undo(id)}")
                }
                return@launch
            }
            when (spike) {
                "status" -> runner.status(option)
                "download" -> runner.download(option)
                "warmup" -> runner.warmUp(option)
                "hello" -> { runner.hello(InferenceMode.ONLY_ON_DEVICE, option); runner.hello(InferenceMode.ONLY_IN_CLOUD, option) }
                "extract" -> runner.extractionBenchmark(option)
                "stt-status" -> day1.sttStatus()
                "stt-download" -> day1.sttDownload()
                "stt-download-basic" -> day1.sttDownload(com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions.Mode.MODE_BASIC)
                "stt" -> day1.sttTranscribe()
                "stt-platform" -> day1.platformStt()
                "stt-platform-au" -> day1.platformStt("en-AU")
                "stt-platform-prepare" -> day1.platformSttPrepare()
                "embed" -> day1.embedderBenchmark()
                "vector" -> day1.vectorBenchmark()
                "bench-load" -> benchLoad(day1)
                "bench-status" -> day1.log(RetrievalBench(day1.context, day1.log).status())
                "b2" -> RetrievalBench(day1.context, day1.log).b2()
                "b3" -> RetrievalBench(day1.context, day1.log).b3()
                "bench" -> RetrievalBench(day1.context, day1.log).run { b2(); b3() }
                "cloud" -> listOf("gemini-3.5-flash-lite", SpikeRunner.CLOUD_MODEL).forEach { runner.hello(InferenceMode.ONLY_IN_CLOUD, option, it) }
                "b10" -> app.kept.spike.GraphBench(day1.context, day1.log).b10relations()
                "b13" -> app.kept.spike.GenUiBench(day1.context, day1.log).b13()
                "b14" -> app.kept.spike.DeviceBench(day1.context, day1.log).b14()
                "b16" -> app.kept.spike.DocBench(day1.context, day1.log).b16()
                "b16-fresh" -> app.kept.spike.DocBench(day1.context, day1.log).b16(fresh = true)
                "graph-real" -> app.kept.spike.GraphSpike(day1.context, day1.log).real(app.kept.AppGraph.get(day1.context))
                "graph" -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.kept.spike.GraphSpike(day1.context, day1.log).run() }
                "b4" -> app.kept.spike.Day5Bench(day1.context, day1.log).b4()
                "b6" -> app.kept.spike.Day5Bench(day1.context, day1.log).b6()
            }
        } catch (e: Exception) {
            Log.e("Kept", "auto spike failed", e)
        }
    }
}

private suspend fun benchLoad(day1: Day1Spikes) {
    val n = DemoMemoryLoader.load(day1.context, app.kept.AppGraph.get(day1.context))
    day1.log("queued $n golden notes for on-device extraction (keep the app open)")
}


/** Task 49.1: an A2UI surface compiled from the context graph and rendered with Kept's catalog. `--es spike a2ui[:Name]` */
@Composable
private fun A2uiDemo(context: android.content.Context, name: String) {
    var messages by remember { mutableStateOf<List<String>>(emptyList()) }
    var event by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(name) {
        val g = app.kept.AppGraph.get(context)
        val id = g.db.retrieval().aliases().firstOrNull { it.canonicalName.equals(name, true) || it.alias.equals(name, true) }?.entityId
        val t0 = System.nanoTime()
        // GenUI end to end: the request text goes through the same engine Ask uses (cloud writer, gate, fallback).
        val req = when (name) { "people" -> "Who are the people in my life?"; "money" -> "What did I spend money on recently?"; else -> if (" " in name) name else "Who is $name?" }
        val s = app.kept.genui.GenUiEngine(g).screen(g.ask.parse(req, java.time.LocalDate.now()))
        messages = s?.messages.orEmpty()
        Log.i("Kept", "genui demo: ${s?.source} ${s?.parts?.map { it.component }} ${s?.errors}")
        Log.i("Kept", "a2ui: compiled ${messages.size} messages for $name in ${"%.1f".format((System.nanoTime() - t0) / 1e6)} ms")
        messages.forEach { Log.i("KeptA2ui", it.take(900)) }
    }
    Column(Modifier.systemBarsPadding().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("A2UI · generated from the context graph", style = MaterialTheme.typography.labelMedium)
        app.kept.ui.a2ui.KeptSurfaceHost(messages, onEvent = { e ->
            event = "${e.type} ${e.context}"; Log.i("Kept", "a2ui event: ${e.type} from ${e.componentId} context=${e.context}")
        })
        event?.let { Text("Event received: $it", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
    }
}
