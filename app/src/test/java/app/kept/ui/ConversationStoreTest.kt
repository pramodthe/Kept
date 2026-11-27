package app.kept.ui

import app.kept.ai.Source
import app.kept.retrieval.AskOutcome
import app.kept.retrieval.Citation
import app.kept.retrieval.RankedResult
import app.kept.retrieval.RetrievalTrace
import app.kept.retrieval.SourceRef
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The conversation survives a restart: what was asked and answered comes back as it was shown. */
class ConversationStoreTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    private fun roundTrip(t: Turn): Turn {
        val text = json.encodeToString(listOf(ConversationStore.store(t)))
        return ConversationStore.restore(json.decodeFromString<List<ConversationStore.Stored>>(text).single())
    }

    @Test fun anAnswerComesBackWithItsCitations() {
        val cite = Citation(2, RankedResult(SourceRef(SourceRef.Kind.FACT, 9), 41, LocalDate.of(2026, 11, 2), null, null,
            RetrievalTrace(emptyMap(), null, emptyList(), 1.0)), "[2] paid Theo back")
        val t = Turn("Did I pay Theo back?", at = 1_000L).apply {
            busy = false; outcome = AskOutcome.Answer("Yes, £40 on 2 Nov [2].", Source.ON_DEVICE, listOf(cite), setOf(2), emptyMap(), 0)
        }
        val back = roundTrip(t)
        val a = back.outcome as AskOutcome.Answer
        assertEquals("Did I pay Theo back?", back.question); assertEquals(1_000L, back.at)
        assertEquals("Yes, £40 on 2 Nov [2].", a.text); assertEquals(setOf(2), a.cited)
        assertEquals(41L, a.citations.single().result.noteId); assertEquals(LocalDate.of(2026, 11, 2), a.citations.single().result.date)
        assertTrue(back.restored)
    }

    @Test fun aKeptNoteAndAMarkerComeBack() {
        val kept = roundTrip(Turn("My locker code is 4512", at = 2L).apply { busy = false; saved = SavedTurn(77, "My locker code is 4512") })
        assertEquals(77L, kept.saved!!.noteId)
        val marker = roundTrip(Turn("", at = 3L).apply { busy = false; marker = "Asking about this note: Lunch with Tom" })
        assertEquals("Asking about this note: Lunch with Tom", marker.marker)
    }

    @Test fun anUnconfirmedOfferComesBackAsARecord() {
        val t = Turn("Remind me to call Ines at 6", at = 4L).apply {
            busy = false
            agent = app.kept.agent.AgentOutcome.Preview("p", app.kept.agent.Tool.ADD_ACTION, app.kept.agent.PlanArgs(text = "Call Ines"), "Add to-do: Call Ines", null, "rules")
        }
        assertEquals("Offered: Add to-do: Call Ines (not confirmed)", roundTrip(t).pastReply)
    }
}
