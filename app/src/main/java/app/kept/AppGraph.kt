package app.kept

import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import app.kept.ai.AiClient
import app.kept.capture.Transcriber
import app.kept.capture.VoiceRecorder
import app.kept.data.KeptDatabase
import app.kept.data.Note
import app.kept.extract.ExtractionWriter
import app.kept.extract.Extractor
import app.kept.pipeline.EmbedWorker
import app.kept.pipeline.ForegroundDrainer
import app.kept.pipeline.JobQueue
import app.kept.retrieval.AskEngine
import app.kept.retrieval.GemmaEmbedder
import app.kept.retrieval.HybridRanker
import app.kept.retrieval.VectorIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Manual dependency graph (Hilt was dropped to save build time; see tasks.md 3.2). */
class AppGraph private constructor(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = KeptDatabase.create(context)
    val ai = AiClient(cloudConfigured = (context.applicationContext as? KeptApplication)?.cloudConfigured == true)
    val queue = JobQueue(db)
    val embedder = GemmaEmbedder(context)
    val recorder = VoiceRecorder(context)
    val transcriber = Transcriber(context)
    val drainer = ForegroundDrainer(db, queue, Extractor(ai), ExtractionWriter(db), { embedder.modelId }, scope)
    val notes = NoteRepository(this)
    val vectorIndex = VectorIndex(db, embedder.modelId, embedder.dims)
    val ranker = HybridRanker(db, embedder, vectorIndex)
    val ask = AskEngine(db, ai, ranker)
    val cloud = app.kept.privacy.CloudFeatures(db, ai)

    private fun start() {
        scope.launch {
            queue.recover()
            reembedIfModelChanged()
            launch(Dispatchers.Main) { ProcessLifecycleOwner.get().lifecycle.addObserver(drainer) }
            EmbedWorker.kick(context)
            queue.wake.filter { it == "embed" }.collect { EmbedWorker.kick(context) }
        }
    }

    /** Task 10.3: embeddings from another model id are stale — queue every live note for re-embedding. */
    private suspend fun reembedIfModelChanged() {
        if (db.retrieval().staleEmbeddingCount(embedder.modelId) > 0)
            db.retrieval().liveNotes().forEach { queue.enqueueEmbed(it.id, it.text, embedder.modelId) }
        // Self-heal: any live note without chunks (e.g. queued while Nano was unavailable) gets embedded now.
        db.retrieval().notesWithoutChunks().forEach { queue.enqueueEmbed(it.id, it.text, embedder.modelId + ":capture") }
    }

    companion object {
        @Volatile private var instance: AppGraph? = null
        fun get(context: Context): AppGraph = instance ?: synchronized(this) {
            instance ?: AppGraph(context.applicationContext).also { instance = it; it.start() }
        }
    }
}

/** Capture use-cases (R1, R2). Every new note is persisted first, then queued — nothing is lost if the app dies. */
class NoteRepository(private val g: AppGraph) {

    suspend fun addText(text: String, noteDate: LocalDate, mood: String? = null, kind: String = Note.Kind.TEXT, sourceApp: String? = null): Long {
        val note = Note(createdAt = System.currentTimeMillis(), noteDate = noteDate.toString(), kind = kind,
            text = text.trim(), mood = mood, sourceApp = sourceApp)
        val id = g.db.notes().insert(note)
        g.queue.enqueueExtract(note.copy(id = id))
        embedNow(id, note.text)
        return id
    }

    /** Voice note: saved with its audio immediately, transcribed on-device, then queued for extraction. */
    suspend fun addVoice(wav: java.io.File, noteDate: LocalDate, mood: String? = null): Long {
        val id = g.db.notes().insert(Note(createdAt = System.currentTimeMillis(), noteDate = noteDate.toString(),
            kind = Note.Kind.VOICE, text = "", mood = mood, mediaPath = wav.absolutePath, status = Note.Status.PROCESSING))
        val text = try { g.transcriber.transcribe(wav) } catch (e: Exception) {
            g.db.notes().setStatus(id, Note.Status.FAILED); throw e
        }
        updateText(id, text.ifBlank { "(no speech detected)" })
        return id
    }

    /** User edits (e.g. a corrected transcript) re-run extraction for that note only (R2.5). */
    suspend fun updateText(id: Long, text: String) {
        g.db.notes().setText(id, text)
        g.db.notes().get(id)?.let { g.queue.enqueueExtract(it) }
        embedNow(id, text)
    }

    /**
     * Chunks are embedded immediately (EmbeddingGemma has no AICore quota), so a note is searchable by meaning
     * even while Gemini Nano is busy; fact vectors follow when extraction finishes.
     */
    private suspend fun embedNow(id: Long, text: String) {
        g.queue.enqueueEmbed(id, text, g.embedder.modelId + ":capture")
        g.queue.notifyEmbed()
    }

    suspend fun retry(id: Long) {
        g.db.jobs().retryFailed(id)
        g.db.notes().get(id)?.let { g.queue.enqueueExtract(it) }
    }

    suspend fun trash(id: Long) = g.db.notes().trash(id, System.currentTimeMillis())
}
