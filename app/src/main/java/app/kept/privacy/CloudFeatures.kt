package app.kept.privacy

import app.kept.ai.AiClient
import app.kept.ai.AiException
import app.kept.ai.Prompts
import app.kept.data.FactSource
import app.kept.data.KeptDatabase
import app.kept.data.LedgerItem
import app.kept.extract.Supersession
import app.kept.extract.Traces
import java.time.LocalDate
import java.time.temporal.IsoFields

/** What the user sees before anything leaves the phone (R8.3, R17.2). */
data class ConsentPreview(
    val outcome: CloudPayload.Outcome,
    val summary: String,
    val factIds: Map<String, Long> = emptyMap(),   // "f12" → fact id (Reflect)
    val stats: ReflectStats? = null,
) {
    val payloadText get() = when (outcome) { is CloudPayload.Outcome.Sealed -> outcome.payload.text; is CloudPayload.Outcome.Blocked -> outcome.redactedPreview }
    val blocked get() = outcome is CloudPayload.Outcome.Blocked
}

/** Reflect's preview in plain numbers: facts and weeks sent, people shown as tokens, smaller facts left out to fit. */
data class ReflectStats(val facts: Int, val weeks: Int, val people: Int, val leftOut: Int, val excluded: Set<CloudFeatures.Category>)

/** One insight, names restored on the phone, with the people in it and the facts (and notes) behind it. */
data class ReflectClaim(val headline: String, val text: String, val facts: List<FactSource>, val people: List<String> = emptyList())

sealed interface CloudResult {
    data class Reflection(val claims: List<ReflectClaim>, val model: String = "", val facts: Int = 0) : CloudResult
    data class Text(val text: String) : CloudResult
    data class Failed(val reason: String, val offline: Boolean) : CloudResult
}

/**
 * Reflect (R8) and Deep look (R17): the only features that deliberately use the cloud. Both build a
 * redacted payload, show it for consent, write the ledger *before* sending, and restore names on-device.
 */
class CloudFeatures(private val db: KeptDatabase, private val ai: AiClient) {

    enum class Category { HEALTH, MONEY }

    // ------------------------------------------------------------------ Reflect

    /** What the phone already knows about a window, for Reflect's lenses. Shown on the phone only, so real names. */
    data class Glance(val facts: Int, val feelings: Int, val decisions: Int, val kept: Int, val changed: Int,
                      val openPromises: Int, val people: List<String>, val peopleCount: Int)

    suspend fun glance(start: LocalDate, end: LocalDate): Glance {
        val facts = db.retrieval().factsInRange(start.toString(), end.toString())
        val ids = facts.map { it.id }.toSet()
        val self = db.graph().selfEntity()?.id
        val people = (if (ids.isEmpty()) emptyList() else db.retrieval().entitiesForFacts(ids.toList()))
            .filter { it.type == "person" && it.entityId != self }.groupBy { it.entityId }.values
            .sortedByDescending { es -> es.map { it.factId }.distinct().size }.map { it.first().name }
        val fulfils = db.graph().linksOfKind(Traces.FULFILS)
        val replaced = db.graph().linksOfKind(Supersession.LINK)
        val keptIds = fulfils.map { it.toFactId }.toSet(); val replacedIds = replaced.map { it.toFactId }.toSet()
        return Glance(
            facts = facts.size, feelings = facts.count { it.type == "Feeling" }, decisions = facts.count { it.type == "Decision" },
            kept = fulfils.count { it.fromFactId in ids }, changed = replaced.count { it.fromFactId in ids },
            openPromises = facts.count { it.type == "Commitment" && it.id !in keptIds && it.id !in replacedIds },
            people = people.take(3), peopleCount = people.size)
    }

    /**
     * R8 / R26.5: a redacted subgraph of the window, never quotes or note text ([ReflectOutline]): the people in it and
     * how they relate, then one line per fact by ISO week, marked with what the graph knows (a promise kept or still
     * open, a plan replaced, one thing leading to another). Names Kept knows, shop names from documents and any other
     * capitalised names all become tokens before anything is shown or sent.
     */
    suspend fun prepareReflect(question: String, start: LocalDate, end: LocalDate, exclude: Set<Category>): ConsentPreview {
        val facts = db.retrieval().factsInRange(start.toString(), end.toString())
        val ents = db.retrieval().entitiesForFacts(facts.map { it.id }).groupBy { it.factId }
        val aliasRows = db.retrieval().aliases()
        // A fact can name a medicine without being linked to it in the graph ("Dispensing of prescription for …"):
        // leaving health out also means leaving out every fact that mentions a known health item.
        val healthNames = aliasRows.filter { it.type == "health" }.map { it.alias }.let { it + Redactor.nameParts(it) }.filter { it.length >= 3 }
            .map { Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(it) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE) }
        fun health(s: String) = HEALTH_WORDS.containsMatchIn(s.lowercase()) || healthNames.any { it.containsMatchIn(s) }
        // So do facts involving a doctor or other clinician ("Appointment scheduled for 26 Nov" with Dr Okafor).
        val clinicians = aliasRows.filter { r ->
            r.type == "person" && (CLINICIAN.containsMatchIn(Regex("\"relationship\"\\s*:\\s*\"([^\"]+)\"").find(r.attributesJson)?.groupValues?.get(1).orEmpty().lowercase()) ||
                Regex("^(?:dr|doctor|nurse|prof)\\b", RegexOption.IGNORE_CASE).containsMatchIn(r.canonicalName.trim()))
        }.map { it.entityId }.toSet()
        fun allowed(f: FactSource, es: List<app.kept.data.FactEntityName>) =
            !(Category.HEALTH in exclude && (es.any { it.type == "health" || it.entityId in clinicians } || health(f.summary))) &&
                !(Category.MONEY in exclude && (f.type == "Purchase" || f.summary.contains('£')))
        val kept = facts.filter { f -> allowed(f, ents[f.id].orEmpty()) }
        val keptIds = kept.map { it.id }.toSet()

        // The graph around these facts: promises kept, plans replaced, one thing leading to another.
        val links = if (keptIds.isEmpty()) emptyList() else db.graph().linksTouching(keptIds.toList())
            .filter { it.relation in LINK_KINDS }.map { ReflectOutline.Link(it.fromFactId, it.toFactId, it.relation) }
        val outsideIds = links.flatMap { listOf(it.from, it.to) }.toSet() - keptIds
        val outside = if (outsideIds.isEmpty()) emptyList() else db.retrieval().facts(outsideIds.toList())
        val outsideEnts = if (outside.isEmpty()) emptyMap() else db.retrieval().entitiesForFacts(outside.map { it.id }).groupBy { it.factId }
        val earlier = outside.filter { allowed(it, outsideEnts[it.id].orEmpty()) }
            .associate { f -> f.id to ReflectOutline.Item(isoWeek(f), f.id, f.type, f.summary, f.quote, emptyList()) }

        val items = kept.map { f -> ReflectOutline.Item(isoWeek(f), f.id, f.type, f.summary, f.quote, ents[f.id].orEmpty().map { it.name }) }
        val (lines, leftOut) = ReflectOutline.fit(ReflectOutline.lines(items), OUTLINE_BUDGET)
        val notes = ReflectOutline.annotations(lines, links, earlier)

        // People in the outline, how often they come up, and how they relate (current relationships only).
        val selfId = db.graph().selfEntity()?.id
        val lineIds = lines.map { it.id }.toSet()
        val personFacts = lines.flatMap { l -> ents[l.id].orEmpty().filter { it.type == "person" && it.entityId != selfId }.map { it to l } }
        val people = personFacts.groupBy { it.first.entityId }.map { (_, ps) ->
            ReflectOutline.Person(ps.first().first.name, ps.map { it.second.week }.distinct().size, ps.map { it.second.id }.distinct().size)
        }.sortedByDescending { it.facts }.take(12)
        val personIds = personFacts.map { it.first.entityId }.toSet()
        val byId = aliasRows.associate { it.entityId to it.canonicalName }
        val relations = db.graph().allRelations().filter { it.validTo == null && (it.subjectId in personIds || it.objectId in personIds) }
            .mapNotNull { r ->
                val s = if (r.subjectId == selfId) "you" else byId[r.subjectId]; val o = if (r.objectId == selfId) "you" else byId[r.objectId]
                if (s == null || o == null) null
                else ReflectOutline.Rel(s, r.predicate, r.qualifier, o, r.subjectId == selfId, r.objectId == selfId)
            }

        val windowWeeks = generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.map { isoWeek(it) }.distinct().count()
        val outline = ReflectOutline.render(people, relations, lines, notes, windowWeeks, leftOut)
        val window = "${start} to ${end}"
        val prompt = Prompts.reflect(question, window, outline.ifBlank { "(no facts in this window)" })
        val known = Redactor.scopeFrom(aliasRows) + merchants()
        val knownNames = known.flatMap { it.aliases + it.canonical }.let { it + Redactor.nameParts(it) }
        val unknown = ReflectOutline.unknownNames(lines.map { it.text } + notes.values + relations.map { ReflectOutline.relationLine(it) }, knownNames)
        val scope = known + unknown.mapIndexed { i, n -> ScopeEntity(-3000L - i, "name", n, listOf(n)) }
        val quotes = facts.map { it.quote } + outside.map { it.quote }
        val outcome = CloudPayload.seal(prompt, scope, ConsentLevel.STRUCTURE, quotes)
        val refs = LinkedHashMap<String, Long>().apply { lines.forEach { put(it.ref, it.id) } }
        val stats = ReflectStats(lines.size, lines.map { it.week }.distinct().size, people.size, leftOut, exclude)
        val summary = "${lines.size} facts across ${stats.weeks} weeks · ${people.size} people shown only as tokens · no quotes or note text" +
            (if (exclude.isNotEmpty()) " · excluded: ${exclude.joinToString { it.name.lowercase() }}" else "")
        return ConsentPreview(outcome, summary, refs, stats)
    }

    /** Shop and company names from kept documents (receipts, bills): often not in the graph, so added for redaction. */
    private suspend fun merchants(): List<ScopeEntity> = db.docs().stored().mapNotNull { it.merchant?.trim() }
        .filter { it.length >= 3 && it.any(Char::isLetter) }.distinctBy { it.lowercase() }
        .mapIndexed { i, m -> ScopeEntity(-2000L - i, "org", m, listOf(m)) }

    suspend fun sendReflect(preview: ConsentPreview): CloudResult {
        val payload = (preview.outcome as? CloudPayload.Outcome.Sealed)?.payload ?: return blocked(preview, "reflect")
        val ledgerId = ledgerPending("reflect", "structure", payload)
        return try {
            val r = ai.reflect(payload)
            db.ledger().finalize(ledgerId, "sent", payload.text, r.value.claims.sumOf { it.headline.length + it.text.length }, ai.lastCloudModel)
            CloudResult.Reflection(claims(r.value.claims.map { c ->
                Triple(Rehydrator.apply(c.headline, payload.map), Rehydrator.apply(c.text, payload.map), c.factRefs.mapNotNull { preview.factIds[it.trim()] })
            }), ai.lastCloudModel, preview.factIds.size)
        } catch (e: AiException) {
            db.ledger().fail(ledgerId, ai.cloudModel)
            CloudResult.Failed(e.failure.name.lowercase().replace('_', ' '), offline = e.failure == app.kept.ai.AiFailure.CLOUD_UNAVAILABLE)
        }
    }

    /** Headline, text and fact ids → insights with their facts and the people in them (also used to reopen a saved one). */
    suspend fun claims(raw: List<Triple<String, String, List<Long>>>): List<ReflectClaim> {
        val self = db.graph().selfEntity()?.id
        return raw.map { (headline, text, ids) ->
            val facts = if (ids.isEmpty()) emptyList() else db.retrieval().facts(ids).sortedBy { it.factDate ?: it.noteDate }
            val people = if (ids.isEmpty()) emptyList() else db.retrieval().entitiesForFacts(ids)
                .filter { it.type == "person" && it.entityId != self }.map { it.name }.distinct()
            ReflectClaim(headline.trim().trimEnd('.'), text.trim(), facts, people)
        }
    }

    // ------------------------------------------------------------------ Deep look

    /** 17.1: one note, redacted; [extraRedactions] are words the user tapped as "possible name". */
    suspend fun prepareDeepLook(noteText: String, question: String, extraRedactions: Set<String>): ConsentPreview {
        val scope = Redactor.scopeFrom(db.retrieval().aliases()) + merchants() +
            extraRedactions.mapIndexed { i, w -> ScopeEntity(-1L - i, "thing", w, listOf(w)) }
        val prompt = Prompts.deepLook(question, noteText)
        val outcome = CloudPayload.seal(prompt, scope, ConsentLevel.ONE_ITEM)
        val tokens = Regex("\\[(PERSON|PLACE|ORG|PROJECT|HEALTH|THING)_\\d+]").findAll(outcome.let {
            if (it is CloudPayload.Outcome.Sealed) it.payload.text else (it as CloudPayload.Outcome.Blocked).redactedPreview
        }).map { it.value }.distinct().count()
        return ConsentPreview(outcome, "This one item, with $tokens names/places replaced by tokens and contact details removed")
    }

    suspend fun sendDeepLook(preview: ConsentPreview): CloudResult {
        val payload = (preview.outcome as? CloudPayload.Outcome.Sealed)?.payload ?: return blocked(preview, "deep_look")
        val ledgerId = ledgerPending("deep_look", "one_item", payload)
        return try {
            val r = ai.deepLook(payload)
            db.ledger().finalize(ledgerId, "sent", payload.text, r.value.length, ai.lastCloudModel)
            CloudResult.Text(Rehydrator.apply(r.value, payload.map))
        } catch (e: AiException) {
            db.ledger().fail(ledgerId, ai.cloudModel)
            CloudResult.Failed(e.failure.name.lowercase().replace('_', ' '), offline = e.failure == app.kept.ai.AiFailure.CLOUD_UNAVAILABLE)
        }
    }

    /** Capitalised words that are not known entities and not sentence starts — shown as "possible name — tap to redact". */
    suspend fun possibleNames(text: String): List<String> {
        val known = db.retrieval().aliases().map { it.alias.lowercase() }.toSet()
        return Regex("(?<![.!?]\\s)(?<!^)\\b[A-Z][a-z]{2,}\\b").findAll(text).map { it.value }
            .filter { it.lowercase() !in known && it.lowercase() !in COMMON }.distinct().toList()
    }

    // ------------------------------------------------------------------ helpers

    private suspend fun ledgerPending(feature: String, consent: String, p: CloudPayload) = db.ledger().insert(
        LedgerItem(at = System.currentTimeMillis(), feature = feature, consentLevel = consent, model = ai.cloudModel,
            payloadText = p.text, payloadBytes = p.text.length, responseBytes = 0, assertionReportJson = p.report.toJson(), status = "pending"))

    private suspend fun blocked(preview: ConsentPreview, feature: String): CloudResult {
        val b = preview.outcome as CloudPayload.Outcome.Blocked
        db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = feature, consentLevel = "-", model = ai.cloudModel,
            payloadText = "", payloadBytes = b.redactedPreview.length, responseBytes = 0, assertionReportJson = b.report.toJson(), status = "blocked"))
        return CloudResult.Failed("blocked: ${b.report.failures.joinToString()}", offline = false)
    }

    private fun isoWeek(f: FactSource): String =
        isoWeek(runCatching { LocalDate.parse((f.factDate ?: f.noteDate).take(10)) }.getOrElse { LocalDate.parse(f.noteDate.take(10)) })

    private fun isoWeek(d: LocalDate) = "%d-W%02d".format(d.get(IsoFields.WEEK_BASED_YEAR), d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))

    companion object {
        /** Characters of outline before the prompt and redaction, so the payload stays under the size cap (A4). */
        private const val OUTLINE_BUDGET = 9_000
        private val LINK_KINDS = setOf(Supersession.LINK, Traces.FULFILS, Traces.LED_TO, Traces.BECAUSE)
        private val CLINICIAN = Regex("\\b(doctor|gp|neurologist|consultant|nurse|surgeon|therapist|psychiatrist|psychologist|counsel+or|dentist|physio|midwife|pharmacist|specialist|paramedic|clinician)\\b")
        private val HEALTH_WORDS = Regex("\\b(seizure|medication|medicine|dose|doctor|neurolog|keppra|hospital|clinic|blood test|gp|symptom|aura|prescription|pharmac|tablets?|pills?|\\d+ ?mg)")
        /** Capitalised words that are never names: days, months, holidays, sentence words. */
        internal val COMMON = setOf("the", "this", "that", "then", "there", "they", "monday", "tuesday", "wednesday", "thursday", "friday",
            "saturday", "sunday", "january", "february", "march", "april", "may", "june", "july", "august", "september", "october",
            "november", "december", "today", "tomorrow", "yesterday", "and", "but", "also", "just", "still", "maybe",
            "christmas", "xmas", "easter", "halloween", "diwali", "eid", "ramadan", "hanukkah", "thanksgiving", "new", "year",
            "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec",
            "mon", "tue", "tues", "wed", "thu", "thur", "thurs", "fri", "sat", "sun")
    }
}

/**
 * Reflect's outline, built on the phone. Pure, so it is unit-tested. Found on 25 Nov in a real payload: the same £24
 * lamp four times, "Set two alarms…" sent as a fact about the user's life, lines that said only "details withheld",
 * and names the graph never learned ("the Bond Street café").
 */
internal object ReflectOutline {
    data class Item(val week: String, val id: Long, val type: String, val summary: String, val quote: String, val entities: List<String>)
    data class Line(val week: String, val ref: String, val id: Long, val type: String, val text: String, val entities: Int = 0)
    data class Link(val from: Long, val to: Long, val kind: String)
    data class Person(val name: String, val weeks: Int, val facts: Int)
    data class Rel(val subject: String, val predicate: String, val qualifier: String?, val obj: String, val subjectIsYou: Boolean, val objectIsYou: Boolean)

    /** Instructions to Kept or the phone ("Set two alarms for 8:30pm") say nothing about the user's life. */
    private val SKIP_TYPES = setOf("Instruction")
    private val AMOUNT = Regex("[£$€]\\s?\\d[\\d,]*(?:\\.\\d{2})?")

    /** What the extractor writes when a note held nothing ("No specific event mentioned"): not a fact about anyone's life. */
    private val EMPTY = Regex("\\b(?:no specific \\w+(?: \\w+)? mentioned|nothing (?:specific|notable|in particular)|not specified|does not know something|no (?:details|information) (?:given|provided))\\b", RegexOption.IGNORE_CASE)

    /** One line per fact. The same purchase often arrives three ways (a note, the receipt, the warranty): once per week and amount. */
    fun lines(items: List<Item>): List<Line> {
        val seen = HashSet<String>()
        return items.filter { it.type !in SKIP_TYPES && !EMPTY.containsMatchIn(it.summary) && !app.kept.extract.FactText.isEmpty(it.summary) }
            .map { it.copy(summary = app.kept.extract.FactText.clean(it.summary)) }.distinctBy { it.id }.mapNotNull { f ->
            val text = summaryOf(f) ?: return@mapNotNull null
            val amount = AMOUNT.find(f.summary)?.value?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull()?.let { "%.2f".format(it) }
            val key = f.week + "|" + if (f.type == "Purchase" && amount != null) "purchase $amount" else norm(text)
            if (seen.add(key)) Line(f.week, "f${f.id}", f.id, f.type, text, f.entities.size) else null
        }
    }

    /**
     * Never eight consecutive words of the note (assertion A2): a summary that repeats some is cut just before them,
     * keeping at least its first seven words, instead of being replaced by "details withheld".
     */
    fun summaryOf(f: Item): String? {
        val summary = f.summary.trim()
        if (summary.isEmpty()) return null
        val q = words(f.quote)
        val grams = if (q.size >= 8) (0..q.size - 8).map { q.subList(it, it + 8).joinToString(" ") }.toSet() else emptySet()
        val tokens = summary.split(Regex("\\s+")).filter { word(it).isNotEmpty() }
        val sw = tokens.map(::word)
        val first = if (sw.size >= 8) (0..sw.size - 8).firstOrNull { sw.subList(it, it + 8).joinToString(" ") in grams } else null
        return if (first == null) summary else tokens.take(first + 7).joinToString(" ").trimEnd(',', ';', ':', '.') + "…"
    }

    /**
     * Capitalised names in the lines that Kept never learned ("Bond Street", "London Victoria"): runs of capitalised
     * words that don't start a sentence, where at least one word isn't [known], common or generic ("Street", "Clinic").
     */
    fun unknownNames(texts: List<String>, known: Collection<String>): List<String> {
        val knownLower = known.map { it.trim().lowercase() }.toSet() + CloudFeatures.COMMON
        val out = LinkedHashSet<String>()
        texts.forEach { t ->
            // "Oct-31" and "Jean-Luc" are two words each: every part is checked (and redacted) on its own.
            val toks = t.split(Regex("\\s+")).flatMap { it.split('-') }.filter { it.isNotEmpty() }
            val run = mutableListOf<String>()
            fun flush() {
                if (run.any { w -> w.lowercase() !in knownLower && !Redactor.isGeneric(w) }) {
                    val name = run.joinToString(" ")
                    if (name.lowercase() !in knownLower) out += name
                }
                run.clear()
            }
            toks.forEachIndexed { i, raw ->
                val w = raw.trim('(', ')', '"', '“', '”', ',', '.', ';', ':', '!', '?', '…').removeSuffix("'s").removeSuffix("’s")
                val startsSentence = i == 0 || toks[i - 1].trimEnd(')', '"', '”').let { it.endsWith('.') || it.endsWith('!') || it.endsWith('?') || it.endsWith(':') }
                val cap = w.length >= 3 && w.first().isLetter() && w.first().isUpperCase() && !raw.startsWith("[")
                if (cap && !startsSentence) {
                    run += w
                    if (raw.trimEnd().last() in ",.;:!?)…") flush()
                } else flush()
            }
            flush()
        }
        return out.toList()
    }

    /** Most telling first when the outline has to be cut: decisions and feelings, promises, events with people… */
    private fun priority(l: Line) = when (l.type) {
        "Decision", "Feeling" -> 0
        "Commitment" -> 1
        "Event" -> if (l.entities > 0) 1 else 2
        "Purchase" -> 4
        else -> 3
    }

    /** Keeps the outline under [budget] characters by leaving out the least telling lines, oldest first. */
    fun fit(lines: List<Line>, budget: Int): Pair<List<Line>, Int> {
        var total = lines.sumOf { it.text.length + 28 }
        if (total <= budget) return lines to 0
        val drop = HashSet<Long>()
        for (l in lines.withIndex().sortedWith(compareByDescending<IndexedValue<Line>> { priority(it.value) }.thenBy { it.index })) {
            if (total <= budget) break
            drop += l.value.id; total -= l.value.text.length + 28
        }
        return lines.filter { it.id !in drop } to drop.size
    }

    /**
     * What the graph knows about each line (R26.5): a promise kept or still open, a plan later replaced, one thing
     * leading to another. A linked fact outside the outline is described by its own cut summary ([others]).
     */
    fun annotations(lines: List<Line>, links: List<Link>, others: Map<Long, Item>): Map<Long, String> {
        val inside = lines.associateBy { it.id }
        val notes = LinkedHashMap<Long, MutableList<String>>()
        fun add(id: Long, s: String) { if (id in inside) notes.getOrPut(id) { mutableListOf() } += s }
        fun ref(id: Long) = inside[id]?.ref
        fun other(id: Long) = others[id]?.let { summaryOf(it) }?.trimEnd('.')
        for (l in links) when (l.kind) {
            "supersedes" -> {   // from: the newer fact, to: the one it replaced
                add(l.to, ref(l.from)?.let { "later replaced by $it" } ?: "later replaced")
                (ref(l.to)?.let { "replaces $it" } ?: other(l.to)?.let { "replaces an earlier one: $it" })?.let { add(l.from, it) }
            }
            "fulfils" -> {      // from: what was done, to: the promise
                add(l.to, ref(l.from)?.let { "kept: $it" } ?: "kept")
                add(l.from, ref(l.to)?.let { "keeps $it" } ?: "keeps an earlier promise")
            }
            "led_to" -> {
                (ref(l.to)?.let { "led to $it" } ?: other(l.to)?.let { "led to: $it" })?.let { add(l.from, it) }
                if (l.from !in inside) other(l.from)?.let { add(l.to, "followed from: $it") }
            }
            "because" -> (ref(l.to)?.let { "because of $it" } ?: other(l.to)?.let { "because: $it" })?.let { add(l.from, it) }
        }
        val kept = links.filter { it.kind == "fulfils" }.map { it.to }.toSet()
        val replaced = links.filter { it.kind == "supersedes" }.map { it.to }.toSet()
        lines.filter { it.type == "Commitment" && it.id !in kept && it.id !in replaced }.forEach { add(it.id, "still open") }
        return notes.mapValues { (_, v) -> v.distinct().joinToString("; ") }
    }

    /** A typed relationship as a sentence: "Aunt Carol is Mum's younger sister", "Priya is your friend". */
    fun relationLine(r: Rel): String {
        val role = r.qualifier?.trim()?.takeIf { it.isNotEmpty() } ?: r.predicate.removeSuffix("_of").replace('_', ' ')
        return if (r.predicate.endsWith("_of")) when {
            r.objectIsYou -> "${r.subject} is your $role"
            r.subjectIsYou -> "You are ${r.obj}'s $role"
            else -> "${r.subject} is ${r.obj}'s $role"
        } else {
            val words = r.predicate.split('_')
            val verb = if (r.subjectIsYou) listOf(base(words.first())) + words.drop(1) else words
            "${if (r.subjectIsYou) "You" else r.subject} ${verb.joinToString(" ")} ${if (r.objectIsYou) "you" else r.obj}"
        }
    }
    private fun base(v: String) = when { v.endsWith("ies") -> v.dropLast(3) + "y"; v.endsWith("s") && !v.endsWith("ss") -> v.dropLast(1); else -> v }

    /** The outline as sent (before redaction): people and how they relate, then each week's lines with their marks. */
    fun render(people: List<Person>, relations: List<Rel>, lines: List<Line>, notes: Map<Long, String>, windowWeeks: Int, leftOut: Int): String = buildString {
        if (people.isNotEmpty()) {
            appendLine("People, and how often they come up:")
            people.forEach { appendLine("- ${it.name}: in ${it.weeks} of $windowWeeks weeks, ${it.facts} ${if (it.facts == 1) "fact" else "facts"}") }
            val rels = relations.filterNot { it.subjectIsYou && it.objectIsYou }.map(::relationLine).distinct()
            if (rels.isNotEmpty()) { appendLine("How they relate:"); rels.forEach { appendLine("- $it") } }
            appendLine()
        }
        lines.groupBy { it.week }.toSortedMap().forEach { (week, ls) ->
            appendLine("Week $week")
            ls.forEach { l -> appendLine("- ${l.ref} ${l.type}: ${l.text}" + (notes[l.id]?.let { " ($it)" } ?: "")) }
        }
        if (leftOut > 0) appendLine("($leftOut smaller facts left out to keep this short)")
    }.trim()

    private fun word(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    private fun words(s: String) = s.split(Regex("\\s+")).map(::word).filter { it.isNotEmpty() }
    private fun norm(s: String) = words(s).joinToString(" ")
}
