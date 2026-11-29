package app.kept.memory

import android.util.Log
import app.kept.core.ai.AiFailure
import app.kept.core.data.Note
import app.kept.core.privacy.HealthWords
import app.kept.pipeline.Chunker
import app.kept.pipeline.ProcessingQueue
import io.github.pramodthe.relatememory.ChatTurn
import io.github.pramodthe.relatememory.ingestion.MemoryWriter
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Puts Kept's notes and chat turns into memory.
 *
 * A note is saved to memory as soon as its text is ready (one message per piece of a long note, in the conversation
 * "note-<id>"), so it is searchable by meaning at once. Its facts are extracted later, one message per [step], by
 * whoever drives the queue (the foreground drainer: Gemini Nano refuses background calls). A note that mentions
 * health is extracted on the phone only. Chat turns are saved to the conversation "chat" without extraction: what
 * the user tells Kept to keep becomes a note, and a question's words stay on the phone.
 *
 * Limit: when a note is edited or removed, its messages go, and so does anything no other message mentions; a fact
 * between two things other notes still mention stays (the memory library can't yet delete facts with their message).
 *
 * @param names Remembers the names found in notes, so every cloud feature hides them.
 * @param docType Returns a note's document type, e.g. "prescription", or null for a plain note.
 * @param onQueued Called when there is new extraction work, to wake the queue's driver.
 */
class MemoryIngest(
    private val memory: KeptMemory,
    private val model: KeptChatModel,
    private val index: MemoryIndexDao,
    private val names: NameBook,
    private val docType: suspend (Long) -> String?,
    private val onQueued: () -> Unit = {},
) {
    private val writing = Mutex()
    // A busy or rate-limited model fails every message alike: the whole queue rests, instead of each message using up
    // its tries. Epoch ms until which nothing is tried; grows while failures repeat, resets on a success.
    @Volatile private var restUntil = 0L
    private var rests = 0

    /**
     * Saves every note that is not in memory yet, oldest first, and queues their extraction (for notes written before
     * memory existed). A changed fact ends the older one only if notes arrive in the order they were written.
     *
     * @param notes The live notes, in any order.
     * @return How many were saved now.
     */
    suspend fun backfill(notes: List<Note>): Int {
        var saved = 0
        for (note in notes.filter { it.trashedAt == null }.sortedWith(compareBy({ it.noteDate }, { it.createdAt }))) {
            if (index.forNote(note.id).isNotEmpty()) continue
            noteReady(note)
            if (index.forNote(note.id).isNotEmpty()) saved++
        }
        return saved
    }

    /** How many messages are waiting, done and failed, in that order (for a progress line). */
    suspend fun progress(): Triple<Int, Int, Int> =
        Triple(index.count(MemoryMessage.PENDING), index.count(MemoryMessage.DONE), index.count(MemoryMessage.FAILED))

    /**
     * Saves a note's text to memory and queues its extraction. Does nothing if this exact text is already there; an
     * edited note replaces its earlier messages.
     *
     * @param note The note, with its final text (a typed note, a transcript, or a photo's recognised text).
     */
    suspend fun noteReady(note: Note) = writing.withLock {
        val text = note.text.trim()
        val hash = ProcessingQueue.sha256(text)
        val old = index.forNote(note.id)
        if (old.isNotEmpty() && old.all { it.textHash == hash }) return@withLock
        if (old.isNotEmpty()) remove(note.id)
        val pieces = Chunker.chunk(text, PIECE_CHARS).map { it.text.trim() }.filter { it.length >= 3 && it != NO_SPEECH }
        if (pieces.isEmpty() || note.trashedAt != null) return@withLock
        // Every capitalised word inside a sentence is remembered as a name at once (a rule, no model), so it is hidden
        // in any cloud request from now on, whichever feature makes it and whether or not extraction has run.
        names.add(app.kept.core.privacy.NameSpotter.capitalised(text))
        val session = sessionOf(note.id)
        val onDevice = HealthWords.matches(text, docType(note.id))
        val at = writtenAt(note)
        val now = System.currentTimeMillis()
        memory.use { m ->
            pieces.forEachIndexed { i, piece ->
                val saved = m.add(listOf(ChatTurn("user", piece, at)), KeptMemory.USER, session, extract = false).messages.first()
                index.put(MemoryMessage(saved.id, session, MemoryMessage.NOTE, note.id, i, hash, onDevice, MemoryMessage.PENDING, createdAt = now))
            }
        }
        Log.i(TAG, "note ${note.id}: ${pieces.size} message(s) saved to memory, extraction ${if (onDevice) "on the phone (health)" else "queued"}")
        onQueued()
    }

    /** Removes a note's messages from memory (the note was trashed, discarded or deleted). Does nothing if it has none. */
    suspend fun noteGone(noteId: Long) = writing.withLock {
        if (index.forNote(noteId).isNotEmpty()) remove(noteId)
    }

    // Call with the lock held.
    private suspend fun remove(noteId: Long) {
        memory.use { m ->
            m.deleteSession(KeptMemory.USER, sessionOf(noteId))
            m.client.longTerm.entities.deleteUnmentioned(KeptMemory.USER)
        }
        index.deleteForNote(noteId)
    }

    /**
     * Saves one finished chat turn to memory's "chat" conversation, without extracting facts from it.
     *
     * @param at When the question was asked (epoch milliseconds).
     * @param question What the user typed or said.
     * @param answer Kept's reply as text, or null if it had none (a phone command, a card).
     *
     * Does nothing if the same question is among the last few chat messages already (an answer from the user's notes
     * is saved as it is given).
     */
    suspend fun chatTurn(at: Long, question: String, answer: String?) = writing.withLock {
        val turns = buildList {
            if (question.isNotBlank()) add(ChatTurn("user", question.trim(), Instant.ofEpochMilli(at).atOffset(ZoneOffset.UTC)))
            if (!answer.isNullOrBlank()) add(ChatTurn("assistant", answer.trim(), Instant.ofEpochMilli(at + 1).atOffset(ZoneOffset.UTC)))
        }
        if (turns.isEmpty()) return@withLock
        val saved = memory.use { m ->
            // An Ask answer saves its own question and reply as it is given: don't save the same turn twice.
            val recent = m.client.shortTerm.getLast(KeptMemory.USER, CHAT_SESSION, 8)
            if (question.isNotBlank() && recent.any { it.role == "user" && it.content == question.trim() }) emptyList()
            else m.add(turns, KeptMemory.USER, CHAT_SESSION, extract = false).messages
        }
        val now = System.currentTimeMillis()
        saved.forEachIndexed { i, m ->
            index.put(MemoryMessage(m.id, CHAT_SESSION, MemoryMessage.CHAT, null, i, "", false, MemoryMessage.SAVED, createdAt = now))
        }
    }

    /**
     * Extracts the facts of one queued message, if one is due.
     *
     * Call it again and again from one place, in the foreground. A failed extraction is tried again later (minutes
     * for a busy or rate-limited model); after [MAX_ATTEMPTS] tries, or a refusal that would repeat, the message is
     * marked failed and stays searchable without facts.
     *
     * @param now The current time, epoch milliseconds.
     * @return 0 if a message was handled (call again), otherwise when the next one is due (epoch milliseconds), or
     *     [Long.MAX_VALUE] if nothing is queued.
     */
    suspend fun step(now: Long = System.currentTimeMillis()): Long {
        if (now < restUntil) return restUntil
        val row = index.nextPending(now) ?: return index.earliestPending() ?: Long.MAX_VALUE
        val errors: List<String>? = try {
            memory.use { m ->
                val message = m.conversation(KeptMemory.USER, row.sessionId).firstOrNull { it.id == row.messageId }
                    ?: return@use null   // the message is no longer in memory: drop its row
                val writer = MemoryWriter(m.client, model, KeptMemory.USER)
                val update = if (row.onDevice) withContext(OnDeviceOnly()) { writer.write(row.sessionId, listOf(message)) }
                    else writer.write(row.sessionId, listOf(message))
                if (update.errors.isEmpty()) Log.i(TAG, "note ${row.noteId} piece ${row.piece}: ${update.relations.size} fact(s), " +
                    "${update.endedFacts.size} ended, ${update.preferenceChanges.size} preference(s) by ${model.lastModel}" +
                    (if (update.dropped.isEmpty() && update.unsupported.isEmpty()) "" else "; not stored: ${update.dropped.size} not allowed, ${update.unsupported.size} unquoted"))
                update.errors
            }
        } catch (e: CancellationException) {
            throw e   // the app left the foreground mid-call: the message stays queued, untouched
        } catch (e: Exception) {
            listOf("${e.javaClass.simpleName}: ${e.message}")
        }
        if (errors == null) { index.delete(row.messageId); return 0 }
        if (errors.isEmpty()) { index.done(row.messageId, model.lastModel); rests = 0; return 0 }
        val failure = model.lastFailure ?: AiFailure.OTHER
        if (failure in RESTING) {
            // Nothing wrong with this message: leave it as it is and rest the queue.
            val rest = (60_000L shl rests.coerceAtMost(4)).coerceAtMost(15 * 60_000L); rests++
            restUntil = now + rest
            Log.w(TAG, "extraction resting ${rest / 1000} s: ${failure.name.lowercase().replace('_', ' ')}")
            return restUntil
        }
        val attempts = row.attempts + 1
        val error = errors.joinToString("; ").take(300)
        // A safety refusal comes back the same every time (the model runs at temperature 0): don't retry it.
        if (failure == AiFailure.POLICY || attempts >= MAX_ATTEMPTS) {
            index.retry(row.messageId, MemoryMessage.FAILED, attempts, 0, error)
            Log.w(TAG, "note ${row.noteId} piece ${row.piece}: extraction given up after $attempts tries: $error")
        } else {
            index.retry(row.messageId, MemoryMessage.PENDING, attempts, now + backoff(failure, attempts), error)
            Log.w(TAG, "note ${row.noteId} piece ${row.piece}: $error; trying again in ${backoff(failure, attempts) / 1000} s")
        }
        return 0
    }

    /** Empties memory and Kept's bookkeeping for it ("Delete everything"). */
    suspend fun forgetAll() = writing.withLock {
        memory.use { it.forget(KeptMemory.USER) }
        index.clearMessages(); index.clearNames()
    }

    companion object {
        const val TAG = "KeptMemory"
        const val CHAT_SESSION = "chat"
        const val MAX_ATTEMPTS = 6
        /** Failures of the model's availability, not of a message. */
        private val RESTING = setOf(AiFailure.BUSY, AiFailure.QUOTA, AiFailure.MODEL_UNAVAILABLE, AiFailure.CLOUD_UNAVAILABLE, AiFailure.BACKGROUND_BLOCKED)
        /** A piece of a note sent to the extractor in one call: about 750 tokens, well inside Nano's limit with the prompt. */
        const val PIECE_CHARS = 3_000
        private const val NO_SPEECH = "(no speech detected)"

        /** The memory conversation that holds a note's messages, e.g. "note-42". */
        fun sessionOf(noteId: Long) = "note-$noteId"

        /** The note a memory conversation belongs to, e.g. 42 for "note-42"; null for any other conversation. */
        fun noteOf(sessionId: String): Long? = sessionId.removePrefix("note-").takeIf { it != sessionId }?.toLongOrNull()

        /**
         * How long to wait before trying a failed extraction again, in milliseconds.
         *
         * @param attempts How many tries have failed so far, e.g. 1 after the first failure.
         */
        fun backoff(failure: AiFailure, attempts: Int): Long = when (failure) {
            AiFailure.BUSY, AiFailure.QUOTA -> (120_000L shl (attempts - 1).coerceIn(0, 3)).coerceAtMost(15 * 60_000L)
            AiFailure.BACKGROUND_BLOCKED -> 5_000L
            AiFailure.MODEL_UNAVAILABLE -> 5 * 60_000L
            AiFailure.CLOUD_UNAVAILABLE -> 10 * 60_000L
            AiFailure.POLICY, AiFailure.OTHER -> 30_000L * attempts
        }

        /** When a note was written: its own moment if it is dated the day it was made, else noon of its date. */
        fun writtenAt(note: Note, zone: ZoneId = ZoneId.systemDefault()): OffsetDateTime {
            val made = Instant.ofEpochMilli(note.createdAt).atZone(zone)
            val day = runCatching { LocalDate.parse(note.noteDate.take(10)) }.getOrNull()
            return if (day == null || day == made.toLocalDate()) made.toOffsetDateTime() else day.atTime(12, 0).atZone(zone).toOffsetDateTime()
        }
    }
}
