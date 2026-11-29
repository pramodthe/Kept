package app.kept.retrieval

import android.util.Log
import app.kept.ai.AiClient
import app.kept.ai.AiException
import app.kept.ai.Prompts
import app.kept.ai.Source
import app.kept.data.KeptDatabase
import app.kept.data.LedgerItem
import app.kept.privacy.CloudPayload
import app.kept.privacy.ConsentLevel
import app.kept.privacy.Rehydrator
import java.time.LocalDate

/** A numbered source shown under the answer and passed (redacted) to the model. */
data class Citation(val n: Int, val result: RankedResult, val line: String)

/**
 * What a conversation is about, pinned by the user: a note they were reading. Its text is always given to the model
 * first, so "what should I do about this?" is answered from it.
 */
data class Focus(val label: String, val noteIds: List<Long> = emptyList())

/**
 * What long-term memory does for an Ask turn (implemented over the memory library; an interface so Ask can be tested
 * and can run without it).
 */
interface AskMemory {
    /** What memory knows that bears on a question; [block] is text for the prompt, empty if nothing. */
    interface Recall { val block: String }

    /** Saves the question and returns what memory knows about it, e.g. for "Where does Anna live now?". */
    suspend fun recall(question: String): Recall

    /** Saves the reply and records how the turn was answered; returns a trace id for feedback, or null. */
    suspend fun record(recall: Recall, reply: String, answered: Boolean): String?
}

sealed interface AskOutcome {
    val citations: List<Citation>
    val timings: Map<String, Long>
    data class Answer(val text: String, val source: Source, override val citations: List<Citation>, val cited: Set<Int>,
                      override val timings: Map<String, Long>, val redactedTokens: Int, val unverified: List<String> = emptyList(),
                      /** Memory's record of this answer (for thumbs up or down); null if memory was not used. */
                      val traceId: String? = null) : AskOutcome
    data class NotFound(override val citations: List<Citation>, override val timings: Map<String, Long>) : AskOutcome
    data class Blocked(val reasons: List<String>, override val citations: List<Citation>, override val timings: Map<String, Long>) : AskOutcome
    data class Failed(val message: String, override val citations: List<Citation>, override val timings: Map<String, Long>) : AskOutcome
    /** "Find / show me …": no generation, just the best matching notes (R6). */
    data class Found(override val citations: List<Citation>, override val timings: Map<String, Long>) : AskOutcome
    /** "Find the receipt for the kettle": typed retrieval of stored items (photos, documents, recordings). */
    data class Documents(val query: DocQuery, val docs: List<FoundDoc>, override val citations: List<Citation>,
                         override val timings: Map<String, Long>) : AskOutcome
}

/**
 * Answers a question from the user's notes: parse on the phone, find the pieces of notes that bear on it, recall what
 * long-term memory knows (facts, what changed, the recent chat), redact and leak-check, answer on the phone first,
 * put names back, and keep only an answer that cites its sources.
 */
class AskEngine(private val db: KeptDatabase, private val ai: AiClient, val ranker: HybridRanker, private val contextChars: () -> Int = { 5_000 },
                /** Long-term memory: recall before the answer, a trace after. Null answers from the last exchanges only. */
                private val memory: AskMemory? = null) {
    /** The on-device parse of the last question (intent + entities + time range). */
    @Volatile var lastQuery: Query? = null

    suspend fun parse(question: String, today: LocalDate): Query {
        val p = try { ai.parse(today.toString(), question).value } catch (e: AiException) {
            Log.w(TAG, "parse failed (${e.failure}); falling back to keywords"); null
        }
        fun d(s: String?) = s?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        var start = d(p?.timeStart); var end = d(p?.timeEnd)
        if (start != null && end != null && start.isAfter(end)) { val t = start; start = end; end = t }
        // Only trust a time range when the question actually talks about time.
        if (!TIME_WORDS.containsMatchIn(question.lowercase())) { start = null; end = null }
        return Query(question, p?.entities.orEmpty(), p?.keywords.orEmpty(), start, end, p?.intent)
    }

    /**
     * [history]: the last exchanges (question, answer), so a follow-up ("and what about her?") is searched with what came
     * before. [focus]: a note the user pinned; its text comes first in the sources.
     */
    suspend fun ask(question: String, today: LocalDate = LocalDate.now(), onParsed: (Query) -> Unit = {},
                    history: List<Pair<String, String>> = emptyList(), focus: Focus? = null): AskOutcome =
        askInternal(question, today, onParsed, history, focus).also { o ->
            val head = when (o) {
                is AskOutcome.Answer -> "ANSWER[${o.source}] cited=${o.cited} ${o.text}"
                is AskOutcome.NotFound -> "NOT_FOUND"; is AskOutcome.Found -> "FOUND"; is AskOutcome.Documents -> "DOCS ${o.query.types}${o.query.kinds} about=${o.query.about} ${o.query.from}..${o.query.to} → ${o.docs.map { it.noteId }}"; is AskOutcome.Blocked -> "BLOCKED ${o.reasons}"; is AskOutcome.Failed -> "FAILED ${o.message}"
            }
            Log.i(TAG, "Q: $question | $head | sources=${o.citations.map { "${it.n}:n${it.result.noteId}${it.result.trace.ranks}" }} | ${o.timings}")
        }

    private suspend fun askInternal(question: String, today: LocalDate, onParsed: (Query) -> Unit = {},
                                    history: List<Pair<String, String>> = emptyList(), focus: Focus? = null): AskOutcome {
        val t = LinkedHashMap<String, Long>()
        var t0 = System.currentTimeMillis()
        val pinned = if (focus == null) emptyList() else pinnedResults(focus)
        // Typed retrieval: a request to find a stored item of a known type ("the receipt for the kettle", "my blood
        // test letter") filters on type and date, then ranks within — no model call, nothing leaves the phone.
        DocQuery.parse(question, today)?.takeIf { FIND.containsMatchIn(question) || FIND_MORE.containsMatchIn(question) }?.let { dq ->
            val ranked = runCatching { ranker.rank(Query(question, keywords = dq.about), k = 20, today = today) }.getOrDefault(emptyList()).map { it.noteId }.distinct()
            val docs = DocFinder(db).find(dq, ranked)
            t["docs"] = System.currentTimeMillis() - t0
            return AskOutcome.Documents(dq, docs, emptyList(), t)
        }
        // A follow-up leans on the last question: "what about her?" is searched as "Who is Priya? what about her?".
        val follow = history.lastOrNull()?.takeIf { focus == null && FollowUp.isFollowUp(question) }
        val q = parse(question, today).let { pq ->
            if (follow == null) pq else pq.copy(text = follow.first + " " + question, keywords = (pq.keywords + Lexical.keywords(follow.first)).distinct())
        }; t["parse"] = System.currentTimeMillis() - t0
        lastQuery = q
        onParsed(q)
        t0 = System.currentTimeMillis()
        val pinnedRefs = pinned.map { it.ref }.toSet()
        val results = pinned + ranker.rank(q, k = 12, today = today).filterNot { it.ref in pinnedRefs }; t["retrieve"] = System.currentTimeMillis() - t0
        val citations = assemble(results, budgetChars = contextChars())
        if (citations.isEmpty()) return AskOutcome.NotFound(emptyList(), t)
        if (FIND.containsMatchIn(question)) {
            // One result per note, best first: the user wants the note itself (e.g. the receipt photo).
            return AskOutcome.Found(citations.distinctBy { it.result.noteId }.take(5), t)
        }

        // Memory: what it knows about the question (facts, what changed, past messages from any conversation, the recent chat).
        t0 = System.currentTimeMillis()
        val recall = memory?.let { m -> runCatching { m.recall(question) }.onFailure { e -> Log.w(TAG, "memory recall failed", e) }.getOrNull() }
        t["memory"] = System.currentTimeMillis() - t0
        suspend fun unanswered(o: AskOutcome): AskOutcome {
            if (recall != null) runCatching { memory?.record(recall, "", answered = false) }.onFailure { e -> Log.w(TAG, "memory record failed", e) }
            return o
        }
        // A note that was later corrected says so in its own numbered source, so the model can't quote it as true.
        val corrected = outOfDate(recall?.block.orEmpty())
        val sources = citations.joinToString("\n") { c ->
            val now = corrected.firstOrNull { (said, _) -> sameWords(said, c.result.chunk.text) }?.second
            if (now == null) c.line else "${c.line} (No longer true: $now)"
        }
        val scope = app.kept.privacy.CloudScope.current()
        val prompt = Prompts.answer(today.toString(), question, sources,
            context = buildString {
                focus?.let { f -> append("The user is asking about this note: ${f.label}. The first sources are from it.\n") }
                if (!recall?.block.isNullOrBlank()) {
                    append("From Kept's memory (to understand the question and what is true now; cite only the numbered sources):\n")
                    append(recall!!.block).append('\n')
                } else if (history.isNotEmpty()) {
                    append("Earlier in this conversation:\n")
                    history.takeLast(2).forEach { (hq, ha) -> append("User: $hq\nKept: ${CITE.replace(ha, "").take(300)}\n") }
                }
            })
        val ledgerAt = System.currentTimeMillis()
        val sealed = when (val o = CloudPayload.seal(prompt, scope, ConsentLevel.ANSWER_FALLBACK)) {
            is CloudPayload.Outcome.Blocked -> {
                db.ledger().insert(LedgerItem(at = ledgerAt, feature = "ask", consentLevel = "answer_fallback", model = ai.cloudModel,
                    payloadText = "", payloadBytes = o.redactedPreview.length, responseBytes = 0,
                    assertionReportJson = o.report.toJson(), status = "blocked"))
                return unanswered(AskOutcome.Blocked(o.report.failures, citations, t))
            }
            is CloudPayload.Outcome.Sealed -> o.payload
        }
        // Ledger first (§8.3): pending until we know where the answer was computed.
        val ledgerId = db.ledger().insert(LedgerItem(at = ledgerAt, feature = "ask", consentLevel = "answer_fallback", model = ai.cloudModel,
            payloadText = sealed.text, payloadBytes = sealed.text.length, responseBytes = 0,
            assertionReportJson = sealed.report.toJson(), status = "pending"))
        t0 = System.currentTimeMillis()
        val r = try { ai.answer(sealed) } catch (e: AiException) {
            db.ledger().fail(ledgerId, ai.cloudModel)
            return unanswered(AskOutcome.Failed(e.failure.name.lowercase().replace('_', ' '), citations, t))
        }
        t["answer"] = System.currentTimeMillis() - t0
        if (r.source == Source.IN_CLOUD) db.ledger().finalize(ledgerId, "sent", sealed.text, r.value.length, ai.cloudModel)
        else db.ledger().finalize(ledgerId, "on_device", "", r.value.length, "gemini-nano")   // nothing left the phone

        val raw = r.value.trim()
        if (raw.isEmpty() || raw.contains(Prompts.NOT_FOUND) || SOFT_REFUSAL.containsMatchIn(raw.lowercase())) return unanswered(AskOutcome.NotFound(citations, t))
        // Normalise "[1, 7]" / "[1,7]" → "[1][7]" so every citation is parsed and tappable.
        // Memory's own marker for a corrected message must never reach the user, whatever the model copied.
        val text = Rehydrator.apply(raw, sealed.map).replace(OUT_OF_DATE, "")
            .replace(Regex("\\[(\\d{1,2}(?:\\s*,\\s*\\d{1,2})+)]")) { m -> m.groupValues[1].split(',').joinToString("") { "[${it.trim()}]" } }
        val valid = citations.map { it.n }.toSet()
        val cited = CITE.findAll(text).map { it.groupValues[1].toInt() }.filter { it in valid }.toSet()
        // An answer without a single valid citation is not grounded in the notes (R7.3): show the refusal instead.
        if (cited.isEmpty()) return unanswered(AskOutcome.NotFound(citations, t))
        val clean = BRACKET.replace(text) { m ->
            // Keep "[n]" for a real source; drop anything else in brackets, including stray prompt tags such as
            // "[known_facts]" that the model echoed, and citations to sources that were not given.
            val n = m.groupValues[1].trim().toIntOrNull()
            if (n != null && n in valid) "[$n]" else ""
        }.replace(Regex("\\s{2,}"), " ").trim()
        if (clean.isBlank()) return unanswered(AskOutcome.NotFound(citations, t))
        val evidence = citations.associate { c -> c.n to c.line }
        val traceId = recall?.let { rc -> runCatching { memory?.record(rc, CITE.replace(clean, "").replace(Regex("\\s{2,}"), " ").trim(), answered = true) }
            .onFailure { e -> Log.w(TAG, "memory record failed", e) }.getOrNull() }
        return AskOutcome.Answer(clean, r.source, citations, cited, t, sealed.map.size, Verifier.check(clean, evidence), traceId)
    }

    /** A pinned note's pieces, first in the sources. */
    private suspend fun pinnedResults(f: Focus): List<RankedResult> {
        if (f.noteIds.isEmpty()) return emptyList()
        val trace = RetrievalTrace(mapOf("pinned" to 0), 1.0)
        return db.retrieval().chunksForNotes(f.noteIds)
            .map { RankedResult(SourceRef(SourceRef.Kind.CHUNK, it.id), it.noteId, runCatching { LocalDate.parse(it.noteDate.take(10)) }.getOrNull(), it, trace) }.take(16)
    }

    /** Numbers the sources for the prompt: best first, at most two pieces per note, as many as fit in [budgetChars]. */
    fun assemble(results: List<RankedResult>, budgetChars: Int = 5_000, startAt: Int = 1): List<Citation> {
        val perNote = HashMap<Long, Int>()
        val out = mutableListOf<Citation>(); var used = 0
        for (r in results) {
            if (perNote.merge(r.noteId, 1, Int::plus)!! > 2) continue
            val line = "(${r.chunk.noteDate}, note) \"${r.chunk.text.replace('\n', ' ').take(600)}\""
            if (used + line.length > budgetChars) break
            used += line.length
            val n = startAt + out.size
            out += Citation(n, r, "[$n] $line")
        }
        return out
    }

    companion object {
        const val TAG = "KeptAsk"
        private val MARKED = Regex("^(.*?)\\s*\\[out of date:\\s*(.*)]\\s*$")
        private val SPEAKER = Regex("^.*?\\b(?:user|assistant):\\s*")

        /**
         * Finds the messages memory marked as out of date in its block for the prompt.
         *
         * @param block Memory's text, e.g. a line `- [2026-11-29] user: Tokyo is in the USA [out of date: "Tokyo
         *     LOCATED_IN USA" was corrected (never true), now "Tokyo LOCATED_IN Japan"]`.
         * @return Each such message with what memory says about it: ("Tokyo is in the USA", "\"Tokyo LOCATED_IN
         *     USA\" was corrected (never true), now \"Tokyo LOCATED_IN Japan\""). Empty if none is marked.
         */
        internal fun outOfDate(block: String): List<Pair<String, String>> = block.lines().mapNotNull { line ->
            MARKED.find(line.trim())?.let { m -> SPEAKER.replace(m.groupValues[1], "").trim() to m.groupValues[2].trim() }
        }.filter { it.first.isNotEmpty() }

        /** True if two texts are the same words, or one holds the other, whatever the case and punctuation. */
        internal fun sameWords(a: String, b: String): Boolean {
            fun plain(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
            val x = plain(a); val y = plain(b)
            return x.isNotEmpty() && y.isNotEmpty() && (x in y || y in x)
        }

        private val CITE = Regex("\\[(\\d{1,2})]")
        /** Any bracketed run on one line; the answer keeps only those that cite a source number that exists. */
        private val OUT_OF_DATE = Regex("\\s*\\[out of date:[^\\]\\n]*]")
        private val BRACKET = Regex("\\[([^\\]\\n]{1,40})]")
        private val FIND_MORE = Regex("^\\s*(?:i need|i'm looking for|looking for|do i (?:still )?have|have i got|can you find|get me|bring up|dig out|search for)\\b", RegexOption.IGNORE_CASE)
        private val FIND = Regex("^\\s*(find|show me|show|where'?s|where is|open|look up|pull up)\\b", RegexOption.IGNORE_CASE)
        /** Small models sometimes refuse in prose ("You do not have information…") instead of NOT_FOUND — B3 q20. */
        private val SOFT_REFUSAL = Regex("^(you do not have|you don't have|there is no information|no information|the sources do not|the sources don't|i (do not|don't|cannot|can't) find|i couldn't find|not mentioned)")
        private val TIME_WORDS = Regex("\\b(today|yesterday|week|month|year|january|february|march|april|may|june|july|august|september|october|november|december|monday|tuesday|wednesday|thursday|friday|saturday|sunday|last|since|before|after|ago|recently|spring|summer|autumn|winter|\\d{4})\\b")
    }
}

/** "And what about her?", "why?", "when was that?": a question that only makes sense after the one before. */
object FollowUp {
    private val PRONOUN = Regex("\\b(?:he|she|they|him|her|them|his|hers|their|it|its|that|this|those|these|there|then)\\b", RegexOption.IGNORE_CASE)
    private val LEAD = Regex("^(?:and|but|so|also|what about|how about|why|when|where|who else|anything else|more)\\b", RegexOption.IGNORE_CASE)
    fun isFollowUp(q: String): Boolean {
        val w = q.trim().split(Regex("\\s+")).size
        return w <= 3 || LEAD.containsMatchIn(q.trim()) || (w <= 9 && PRONOUN.containsMatchIn(q))
    }
}
