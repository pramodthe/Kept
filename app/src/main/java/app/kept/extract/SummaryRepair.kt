package app.kept.extract

import app.kept.data.KeptDatabase

/**
 * Repairs facts stored before the validator's script check: a summary (or reason) written in a writing system the
 * note never uses is replaced by the user's own quote. Cheap; runs at start-up and returns the notes it changed.
 */
object SummaryRepair {
    suspend fun run(db: KeptDatabase): Set<Long> {
        val changed = HashSet<Long>()
        for (f in db.graph().factTexts()) {
            val badSummary = Validator.foreignScript(f.summary, f.noteText)
            val badReason = f.reason != null && Validator.foreignScript(f.reason, f.noteText)
            if (!badSummary && !badReason) continue
            db.graph().setSummary(f.factId, if (badSummary) f.quote.trim().take(200) else f.summary, if (badReason) null else f.reason)
            changed += f.noteId
        }
        // To-dos made from such a fact carried the same text ("Schedule a blood测试…"): give them the repaired wording.
        val facts = db.graph().factTexts().associateBy { it.factId }
        for (a in db.actions().all()) {
            val f = a.sourceFactId?.let { facts[it] } ?: continue
            if (Validator.foreignScript(a.text, f.noteText)) db.actions().update(a.copy(text = f.summary.trim().take(200)))
        }
        return changed
    }
}
