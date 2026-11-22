package app.kept.pipeline

import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.kept.ai.AiException
import app.kept.ai.AiFailure
import app.kept.data.Job
import app.kept.data.KeptDatabase
import app.kept.data.Note
import app.kept.extract.ExtractionWriter
import app.kept.extract.Extractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class DrainerStatus(
    val running: Boolean = false,
    val currentNoteId: Long? = null,
    val pausedUntil: Long? = null,
    val lastError: String? = null,
)

/**
 * Runs Gemini Nano extraction jobs only while the app is in the foreground (design.md §5.3): AICore
 * rejects background use (BACKGROUND_USE_BLOCKED), even from WorkManager or a foreground service.
 * One job at a time; exponential backoff on BUSY; 15-minute pause on battery quota.
 */
class ForegroundDrainer(
    private val ai: app.kept.ai.AiClient,
    private val photoNoteChanged: suspend (Long, String) -> Unit,
    private val db: KeptDatabase,
    private val queue: JobQueue,
    private val extractor: Extractor,
    private val writer: ExtractionWriter,
    private val embedModelId: () -> String,
    private val scope: CoroutineScope,
    /** Mirrors a freshly written note into the context graph. */
    private val onNoteWritten: suspend (Long) -> Unit = {},
) : DefaultLifecycleObserver {

    private val _status = MutableStateFlow(DrainerStatus())
    val status: StateFlow<DrainerStatus> = _status
    private var loop: kotlinx.coroutines.Job? = null
    /** ErrorCode 9 means "busy" *or* "out of quota"; several in a row across jobs is treated as quota. */
    private var consecutiveBusy = 0
    @Volatile private var pausedUntil = 0L
    private var pauses = 0

    override fun onStart(owner: LifecycleOwner) {
        if (loop?.isActive == true) return
        loop = scope.launch { drain() }
    }

    override fun onStop(owner: LifecycleOwner) {
        loop?.cancel(); loop = null
        _status.value = _status.value.copy(running = false, currentNoteId = null)
    }

    private suspend fun drain() {
        while (scope.isActive) {
            val pause = pausedUntil - JobQueue.now()
            if (pause > 0) { kotlinx.coroutines.delay(pause); consecutiveBusy = 0; _status.value = DrainerStatus(); continue }
            val job = queue.next(Job.Kind.EXTRACT)
            if (job == null) {
                _status.value = _status.value.copy(running = false, currentNoteId = null)
                val wait = queue.earliestPending(Job.Kind.EXTRACT)?.let { (it - JobQueue.now()).coerceIn(500, 60_000) } ?: 60_000
                withTimeoutOrNull(wait) { queue.wake.filter { it == Job.Kind.EXTRACT }.first() }
                continue
            }
            process(job)
        }
    }

    private suspend fun process(job: Job) {
        val note = db.notes().get(job.noteId)
        if (note == null || note.trashedAt != null) { queue.done(job); return }
        _status.value = DrainerStatus(running = true, currentNoteId = note.id)
        db.notes().setStatus(note.id, Note.Status.PROCESSING)
        try {
            structurePhoto(note, job)?.let { return }   // photo text changed → a new extract job was queued for it
            val out = extractor.run(note.noteDate, note.text)
            val s = writer.write(note.id, note.noteDate, out, note.text) {
                queue.done(job)
                queue.enqueueEmbed(note.id, note.text, embedModelId())
                db.notes().setStatus(note.id, Note.Status.PROCESSED)
            }
            queue.notifyEmbed()
            onNoteWritten(note.id)
            consecutiveBusy = 0; pauses = 0
            Log.i(TAG, "note ${note.id}: ${s.facts} facts (${s.review} review), +${s.newEntities} entities, ${out.latencyMs} ms ${out.source}")
            _status.value = DrainerStatus()
        } catch (e: CancellationException) {
            // App went to background mid-call: put the job back untouched (no attempt penalty).
            withContext(NonCancellable) {
                db.jobs().finish(job.id, Job.State.PENDING, "interrupted", 0, JobQueue.now())
                db.notes().setStatus(note.id, Note.Status.QUEUED)
            }
            throw e
        } catch (e: AiException) {
            handleFailure(job, note, e.failure, e.message ?: e.failure.name)
        } catch (e: Exception) {
            Log.e(TAG, "extract failed for note ${note.id}", e)
            handleFailure(job, note, AiFailure.OTHER, "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * Photos (R13.3): Nano sees the OCR text *and* the image, returns merchant/date/total/caption; a caption line
     * is appended to the note so the photo is findable by meaning and by keywords. Returns non-null if requeued.
     */
    private suspend fun structurePhoto(note: Note, job: Job): Unit? {
        if (note.kind != Note.Kind.PHOTO || note.mediaPath == null || note.text.contains(PHOTO_MARK)) return null
        val bmp = OcrWorker.loadBitmap(java.io.File(note.mediaPath), maxSide = 1024)
        val r = ai.receipt(note.text, bmp).value
        val line = buildString {
            append(PHOTO_MARK).append(r.caption.ifBlank { "Photo" }.trim().trimEnd('.'))
            listOfNotNull(r.merchant, r.total, r.date).filter { it.isNotBlank() && it != "null" }.takeIf { it.isNotEmpty() }
                ?.let { append(" — ").append(it.joinToString(", ")) }
            append('.')
        }
        receiptLog(note.id, r)
        queue.done(job)
        photoNoteChanged(note.id, note.text.trimEnd() + "\n\n" + line)
        return Unit
    }

    private fun receiptLog(id: Long, r: app.kept.ai.ReceiptFields) = Log.i(TAG, "note $id receipt: $r")

    private suspend fun handleFailure(job: Job, note: Note, failure: AiFailure, msg: String) {
        val now = JobQueue.now()
        Log.w(TAG, "note ${note.id} attempt ${job.attempts}: $failure $msg")
        when (failure) {
            AiFailure.BUSY, AiFailure.POLICY -> {
                if (failure == AiFailure.BUSY && ++consecutiveBusy >= BUSY_AS_QUOTA) {
                    // ErrorCode 9 behaves like a burst rate limit on the reference device: escalate 2 → 4 → 8 → 15 min.
                    val pauseMs = (BUSY_PAUSE_MS shl pauses.coerceAtMost(3)).coerceAtMost(QUOTA_PAUSE_MS); pauses++
                    pausedUntil = now + pauseMs
                    queue.retryAt(job, pausedUntil, msg); db.notes().setStatus(note.id, Note.Status.QUEUED)
                    _status.value = DrainerStatus(pausedUntil = pausedUntil, lastError = "On-device AI is resting — Kept will continue automatically")
                    Log.w(TAG, "$consecutiveBusy consecutive BUSY → pausing Nano jobs for ${pauseMs / 60_000} min")
                    return
                }
                val backoff = (2_000L shl (job.attempts - 1).coerceIn(0, 5)).coerceAtMost(60_000)
                if (failure == AiFailure.POLICY && job.attempts >= MAX_ATTEMPTS) return fail(job, note, msg)
                queue.retryAt(job, now + backoff, msg); db.notes().setStatus(note.id, Note.Status.QUEUED)
            }
            AiFailure.QUOTA -> {
                queue.retryAt(job, now + QUOTA_PAUSE_MS, msg); db.notes().setStatus(note.id, Note.Status.QUEUED)
                _status.value = DrainerStatus(pausedUntil = now + QUOTA_PAUSE_MS, lastError = "On-device AI is resting (battery quota)")
            }
            AiFailure.BACKGROUND_BLOCKED -> {
                db.jobs().finish(job.id, Job.State.PENDING, msg, now + 1_000, now); db.notes().setStatus(note.id, Note.Status.QUEUED)
            }
            AiFailure.MODEL_UNAVAILABLE -> {
                queue.retryAt(job, now + 5 * 60_000, msg); db.notes().setStatus(note.id, Note.Status.PENDING_MODEL)
                _status.value = DrainerStatus(lastError = "On-device model not ready")
            }
            AiFailure.OTHER, AiFailure.CLOUD_UNAVAILABLE -> if (job.attempts >= MAX_ATTEMPTS) fail(job, note, msg) else {
                queue.retryAt(job, now + 5_000L * job.attempts, msg); db.notes().setStatus(note.id, Note.Status.QUEUED)
            }
        }
    }

    private suspend fun fail(job: Job, note: Note, msg: String) {
        queue.fail(job, msg); db.notes().setStatus(note.id, Note.Status.FAILED)
        _status.value = DrainerStatus(lastError = msg.take(120))
    }

    companion object {
        const val TAG = "KeptPipeline"
        const val PHOTO_MARK = "📷 "
        const val MAX_ATTEMPTS = 3
        const val QUOTA_PAUSE_MS = 15 * 60_000L
        const val BUSY_AS_QUOTA = 3
        const val BUSY_PAUSE_MS = 2 * 60_000L
    }
}
