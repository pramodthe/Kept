package app.kept.agent.loop

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import app.kept.AppGraph
import app.kept.agent.general.webSearch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Does the loop's work: takes events from the inbox one at a time, runs the job each one is for, then lets the outbox
 * post what may go now (agent-v2.md §3.8).
 *
 * Every run reads Kept's records fresh (documents, prescriptions, to-dos) instead of remembering them, and a message
 * is worded again just before it is posted, so it is never stale: dropped if its item was done or is gone, reworded
 * if a day passed while it waited (R38.6). If the records can't be read, the run changes nothing and the next one
 * looks again. Each run is logged for "What check-ins did" (R38.9).
 */
class LoopRunner(private val graph: AppGraph) {
    private val context = graph.context
    private val dao = Loop.db(context)

    /**
     * Drains the inbox, posts what may go, and arms the next wake-up.
     *
     * Events that need Gemini Nano are left waiting unless Kept is on screen. A failing event is tried 3 times in all,
     * 1 and then 2 minutes apart (a wake-up is set for each retry), then marked failed. Not limited in count: it runs
     * until nothing runnable is left.
     */
    suspend fun drain() {
        val foreground = withContext(Dispatchers.Main) {
            ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        while (Loop.enabled(context)) {
            val now = System.currentTimeMillis()
            val e = dao.runnable(now).firstOrNull { it.needs != Loop.PHONE_MODEL || foreground } ?: break
            if (dao.claim(e.id, now, now + LEASE_MS) == 0) continue
            val started = System.nanoTime()
            val result = runCatching { handle(e) }
            val ms = (System.nanoTime() - started) / 1_000_000
            result.onSuccess { said ->
                dao.finish(e.id, "done", System.currentTimeMillis())
                // A wake-up only to post what waits says nothing itself; the outbox logs what it posts or why it waits.
                if (e.kind != Loop.DISPATCH) dao.log(LoopRun(at = now, woke = e.source, job = e.kind, result = said, ms = ms))
            }.onFailure { t ->
                if (e.attempts + 1 >= 3) dao.finish(e.id, "failed", System.currentTimeMillis(), t.javaClass.simpleName)
                else dao.retry(e.id, System.currentTimeMillis() + 60_000L * (e.attempts + 1), t.javaClass.simpleName)
                dao.log(LoopRun(at = now, woke = e.source, job = e.kind, result = "Failed: ${t.javaClass.simpleName}", ms = ms))
            }
            Loop.log("${e.source} ${e.kind}: ${if (result.isSuccess) "done" else "failed"} in $ms ms")
        }
        if (Loop.enabled(context)) dispatch()
        Loop.armNext(context)
        // Finished events are kept a week (enough to de-duplicate a late delivery); the run log 30 days.
        val day = 24 * 60 * 60_000L
        dao.pruneEvents(System.currentTimeMillis() - 7 * day); dao.pruneRuns(System.currentTimeMillis() - 30 * day)
        // A grounded answer and its Search suggestions are kept no longer than needed: gone once their plan has passed.
        dao.clearPastDetails(System.currentTimeMillis())
    }

    /** Runs one event's job. Returns what it did, in words, for the log; throws to be retried. */
    private suspend fun handle(e: InboxEvent): String = when (e.kind) {
        Loop.PLAN -> plan()
        Loop.FIRE -> fire(e.payload)
        Loop.REPLY -> reply(e.payload)
        Loop.THINK -> think(e.payload)
        Loop.LOOK -> look(e.payload.takeIf { it.isNotBlank() && it != Loop.LOOKAHEAD }?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
        Loop.DISPATCH -> "Looked at what waits to be shown"
        else -> "Unknown kind ${e.kind}: skipped"
    }

    /** Sets a follow-up for everything ahead, and removes follow-ups whose item is gone (if they never fired). */
    private suspend fun plan(): String {
        val items = items() ?: return "Couldn't read your records; nothing changed, the next check-in looks again"
        val now = LocalDateTime.now()
        val wanted = LoopRules.followUps(items, now)
        var added = 0
        for (f in wanted) if (dao.addTimer(LoopTimer(f.key, Loop.FOLLOW_UP, Loop.FIRE, Loop.ms(f.at), label = f.label)) != -1L) added++
        val keys = wanted.map { it.key }.toSet()
        val gone = dao.timers().filter { it.kind == Loop.FOLLOW_UP && it.job == Loop.FIRE && it.key !in keys }.map { it.key }
        if (gone.isNotEmpty()) dao.deleteUnfired(gone)
        // Think ahead: each new item ahead becomes one THINK event (once a day at most, until it is thought about).
        var toThink = 0
        if (Loop.thinkEnabled(context)) {
            val fresh = thinkItems(dao.thoughtKeys().toSet(), dao.thinkTitles().toSet())
            val day = LocalDate.now()
            for (i in fresh) if (dao.offer(InboxEvent(source = "plan", sourceId = "think:${i.key}:$day", kind = Loop.THINK, payload = i.key,
                    needs = Loop.CLOUD, createdAt = System.currentTimeMillis())) != -1L) toThink++
        }
        return "Looked at your documents and prescriptions: ${wanted.size} coming up" +
            (if (added > 0) ", $added new" else "") + (if (gone.isNotEmpty()) ", ${gone.size} no longer needed" else "") +
            (if (toThink > 0) "; $toThink new to think about" else "")
    }

    /**
     * Thinks ahead about one item ([ThinkAhead]) and queues the question if there is one. Each item is thought about once.
     *
     * First with the context graph ([app.kept.memory.adk.ThinkAgent]): cloud Gemini (the policy's think model, Gemini 4
     * Hydrogen by default) sees what memory knows about the item and may search it, through the same privacy wrapper as
     * Ask's agent. If that fails for any reason (memory unreadable, a request the privacy checks stopped, quota, an
     * answer that isn't JSON), one sealed request with the item alone ([plainThink]); the log says which ("item only").
     *
     * @return What happened, for the log. Throws (to be retried) while offline or if the request fails.
     */
    private suspend fun think(key: String): String {
        if (!Loop.thinkEnabled(context)) return "Think ahead is off: skipped"
        val item = thinkItems(emptySet(), emptySet(), limit = Int.MAX_VALUE).firstOrNull { it.key == key }
            ?: return "Nothing to think about: done or gone"
        if (!app.kept.core.ai.Online.now(context)) throw IllegalStateException("offline")
        val now = LocalDateTime.now()
        val viaMemory = runCatching { graph.thinkAgent.think(ThinkAhead.rules(), ThinkAhead.question(item, now), item.key) }
            .onFailure { Loop.log("think with memory failed: ${it.javaClass.simpleName}") }.getOrNull()
            // "I don't know." (out of search rounds) or prose instead of JSON: the plain request decides instead.
            ?.takeIf { '{' in it.text }
        val (answer, used, names) = if (viaMemory != null) {
            Triple(viaMemory.text, graph.policy.current.thinkModelName + ", with memory (" +
                (if (viaMemory.tools.isEmpty()) "no searches" else viaMemory.tools.size.let { "$it search${if (it == 1) "" else "es"}" }) + ")",
                { s: String -> s })
        } else plainThink(ThinkAhead.prompt(item, now), item) ?: return "Not sent: Kept stopped it, a name would have left the phone"
        val t = ThinkAhead.parse(answer, item, now)
        dao.thought(Thought(item.key, System.currentTimeMillis(), t.say, used, t.question.takeIf { t.say }))
        if (!t.say) return "Thought about “${item.what}”: nothing to add · $used"
        // A token left in the answer is one that wasn't sent: it would be put back as a guess, so nothing is said.
        if (ThinkAhead.unknownTokens(names(t.question + " " + t.why + " " + t.remindTitle.orEmpty()), "").isNotEmpty())
            return "Thought about “${item.what}”: the answer named something that wasn't sent, so Kept said nothing · $used"
        val question = names(t.question)
        val title = t.remindTitle?.let(names)
        val at = t.remindAt
        dao.queue(OutboxMessage(key = "think:${item.key}", job = Loop.THINK, title = question,
            text = names(t.why).ifBlank { "About “${item.what}”." },
            actLabel = if (title != null && at != null) "Remind me ${LoopRules.dayTime(at, now)}" else null,
            act = at?.let { "remind:$it" }, actTitle = title,
            why = "You added “${item.what.take(50)}”, and Kept looked ahead ($used, names hidden).",
            createdAt = System.currentTimeMillis(), itemAt = item.at?.let(Loop::ms)))
        return "Thought about “${item.what}”: asked “$question” · $used"
    }

    /**
     * The evening look-ahead: tomorrow's reminders and appointments (or those of [day]), checked against today's
     * information with Google Search grounding (cloud Gemini), recorded in the ledger as "look_ahead".
     *
     * What is sent: each plan's title (a health appointment's only as "An appointment") and time, and the home town.
     * Place names and the home town stay readable so the search can use them; names of people and organisations are
     * always hidden, even when they contain the town ("Brighton Fertility Clinic").
     *
     * A finding is queued in Kept's own words, tied to the plan it is about; the grounded answer, with the sources and
     * Google's Search suggestions it must be shown with, opens in Ask when the user taps it, and is never logged.
     * Offline, it tries again every 30 minutes until 22:00.
     *
     * @param day The day to look at; tomorrow if null.
     * @return What happened, for the log. Throws (to be retried) if the search fails.
     */
    private suspend fun look(day: LocalDate? = null): String {
        if (!Loop.thinkEnabled(context)) return "Think ahead is off: skipped"
        val now = LocalDateTime.now()
        val date = day ?: now.toLocalDate().plusDays(1)
        val items = thinkItems(emptySet(), emptySet(), limit = Int.MAX_VALUE).filter { it.at?.toLocalDate() == date }
        if (items.isEmpty()) return "Looked ahead at ${date.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}: nothing planned to look up"
        if (!app.kept.core.ai.Online.now(context)) {
            val again = now.plusMinutes(30)
            if (again.hour >= LOOK_UNTIL) return "Offline: no look-ahead tonight"
            Loop.lookAgainAt(context, again)
            return "Offline: will look again at ${again.toLocalTime().withSecond(0).withNano(0)}"
        }
        val home = graph.noteMemory.home()
        // A health appointment is sent only as "An appointment": the search needs when, not what for.
        val sent = items.map { if (ThinkAhead.isHealth(it)) it.copy(what = "An appointment") else it }
        val prompt = ThinkAhead.lookPrompt(sent, home, now)
        // Places stay readable, and the home town even when it was learned as a plain name; people and organisations
        // never, and the town is not hidden as a part of their names while they are hidden whole.
        fun isTown(e: app.kept.core.privacy.ScopeEntity) = home != null && e.type != "person" && e.type != "org" &&
            (e.aliases + e.canonical).any { it.equals(home, ignoreCase = true) }
        val scope = app.kept.core.privacy.CloudScope.current().filter { it.type != "place" && !isTown(it) }
        val ledger = graph.db.ledger()
        val sealed = app.kept.core.privacy.CloudPayload.seal(prompt, scope, app.kept.core.privacy.ConsentLevel.ONE_ITEM, readable = listOfNotNull(home))
        val payload = (sealed as? app.kept.core.privacy.CloudPayload.Outcome.Sealed)?.payload ?: run {
            val b = sealed as app.kept.core.privacy.CloudPayload.Outcome.Blocked
            ledger.insert(app.kept.core.data.LedgerItem(at = System.currentTimeMillis(), feature = LOOK_FEATURE, consentLevel = "-", model = "-",
                payloadText = "", payloadBytes = b.redactedPreview.length, responseBytes = 0, assertionReportJson = b.report.toJson(), status = "blocked"))
            return "Not sent: Kept stopped it, a name would have left the phone"
        }
        val id = ledger.insert(app.kept.core.data.LedgerItem(at = System.currentTimeMillis(), feature = LOOK_FEATURE, consentLevel = "one_item",
            model = graph.ai.cloudModel, payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0,
            assertionReportJson = payload.report.toJson(), status = "pending"))
        val web = try { graph.ai.webSearch(payload).value }
            catch (e: Exception) { ledger.fail(id, graph.ai.cloudModel); throw e }
        ledger.finalize(id, "sent", payload.text, web.text.length, graph.ai.lastCloudModel)
        val found = ThinkAhead.parseLook(web.text)
            ?: return "Looked ahead at ${items.size} plan(s)${home?.let { " around $it" }.orEmpty()} with Google Search: nothing worth saying · ${graph.ai.lastCloudModel}"
        fun names(s: String) = app.kept.core.privacy.Rehydrator.apply(s, payload.map)
        val detail = kotlinx.serialization.json.buildJsonObject {
            put("text", kotlinx.serialization.json.JsonPrimitive(names(found.say) + (if (found.why.isNotBlank()) "\n\n" + names(found.why) else "")))
            put("widget", kotlinx.serialization.json.JsonPrimitive(web.widget))
            put("queries", kotlinx.serialization.json.JsonArray(web.queries.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            put("sources", kotlinx.serialization.json.JsonArray(web.sources.map { s -> kotlinx.serialization.json.buildJsonObject {
                put("title", kotlinx.serialization.json.JsonPrimitive(s.title)); put("uri", kotlinx.serialization.json.JsonPrimitive(s.uri))
                put("domain", kotlinx.serialization.json.JsonPrimitive(s.domain)) } }))
        }.toString()
        // The plan the finding is about (matched on what was sent, shown with its real title), else the first one.
        val matched = ThinkAhead.aboutWhich(sent, found.say)?.let { w -> sent.indexOfFirst { it.what == w } }?.takeIf { it >= 0 }
        val plan = items[matched ?: items.indices.minBy { items[it].at!! }]
        val about = if (matched != null || items.size == 1) plan.what else "your plans"
        dao.queue(OutboxMessage(key = "look:${plan.key}|${found.say.hashCode()}", job = Loop.LOOK,
            title = "Worth a look before $about · ${ThinkAhead.whenLabel(plan.at!!)}",
            text = "Kept checked today's weather and news for it. Tap to see what it found, with its sources.",
            actLabel = "See what it found", act = Loop.LOOK, actTitle = about,
            why = "Looked up with Google Search by Gemini; names of people hidden.",
            createdAt = System.currentTimeMillis(), itemAt = plan.at.let(Loop::ms), detail = detail))
        // In Kept's own words: the grounded answer is shown only with its sources and Search suggestions, in Ask.
        return "Looked ahead at ${items.size} plan(s) with Google Search: found something about “$about” · ${graph.ai.lastCloudModel}"
    }

    /**
     * Think ahead without memory: one sealed request with the item alone, recorded in the ledger. Uses the policy's
     * think model, or Kept's usual cloud model if this project can't use it.
     *
     * @return The answer (names still as tokens), the model, and how to put names back; null if sealing stopped it.
     */
    private suspend fun plainThink(prompt: String, item: ThinkAhead.Item): Triple<String, String, (String) -> String>? {
        val ledger = graph.db.ledger()
        val sealed = app.kept.core.privacy.CloudPayload.seal(prompt, app.kept.core.privacy.CloudScope.current(), app.kept.core.privacy.ConsentLevel.ONE_ITEM)
        val payload = (sealed as? app.kept.core.privacy.CloudPayload.Outcome.Sealed)?.payload ?: run {
            val b = sealed as app.kept.core.privacy.CloudPayload.Outcome.Blocked
            ledger.insert(app.kept.core.data.LedgerItem(at = System.currentTimeMillis(), feature = FEATURE, consentLevel = "-", model = "-",
                payloadText = "", payloadBytes = b.redactedPreview.length, responseBytes = 0, assertionReportJson = b.report.toJson(), status = "blocked"))
            dao.thought(Thought(item.key, System.currentTimeMillis(), false, "-"))
            return null
        }
        val model = graph.policy.current.thinkModelName
        val id = ledger.insert(app.kept.core.data.LedgerItem(at = System.currentTimeMillis(), feature = FEATURE, consentLevel = "one_item",
            model = model, payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0,
            assertionReportJson = payload.report.toJson(), status = "pending"))
        val answer = try {
            runCatching { graph.ai.cloudText(payload, model, json = true) }.recoverCatching { e ->
                // A model this project can't use (not found, not allowed): Kept's usual cloud model instead.
                val m = e.message.orEmpty().lowercase()
                if ("not found" in m || "404" in m || "not supported" in m || "permission" in m || "403" in m) graph.ai.cloudText(payload, null, json = true)
                else throw e
            }.getOrThrow().value
        } catch (e: Exception) { ledger.fail(id, model); throw e }
        ledger.finalize(id, "sent", payload.text, answer.length, graph.ai.lastCloudModel)
        // Only tokens that were sent are put back; any other stays a token, and is caught by the caller.
        return Triple(answer, graph.ai.lastCloudModel + ", item only") { s: String ->
            if (ThinkAhead.unknownTokens(s, payload.text).isNotEmpty()) s else app.kept.core.privacy.Rehydrator.apply(s, payload.map)
        }
    }

    /**
     * The items Think ahead can look at, read now: reminders with a time, appointments in documents, and notes from
     * the last 3 days that mention a time ahead ([ThinkAhead.items]).
     */
    private suspend fun thinkItems(thought: Set<String>, own: Set<String>, limit: Int = ThinkAhead.MAX_PER_PLAN): List<ThinkAhead.Item> =
        withContext(Dispatchers.IO) {
            val now = LocalDateTime.now()
            fun time(s: String?) = s?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
            val todos = graph.db.actions().open().map { ThinkAhead.Todo(it.id, it.text, time(it.dueAt)) }
            val docs = graph.db.docs().stored().mapNotNull { d ->
                val at = time(d.appointmentAt) ?: return@mapNotNull null
                ThinkAhead.DocAppointment(d.noteId, d.appointmentWhat ?: d.title ?: "Appointment", at, d.type, d.title, d.text)
            }.distinctBy { it.noteId to it.at }
            val notes = graph.db.notes().writtenSince(Loop.ms(now.minusDays(3)), 20).map { n ->
                val written = LocalDateTime.ofInstant(Instant.ofEpochMilli(n.createdAt), ZoneId.systemDefault())
                ThinkAhead.Note(n.id, n.text, written, app.kept.core.time.DateResolver.resolve(n.text, written)?.at)
            }
            ThinkAhead.items(todos, docs, notes, now, thought, own, limit)
        }

    /** A follow-up is due: queue its message, or nothing if its item was done or is gone. Throws (to retry) if unreadable. */
    private suspend fun fire(key: String): String {
        val items = items() ?: throw IllegalStateException("records unreadable")
        val m = LoopRules.message(key, items, LocalDateTime.now()) ?: return "Nothing to say: done or gone since it was set"
        val id = dao.queue(OutboxMessage(key = m.key, job = m.job, title = m.title, text = m.text, actLabel = m.actLabel, act = m.act,
            actTitle = m.actTitle, why = m.why, createdAt = System.currentTimeMillis()))
        return if (id == -1L) "Already said: ${m.title}" else "Queued: ${m.title}"
    }

    /**
     * The user answered a notification ("4,5|later"): the answer is recorded for each of its messages once, and moves
     * the budget once (decision 16 counts notifications, not the messages merged into them).
     */
    private suspend fun reply(payload: String): String {
        val ids = payload.substringBefore('|').split(',').mapNotNull { it.trim().toLongOrNull() }
        val outcome = payload.substringAfter('|', "")
        if (ids.isEmpty() || outcome.isBlank()) return "Bad reply"
        val at = System.currentTimeMillis()
        val recorded = ids.filter { dao.outcome(it, outcome, at) > 0 }
        if (recorded.isEmpty()) return "Answer already recorded"
        Loop.answered(context, outcome)
        val titles = recorded.mapNotNull { dao.message(it)?.title }.joinToString(" · ").ifBlank { "a message" }
        return "You ${when (outcome) { Loop.ACTED -> "opened"; Loop.LATER -> "put off"; else -> "dismissed" }}: $titles" +
            " · ${Loop.budget(context).budget} a day now"
    }

    /**
     * Posts what may go now (quiet hours, budget, merging), worded for now, and sets a wake-up for the rest. Removes
     * messages whose item is gone. Does nothing if the records can't be read or Kept may not post notifications; the
     * next check-in, or Kept coming on screen, tries again.
     */
    private suspend fun dispatch() {
        val queued = dao.queued()
        if (queued.isEmpty()) return
        val items = items() ?: return
        val now = LocalDateTime.now()
        // Reminders and appointments still ahead, for Think ahead's questions (one about a finished reminder is dropped).
        val ahead = if (queued.any { it.job == Loop.THINK || it.job == Loop.LOOK })
            thinkItems(emptySet(), emptySet(), limit = Int.MAX_VALUE).map { "think:${it.key}" }.toSet() else null
        val r = LoopRules.refresh(queued, items, now, ahead)
        if (r.stale.isNotEmpty()) {
            dao.deleteQueued(r.stale.map { it.id })
            log("Dropped ${r.stale.size}: done or gone before it was shown")
        }
        if (r.current.isEmpty()) return
        if (!LoopNotifier.canNotify(context)) {
            logOnce("Not sent: notifications are off for Kept")
            return
        }
        val d = Pacing.decide(r.current, now, System.currentTimeMillis(), dao.notificationsSince(Loop.startOfToday()), Loop.budget(context).budget)
        if (d.post.isNotEmpty()) {
            d.post.forEach { m -> dao.update(m) }
            val notification = LoopNotifier.post(context, d.post) ?: return logOnce("Not sent: notifications are off for Kept")
            dao.sent(d.post.map { it.id }, System.currentTimeMillis(), notification)
            log("Sent: " + d.post.joinToString(" · ") { it.title })
        }
        if (r.current.size == d.post.size) return
        val at = d.retryAt ?: return
        // Logged once per new waiting time, not on every wake-up while it waits; "again now" needs no log.
        val already = dao.timers().any { it.key == Loop.DISPATCH_KEY && it.at == Loop.ms(at) }
        Loop.dispatchAt(context, at)
        if (!already && at.isAfter(now)) log("Waiting until ${at.toLocalTime().withSecond(0).withNano(0)}" +
            (if (at.toLocalDate() != now.toLocalDate()) " tomorrow" else "") + ": " +
            if (Pacing.quiet(now)) "quiet hours" else "today's ${Loop.budget(context).budget} already sent")
    }

    private suspend fun log(result: String) =
        dao.log(LoopRun(at = System.currentTimeMillis(), woke = "outbox", job = Loop.DISPATCH, result = result, ms = 0))

    /** Logs [result] unless it is already the latest line (a state that repeats on every wake-up). */
    private suspend fun logOnce(result: String) {
        if (dao.runs(1).firstOrNull()?.result != result) log(result)
    }

    /**
     * Kept's records the jobs look at, read now: appointments in documents, repeats on prescriptions, open to-dos.
     *
     * @return The records; null if any of them couldn't be read (so a failed read is never taken for "nothing ahead").
     */
    private suspend fun items(): LoopRules.Items? = withContext(Dispatchers.IO) {
        runCatching {
            val todos = graph.db.actions().open()
            val appointments = graph.db.docs().stored().mapNotNull { d ->
                val at = d.appointmentAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return@mapNotNull null
                LoopRules.Appointment(d.noteId, d.appointmentWhat ?: d.title ?: "Appointment", at, d.type)
            }.distinctBy { it.noteId to it.at }
            val repeats = graph.medicines.current().mapNotNull { c ->
                val due = c.med.repeatDue ?: c.med.runsOut ?: return@mapNotNull null
                val ordered = todos.any { t -> t.text.contains(c.med.name, ignoreCase = true) && ORDER.containsMatchIn(t.text) }
                LoopRules.Repeat(c.med.key, c.med.name, due, ordered)
            }
            LoopRules.Items(appointments, repeats)
        }.onFailure { Loop.log("records unreadable: ${it.javaClass.simpleName}") }.getOrNull()
    }

    private companion object {
        /** How long a run may hold an event before another run can take it (a crash leaves it waiting this long). */
        const val LEASE_MS = 2 * 60_000L
        /** Think ahead's requests in the ledger ("What left this phone"). */
        const val FEATURE = "think_ahead"
        /** The evening look-ahead's requests in the ledger. */
        const val LOOK_FEATURE = "look_ahead"
        /** An offline look-ahead is tried again until this hour. */
        const val LOOK_UNTIL = 22
        val ORDER = Regex("(?i)\\b(order|repeat|refill|collect)\\b")
    }
}
