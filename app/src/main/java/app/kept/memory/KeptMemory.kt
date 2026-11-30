package app.kept.memory

import io.github.pramodthe.relatememory.Memory
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.Embedder
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The app's one memory: a single Relate graph file, opened when first needed and closed when the app is not in use.
 *
 * Relate allows one writer per file, even inside one process, so there must be exactly one of these (it lives in
 * AppGraph). Android can kill the app without warning, so the file is closed whenever the app goes to the background
 * and nothing is using it; it reopens on the next use (about 150 ms).
 *
 * @param file The memory file, e.g. `File(filesDir, "memory.rl")`; created on first use.
 * @param llm Extracts facts from messages.
 * @param embedder Turns text into vectors; the file is tied to it and refuses another one later.
 */
class KeptMemory(
    private val file: File, private val llm: ChatModel, private val embedder: Embedder,
    /** What memory may store; the library's "personal" ontology if null. Kept's adds the user's work and goals. */
    private val ontology: io.github.pramodthe.relatememory.ontology.Ontology? = null,
) {
    private val gate = Mutex()
    private var memory: Memory? = null
    private var users = 0
    @Volatile private var background = false

    /**
     * Runs [block] with the open memory, opening the file first if needed.
     *
     * The file stays open at least until [block] returns, so do all the reads and writes of one task inside it.
     * Safe to cancel at any point, also while the file is being opened.
     *
     * @return What [block] returns.
     * @throws IllegalArgumentException If the file was made with a different embedder.
     */
    suspend fun <T> use(block: suspend (Memory) -> T): T {
        val m = gate.withLock {
            // Opening must not be cancelled half way: a cancelled caller (a screen that went away) would drop the
            // opened memory without closing it, and the file would stay locked for the rest of the process, so every
            // later open would fail ("internal error").
            val opened = memory ?: withContext(NonCancellable) {
                if (ontology != null) Memory.open(file.path, llm = llm, embedder = embedder, ontology = ontology)
                else Memory.open(file.path, llm = llm, embedder = embedder)
            }.also { memory = it }
            users++
            opened
        }
        try {
            // The library's database calls block until done: never on the main thread.
            return withContext(Dispatchers.IO) { block(m) }
        } finally {
            withContext(NonCancellable) { gate.withLock { users--; closeIfIdle() } }
        }
    }

    /** The app came to the foreground: keep the file open between uses. */
    fun onForeground() { background = false }

    /** The app went to the background: close the file now, or as soon as the task using it finishes. */
    suspend fun onBackground() {
        background = true
        gate.withLock { closeIfIdle() }
    }

    /** True while the file is open (for tests and diagnostics). */
    val isOpen: Boolean get() = memory != null

    // Call with the gate held.
    private fun closeIfIdle() {
        if (!background || users > 0) return
        memory?.close()
        memory = null
    }

    companion object {
        /** Kept has one user; the library keeps each user's memory apart by this id. */
        const val USER = "me"
        /** Ask's conversation in memory: the questions the memory agent answered, and its answers. */
        const val CHAT = "chat"
        /** The log tag for memory's work. */
        const val TAG = "KeptMemory"
    }
}
