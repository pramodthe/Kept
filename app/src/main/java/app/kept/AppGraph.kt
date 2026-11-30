package app.kept

import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.room.withTransaction
import app.kept.capture.Transcriber
import app.kept.capture.VoiceRecorder
import app.kept.core.ai.AiClient
import app.kept.core.data.KeptDatabase
import app.kept.core.data.Note
import app.kept.memory.scope
import app.kept.pipeline.EmbedWorker
import app.kept.pipeline.ForegroundDrainer
import app.kept.pipeline.ProcessingQueue
import app.kept.retrieval.AskEngine
import app.kept.retrieval.GemmaEmbedder
import app.kept.retrieval.HybridRanker
import app.kept.retrieval.VectorIndex
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/** Manual dependency graph (Hilt was dropped to save build time). */
class AppGraph private constructor(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = KeptDatabase.create(context)
    val cloudConfigured = (context.applicationContext as? KeptApplication)?.cloudConfigured == true
    val policy = app.kept.config.PolicyRepository(cloudConfigured)
    val ai = AiClient(cloudConfigured) { policy.current.models }
    val queue = ProcessingQueue(db)
    val embedder = GemmaEmbedder(context)
    val recorder = VoiceRecorder(context)
    val transcriber = Transcriber(context)
    val drainer: ForegroundDrainer by lazy {
        ForegroundDrainer(ai, { id, text -> notes.updateText(id, text) }, db, queue, { embedder.modelId }, scope, memoryStep = { sources.step() })
    }
    val notes = NoteRepository(this)
    val vectorIndex = VectorIndex(db, embedder.modelId, embedder.dims)
    val ranker = HybridRanker(db, embedder, vectorIndex)
    val ask: AskEngine by lazy {
        AskEngine(db, ai, ranker, contextChars = { policy.current.askContextChars }, agent = memoryAgent)
    }
    val reminders = app.kept.agent.ReminderScheduler(context)
    val agent = app.kept.agent.tasks.Agent(db, ai, ranker, reminders) { id ->
        db.notes().get(id)?.let { queue.enqueueExtract(it); queue.enqueueEmbed(it.id, it.text, embedder.modelId + ":capture"); queue.notifyEmbed() }
    }
    /** One front door, separate agents (spec/agent-architecture.md): the router picks device, Kept action, memory or general. */
    val router = app.kept.agent.Router(ai)
    val general = app.kept.agent.general.GeneralAgent(db, ai)
    val textTask = app.kept.agent.tasks.TextTaskAgent(db, ai)
    val labs = app.kept.health.LabReports(db)
    val medicines = app.kept.health.Medicines(db)
    /** Memory's LLM: Gemini Nano on the phone unless the user chose cloud Gemini (names hidden first). */
    val memoryIndex = app.kept.memory.MemoryIndexDatabase.create(context).index()
    val memoryNames = app.kept.memory.StoredNameBook(memoryIndex)
    val memoryModel = app.kept.memory.KeptChatModel(app.kept.memory.AiMemoryModels(ai), db.ledger(),
        scope = { cloudScope() }, names = memoryNames,
        // Without a Firebase project there is no cloud: everything is extracted on the phone.
        where = { if (cloudConfigured) app.kept.memory.MemoryPrefs.where(context) else app.kept.memory.KeptChatModel.Where.ON_DEVICE },
        cloudModel = { policy.current.memoryModelName })
    /** The model behind the agent when it answers on the phone: Gemini Nano, no tools. */
    private val phoneAgentModel = app.kept.memory.KeptChatModel(app.kept.memory.AiMemoryModels(ai), db.ledger(), scope = { cloudScope() }, names = memoryNames,
        where = { app.kept.memory.KeptChatModel.Where.ON_DEVICE })
    /** The one memory file (relate-memory on Relate). Exactly one per process: Relate allows a single writer. */
    val memory = app.kept.memory.KeptMemory(java.io.File(context.filesDir, "memory.rl"), memoryModel, app.kept.memory.GemmaMemoryEmbedder(embedder),
        ontology = app.kept.memory.KeptOntology.load(context))
    /**
     * The names to hide before any cloud call: the people, places and organisations in memory, and every name found
     * in the user's notes. Throws if memory can't be read, so nothing is sent with names unhidden.
     */
    suspend fun cloudScope(): List<app.kept.core.privacy.ScopeEntity> {
        val entities = memory.use { m ->
            m.client.db.run("MATCH (e:Entity {user_id: \$user}) RETURN e.name AS name, e.type AS type, e.aliases AS aliases", "user" to app.kept.memory.KeptMemory.USER)
        }.map { row -> Triple(row["name"]?.toString().orEmpty(), row["type"]?.toString().orEmpty(), (row["aliases"] as? List<*>).orEmpty().map { it.toString() }) }
        return app.kept.core.privacy.CloudScope.build(memoryNames.all(), entities)
    }

    /** The user's notes and documents, as memory's sources. */
    val notesConnector = app.kept.memory.sources.NotesConnector(db)
    /**
     * Keeps memory's sources in step with the user's own things and learns from them, a part at a time (see
     * SourceSync). The context graph: one memory that learns from the chat and from these sources.
     */
    val sources = app.kept.memory.sources.SourceSync(memory, memoryModel, memoryNames,
        connectors = listOf(notesConnector, app.kept.memory.sources.CalendarConnector(context), app.kept.memory.sources.ContactsConnector(context)),
        // Notes always; the calendar and starred contacts only when the user switched them on in Settings.
        enabled = { c ->
            when (c) {
                is app.kept.memory.sources.CalendarConnector -> app.kept.memory.MemoryPrefs.calendar(context)
                is app.kept.memory.sources.ContactsConnector -> app.kept.memory.MemoryPrefs.contacts(context)
                else -> true
            }
        })

    /** What memory learned from each note, for the note page. */
    val noteMemory = app.kept.memory.NoteMemory(memory, sources)
    /** Ask's memory agent: cloud Gemini (names hidden) picks memory tools itself; off when the user keeps organising on the phone. */
    /**
     * Ask's cloud memory agent: Google ADK with relate-memory as its memory. Its model is cloud Gemini behind Kept's
     * privacy rules (PrivateModel); Kept's own tool finds documents.
     */
    private val adkMemoryAgent = app.kept.memory.adk.AdkMemoryAgent(memory,
        model = { health ->
            app.kept.memory.adk.PrivateModel.firebase(listOf(policy.current.memoryModelName, policy.current.cloudFallbackModel), db.ledger(),
                scope = { cloudScope() }, guard = health)
        },
        otherTools = { listOf(app.kept.memory.adk.FindDocumentsTool(db)) })
    /**
     * Think ahead's agent (agent/loop): cloud Gemini with the context graph at hand, behind the same privacy rules. Health
     * items are not left out: the user turned Think ahead on knowing that (agent-v2.md decision 18).
     */
    val thinkAgent = app.kept.memory.adk.ThinkAgent(memory) {
        app.kept.memory.adk.PrivateModel.firebase(listOf(policy.current.thinkModelName, policy.current.cloudModelName), db.ledger(),
            scope = { cloudScope() }, guard = app.kept.memory.HealthGuard.NONE, feature = "think_ahead")
    }
    val memoryAgent = app.kept.memory.MemoryAgent(memory, cloud = adkMemoryAgent, phone = phoneAgentModel, names = memoryModel,
        healthSessions = { sources.healthSessions() }, session = { app.kept.memory.MemoryPrefs.chatSession(context) }) { memoryInCloud() }

    /**
     * Returns true if memory may use cloud Gemini now: the cloud is set up, the user chose cloud for memory in
     * Settings, and the phone is online (offline, a cloud call would wait about 20 s for a connection timeout first).
     * Memory's answers and the cards laid out from memory both follow it.
     */
    fun memoryInCloud(): Boolean = cloudConfigured &&
        app.kept.memory.MemoryPrefs.where(context) == app.kept.memory.KeptChatModel.Where.CLOUD && app.kept.core.ai.Online.now(context)

    /**
     * Saves a note to memory as a source (searchable at once), or forgets it if it has no words or is in the trash, and
     * starts learning from it. Runs in the background: saving embeds the text (about a second); failures are logged.
     */
    fun noteToMemory(noteId: Long) {
        scope.launch {
            runCatching {
                val item = db.notes().get(noteId)?.let { notesConnector.item(it) }
                if (item != null) sources.put(item) else sources.remove(app.kept.memory.sources.NotesConnector.idOf(noteId))
                learnSoon()
            }.onFailure { android.util.Log.w(app.kept.memory.sources.SourceSync.TAG, "memory for note $noteId failed", it) }
        }
    }

    /** Starts learning what waits: in the background job and, while Kept is open, the foreground drainer (Gemini Nano works then). */
    fun learnSoon() {
        app.kept.memory.sources.SourceLearnWorker.kick(context)
        queue.notify(ForegroundDrainer.MEMORY_WAKE)
    }

    /** Brings memory's sources up to date (e.g. after a source was switched on or off in Settings), then learns. */
    fun syncSources() {
        scope.launch {
            runCatching { sources.sync(); learnSoon() }.onFailure { android.util.Log.w(app.kept.memory.sources.SourceSync.TAG, "source sync failed", it) }
        }
    }

    /** Empties memory and Kept's bookkeeping for it ("Delete everything"). Names found so far are forgotten too. */
    suspend fun forgetMemory() {
        memory.use { it.forget(app.kept.memory.KeptMemory.USER) }
        memoryIndex.clearMessages(); memoryIndex.clearNames()
    }
    /** Health (task 54): profile, food, weight and movement on the phone; meal photos analysed by Gemini in the cloud. */
    val health = app.kept.health.Health(context, db, ai, cloudConfigured)
    val device = app.kept.agent.device.DeviceAgent(context, db, ai, agent, cloudConfigured).also { d -> agent.deviceUndo = { d.undo(it) } }

    private fun start() {
        // The opt-in morning brief survives "Delete everything" (which cancels all scheduled work) and app updates.
        if (app.kept.genui.MorningBrief.enabled(context)) runCatching { app.kept.genui.MorningBrief.schedule(context) }
        app.kept.core.privacy.CloudScope.source = { cloudScope() }
        // Allergies, diets and dislikes the user told Kept reach the health agent (which answers on the phone).
        health.aboutUser = { noteMemory.aboutMe() }
        queue.onNoteReady = { note ->
            noteToMemory(note.id)
            // Check-ins: a new or changed note may hold an appointment or a prescription (agent-v2.md §3.8).
            app.kept.agent.loop.Loop.offer(context, "note", "ready:${note.id}:${note.text.hashCode()}", app.kept.agent.loop.Loop.PLAN)
            // Connect the dots: does this new piece connect with earlier ones? (Only with Think ahead on.)
            if (app.kept.agent.loop.Loop.thinkEnabled(context))
                app.kept.agent.loop.Loop.offer(context, "note", "connect:${note.id}:${note.text.hashCode()}", app.kept.agent.loop.Loop.CONNECT, "${note.id}")
        }
        scope.launch {
            // Memory's sources: move from the first design once, then bring every source up to date and learn.
            launch {
                runCatching {
                    app.kept.memory.sources.SourceMigration.run(memory, memoryIndex, app.kept.memory.MemoryPrefs.sourcesMigrated(context)) {
                        app.kept.memory.MemoryPrefs.setSourcesMigrated(context)
                    }
                    sources.sync()
                    learnSoon()
                }.onFailure { android.util.Log.w(app.kept.memory.sources.SourceSync.TAG, "source sync failed", it) }
            }
            queue.recover()
            launch { runCatching { app.kept.agent.loop.Loop.start(context) }.onFailure { android.util.Log.w(app.kept.agent.loop.Loop.TAG, "start failed", it) } }
            launch(Dispatchers.Main) { policy.start() }
            launch { policy.policy.collect { ranker.weights = it.ranker } }
            reembedIfModelChanged()
            launch(Dispatchers.Main) { ProcessLifecycleOwner.get().lifecycle.addObserver(drainer) }
            // The memory file is closed while the app is in the background: Android can kill the process without warning.
            launch(Dispatchers.Main) {
                ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
                    override fun onStart(owner: androidx.lifecycle.LifecycleOwner) {
                        memory.onForeground()
                        // Check-in work that needs Gemini Nano waits for the foreground: this is it.
                        if (app.kept.agent.loop.Loop.enabled(context)) app.kept.agent.loop.Loop.kick(context)
                    }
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
        g.db.jobs().insert(app.kept.core.data.Job(noteId = id, kind = app.kept.core.data.Job.Kind.OCR,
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
        g.db.jobs().insert(app.kept.core.data.Job(noteId = id, kind = app.kept.core.data.Job.Kind.OCR,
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

    suspend fun trash(id: Long) { g.db.notes().trash(id, System.currentTimeMillis()); g.noteToMemory(id) }

    /** Bring a trashed note back (Undo straight after "Move to trash"), with what Kept learned from it. */
    suspend fun restore(id: Long) {
        g.db.noteEdits().restore(id)
        g.noteToMemory(id)
    }

    /**
     * Undo straight after keeping something: the note goes for good, with everything learned only from it (facts,
     * people and things no other note mentions, vectors, its photo), as if it was never told. Trash is for older notes.
     */
    suspend fun discard(id: Long) {
        val media = g.db.notes().get(id)?.mediaPath
        g.db.withTransaction {
            g.db.notes().deleteHard(id)
            g.db.embeddings().deleteOrphans()
        }
        media?.let { kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { java.io.File(it).delete() } } }
        g.noteToMemory(id)
    }
}
