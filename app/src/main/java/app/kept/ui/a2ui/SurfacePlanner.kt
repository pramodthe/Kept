package app.kept.ui.a2ui

import app.kept.AppGraph
import app.kept.retrieval.Query
import java.time.LocalDate

/**
 * Chooses which A2UI cards to show for a question (R30). The plan comes from the on-device parse Ask already
 * makes (parse.v1: intent + entities + time range), so cards cost no extra Gemini Nano call; [SurfaceCompiler]
 * fills every value from the context graph. Returns A2UI v0.9 messages, or nothing when plain text is best.
 */
class SurfacePlanner(private val g: AppGraph) {
    data class Plan(val kind: String, val entityIds: List<Long>)

    suspend fun plan(q: Query): Plan? {
        val ids = resolve(q)
        val t = q.text.lowercase()
        return when {
            PREPARE.containsMatchIn(t) && ids.isNotEmpty() -> Plan("prepare", ids.take(1))
            CONNECTED.containsMatchIn(t) && ids.size >= 2 -> Plan("path", ids.take(2))
            q.intent == "money" || MONEY.containsMatchIn(t) -> Plan("money", emptyList())
            q.intent == "commitments" || PROMISES.containsMatchIn(t) -> Plan("promises", ids.take(1))
            q.isPeople && ids.isNotEmpty() -> Plan("person", ids.take(1))
            (q.intent == "period_summary" || TIMELINE.containsMatchIn(t)) && q.start != null -> Plan("timeline", ids.take(1))
            else -> null
        }
    }

    suspend fun compile(q: Query, today: LocalDate = LocalDate.now()): List<String> {
        val p = plan(q) ?: return emptyList()
        val c = SurfaceCompiler(g)
        return when (p.kind) {
            "prepare" -> c.person(p.entityIds[0], withPrep = false) + c.promises(p.entityIds[0])
            "path" -> c.path(p.entityIds[0], p.entityIds[1])
            "money" -> c.money(q.start, q.end, today)
            "promises" -> c.promises(p.entityIds.firstOrNull())
            "person" -> c.person(p.entityIds[0])
            "timeline" -> c.timeline(q.start!!, q.end ?: q.start, p.entityIds.firstOrNull())
            else -> emptyList()
        }
    }

    private suspend fun resolve(q: Query): List<Long> = app.kept.retrieval.ContextPacket.resolveEntities(g.db, q)

    companion object {
        private val PREPARE = Regex("\\b(prepare me|prep me|before i (see|meet)|catch me up on)\\b")
        private val CONNECTED = app.kept.retrieval.ContextPacket.CONNECTED
        private val MONEY = Regex("\\b(spend|spent|spending|cost|paid|money|bought)\\b")
        private val PROMISES = Regex("\\b(need to do|to-?dos?|promised|promise|owe|said i would|open loops|commitments?)\\b")
        private val TIMELINE = Regex("\\b(what happened|summari[sz]e|recap|timeline)\\b")
    }
}
