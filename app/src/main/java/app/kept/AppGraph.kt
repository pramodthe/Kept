package app.kept

import androidx.room.withTransaction
import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import app.kept.ai.AiClient
import app.kept.capture.Transcriber
import app.kept.capture.VoiceRecorder
import app.kept.data.KeptDatabase
import app.kept.data.Note
import app.kept.extract.ExtractionWriter
import app.kept.extract.Extractor
import app.kept.memory.scope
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

/** Manual dependency graph (Hilt was dropped to save build time). */
class AppGraph private constructor(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = KeptDatabase.create(context)
    val cloudConfigured = (context.applicationContext as? KeptApplication)?.cloudConfigured == true
    val policy = app.kept.config.PolicyRepository(cloudConfigured)
    val ai = AiClient(cloudConfigured) { policy.current }
    val queue = JobQueue(db)
    val embedder = GemmaEmbedder(context)
    val recorder = VoiceRecorder(context)
    val transcriber = Transcriber(context)
    /** The context graph: embedded LadybugDB (Cypher) — design.md §4.4. */
    val graphDb = app.kept.graph.GraphDb(context)
    val contextGraph: app.kept.graph.ContextGraph =
        app.kept.graph.LadybugContextGraph(graphDb, db, "${app.kept.ai.Prompts.EXTRACT_VERSION}|${app.kept.graph.Ontology.VERSION}")

    /** Keeps the graph in step with Room after any change to a note's facts (at-least-once; failures are logged). */
    /** Decision traces (task 41): recompute links, resync changed notes, close to-dos created from promises now kept. */
    private suspend fun runTraces(skip: Long? = null) {
        val (changed, kept) = app.kept.extract.Traces.run(db)
        (changed - setOfNotNull(skip)).forEach { contextGraph.syncNote(it) }
        kept.forEach { factId ->
            val a = db.actions().forFact(factId)?.takeIf { it.status == "open" } ?: return@forEach
            agent.execute(app.kept.agent.AgentOutcome.Preview(java.util.UUID.randomUUID().toString(), app.kept.agent.Tool.COMPLETE_ACTION,
                app.kept.agent.PlanArgs(actionId = a.id), "Done: ${a.text}", "Kept — a later note says it was done", "fulfils"))
        }
    }

    fun syncGraph(noteId: Long) {
        scope.launch {
            runCatching {
                contextGraph.syncNote(noteId)
                // A new note can replace earlier facts (R25.3): recompute supersession and resync what changed.
                (app.kept.extract.Supersession.run(db) - noteId).forEach { contextGraph.syncNote(it) }
                runTraces(skip = noteId)
            }.onFailure { app.kept.graph.GraphDb.warn("graph sync failed for note $noteId", it) }
        }
    }

    val drainer: ForegroundDrainer by lazy {
        ForegroundDrainer(ai, { id, text -> notes.updateText(id, text) }, db, queue, Extractor(ai), ExtractionWriter(db), { embedder.modelId }, scope,
            onNoteWritten = { syncGraph(it) }, memoryStep = { memoryIngest.step() })
    }
    val notes = NoteRepository(this)
    val vectorIndex = VectorIndex(db, embedder.modelId, embedder.dims)
    val ranker = HybridRanker(db, embedder, vectorIndex, contextGraph = contextGraph)
    val ask: AskEngine by lazy {
        AskEngine(db, ai, ranker, contextChars = { policy.current.askContextChars }, graph = contextGraph,
            memory = chatMemory, moreScope = { memoryNames.scope() })
    }
    val cloud = app.kept.privacy.CloudFeatures(db, ai)
    val reminders = app.kept.agent.ReminderScheduler(context)
    val agent = app.kept.agent.Agent(db, ai, ranker, reminders) { id ->
        db.notes().get(id)?.let { queue.enqueueExtract(it); queue.enqueueEmbed(it.id, it.text, embedder.modelId + ":capture"); queue.notifyEmbed() }
    }
    /** One front door, separate agents (spec/agent-architecture.md): the router picks device, Kept action, memory or general. */
    val router = app.kept.agent.Router(db, ai)
    val general = app.kept.agent.GeneralAgent(db, ai)
    val textTask = app.kept.agent.TextTaskAgent(db, ai)
    val labs = app.kept.health.LabReports(db)
    val medicines = app.kept.health.Medicines(db)
    /** Memory's LLM: Gemini Nano on the phone unless the user chose cloud Gemini (names hidden first). */
    val memoryIndex = app.kept.memory.MemoryIndexDatabase.create(context).index()
    val memoryNames = app.kept.memory.StoredNameBook(memoryIndex)
    val memoryModel = app.kept.memory.KeptChatModel(ai, db.ledger(),
        scope = { app.kept.privacy.Redactor.scopeFrom(db.retrieval().aliases()) }, names = memoryNames,
        // Without a Firebase project there is no cloud: everything is extracted on the phone.
        where = { if (cloudConfigured) app.kept.memory.MemoryPrefs.where(context) else app.kept.memory.KeptChatModel.Where.ON_DEVICE })
    /** The one memory file (relate-memory on Relate). Exactly one per process: Relate allows a single writer. */
    val memory = app.kept.memory.KeptMemory(java.io.File(context.filesDir, "memory.rl"), memoryModel, app.kept.memory.GemmaMemoryEmbedder(embedder))
    /** Saves notes and chat turns to memory; their facts are extracted by the foreground drainer. */
    val memoryIngest = app.kept.memory.MemoryIngest(memory, memoryModel, memoryIndex, docType = { db.docs().get(it)?.type },
        onQueued = { queue.notify(ForegroundDrainer.MEMORY_WAKE) })

    /** Memory for Ask: recall before an answer, a trace of how it was answered, thumbs up and down. */
    val chatMemory = app.kept.memory.ChatMemory(memory, memoryIndex)

    /** Memory work that must not hold up the caller (saving embeds the text, about a second); failures are logged. */
    fun toMemory(what: String, block: suspend app.kept.memory.MemoryIngest.() -> Unit) {
        scope.launch { runCatching { memoryIngest.block() }.onFailure { android.util.Log.w(app.kept.memory.MemoryIngest.TAG, "$what failed", it) } }
    }
    /** Health (task 54): profile, food, weight and movement on the phone; meal photos analysed by Gemini in the cloud. */
    val health = app.kept.health.Health(context, db, ai, cloudConfigured)
    val device = app.kept.agent.device.DeviceAgent(context, db, ai, agent, cloudConfigured).also { d -> agent.deviceUndo = { d.undo(it) } }

    private fun start() {
        // The opt-in morning brief survives "Delete everything" (which cancels all scheduled work) and app updates.
        if (app.kept.genui.MorningBrief.enabled(context)) runCatching { app.kept.genui.MorningBrief.schedule(context) }
        queue.onNoteReady = { note -> toMemory("saving note ${note.id}") { noteReady(note) } }
        scope.launch {
            queue.recover()
            launch(Dispatchers.Main) { policy.start() }
            launch { policy.policy.collect { ranker.weights = it.ranker } }
            reembedIfModelChanged()
            launch {
                runCatching {
                    contextGraph.backfillIfNeeded()
                    app.kept.extract.RelationMaintenance.runIfNeeded(context, db).forEach { contextGraph.syncNote(it) }
                    app.kept.extract.SummaryRepair.run(db).forEach { contextGraph.syncNote(it) }
                    app.kept.extract.Supersession.run(db).forEach { contextGraph.syncNote(it) }
                    runTraces()
                }.onFailure { app.kept.graph.GraphDb.warn("graph backfill/maintenance failed", it) }
            }
            launch(Dispatchers.Main) { ProcessLifecycleOwner.get().lifecycle.addObserver(drainer) }
            // The memory file is closed while the app is in the background: Android can kill the process without warning.
            launch(Dispatchers.Main) {
                ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
                    override fun onStart(owner: androidx.lifecycle.LifecycleOwner) = memory.onForeground()
                    override fun onStop(owner: androidx.lifecycle.LifecycleOwner) { scope.launch { memory.onBackground() } }
                })
            }
            EmbedWorker.kick(context)
            app.kept.pipeline.OcrWorker.kick(context)
            queue.wake.filter { it == "embed" }.collect { EmbedWorker.kick(context) }
        }
    }

    /** Task 10.3: embeddings from another model id are stale — queue every live note for re-embedding. */
    private suspend fun reembedIfModelChanged() {
        if (db.retrieval().staleEmbeddingCount(embedder.modelId) > 0)
            db.retrieval().liveNotes().forEach { queue.enqueueEmbed(it.id, it.text, embedder.modelId) }
        // Prompt upgrade: notes extracted with an older prompt version are queued again (dedupe key includes the version).
        db.retrieval().notesWithOldPrompt(app.kept.ai.Prompts.EXTRACT_VERSION).forEach { queue.enqueueExtract(it) }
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

    /** Photo note (R13.1): the image is copied into private storage, then OCR → extraction run in the background. */
    suspend fun addPhoto(source: android.net.Uri, noteDate: LocalDate): Long {
        val dir = java.io.File(g.context.filesDir, "photos").apply { mkdirs() }
        val file = java.io.File(dir, "photo-${System.currentTimeMillis()}.jpg")
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            g.context.contentResolver.openInputStream(source)!!.use { i -> file.outputStream().use { i.copyTo(it) } }
        }
        return addPhotoFile(file, noteDate)
    }

    suspend fun addPhotoFile(file: java.io.File, noteDate: LocalDate): Long {
        val id = g.db.notes().insert(Note(createdAt = System.currentTimeMillis(), noteDate = noteDate.toString(),
            kind = Note.Kind.PHOTO, text = "", mediaPath = file.absolutePath, status = Note.Status.PROCESSING))
        g.db.jobs().insert(app.kept.data.Job(noteId = id, kind = app.kept.data.Job.Kind.OCR,
            dedupeKey = "ocr:$id:${file.name}", updatedAt = System.currentTimeMillis()))
        app.kept.pipeline.OcrWorker.kick(g.context)
        return id
    }

    /** Document (PDF) note: copied into private storage, then every page is read on the phone and organised like a photo. */
    suspend fun addDocument(source: android.net.Uri, noteDate: LocalDate): Long {
        val dir = java.io.File(g.context.filesDir, "docs").apply { mkdirs() }
        val file = java.io.File(dir, "doc-${System.currentTimeMillis()}.pdf")
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            g.context.contentResolver.openInputStream(source)!!.use { i -> file.outputStream().use { i.copyTo(it) } }
        }
        return addDocumentFile(file, noteDate)
    }

    suspend fun addDocumentFile(file: java.io.File, noteDate: LocalDate): Long {
        val id = g.db.notes().insert(Note(createdAt = System.currentTimeMillis(), noteDate = noteDate.toString(),
            kind = Note.Kind.DOCUMENT, text = "", mediaPath = file.absolutePath, status = Note.Status.PROCESSING))
        g.db.jobs().insert(app.kept.data.Job(noteId = id, kind = app.kept.data.Job.Kind.OCR,
            dedupeKey = "ocr:$id:${file.name}", updatedAt = System.currentTimeMillis()))
        app.kept.pipeline.OcrWorker.kick(g.context)
        return id
    }

    /** Anything shared or picked: a PDF becomes a document note, an image a photo note. */
    suspend fun addFile(source: android.net.Uri, mime: String?, noteDate: LocalDate): Long =
        if (mime == "application/pdf" || source.toString().lowercase().endsWith(".pdf")) addDocument(source, noteDate) else addPhoto(source, noteDate)

    suspend fun retry(id: Long) {
        g.db.jobs().retryFailed(id)
        g.db.notes().get(id)?.let { g.queue.enqueueExtract(it) }
    }

    suspend fun trash(id: Long) { g.db.notes().trash(id, System.currentTimeMillis()); g.syncGraph(id); g.toMemory("removing note $id") { noteGone(id) } }

    /** Bring a trashed note back (Undo straight after "Move to trash"), with what Kept learned from it. */
    suspend fun restore(id: Long) {
        g.db.noteEdits().restore(id); g.syncGraph(id)
        g.db.notes().get(id)?.let { note -> g.toMemory("restoring note $id") { noteReady(note) } }
    }

    /**
     * Undo straight after keeping something: the note goes for good, with everything learned only from it (facts,
     * people and things no other note mentions, vectors, its photo), as if it was never told. Trash is for older notes.
     */
    suspend fun discard(id: Long) {
        val media = g.db.notes().get(id)?.mediaPath
        g.db.withTransaction {
            g.db.notes().deleteHard(id)
            g.db.graph().deleteOrphanModelFacts(); g.db.graph().deleteOrphanEntities(); g.db.graph().deleteOrphanEmbeddings()
        }
        media?.let { kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { java.io.File(it).delete() } } }
        g.syncGraph(id)
        g.toMemory("removing note $id") { noteGone(id) }
    }

    /** Keep / Forget on a fact under review (R5.4) — mirrored into the context graph. */
    suspend fun setFactState(factId: Long, state: String) {
        g.db.graph().setFactState(factId, state)
        g.db.retrieval().noteIdForFact(factId)?.let { g.syncGraph(it) }
    }
}
