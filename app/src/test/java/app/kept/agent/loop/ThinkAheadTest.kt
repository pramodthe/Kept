package app.kept.agent.loop

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Think ahead's plain parts: which items it looks at, the instruction, and reading the model's answer. */
class ThinkAheadTest {
    private val now = LocalDateTime.of(2026, 11, 30, 14, 0)
    private val blood = ThinkAhead.Todo(31, "Blood test", LocalDateTime.of(2026, 12, 4, 9, 15))
    private val letter = ThinkAhead.DocAppointment(202, "Blood test", LocalDateTime.of(2026, 12, 4, 9, 15), "medical",
        "Fernhill Neurology Clinic letter", "Please attend: Blood test: Friday 4 December 2026 at 9:15")
    private val trip = ThinkAhead.Note(7, "Booked flights to Lisbon for the 12th!", now.minusHours(2), LocalDateTime.of(2026, 12, 12, 9, 0))

    @Test fun newThingsAheadAreThoughtAboutOnce() {
        val items = ThinkAhead.items(listOf(blood), listOf(letter), listOf(trip), now, emptySet(), emptySet())
        assertEquals(listOf("todo:31:2026-12-04T09:15", "appt:202:2026-12-04T09:15", "note:7:${trip.text.hashCode()}"), items.map { it.key })
        val again = ThinkAhead.items(listOf(blood), listOf(letter), listOf(trip), now, items.map { it.key }.toSet(), emptySet())
        assertTrue("each item once", again.isEmpty())
    }

    @Test fun pastFarOldOrOwnItemsAreLeftOut() {
        val past = blood.copy(id = 1, dueAt = now.minusDays(1))
        val far = blood.copy(id = 2, dueAt = now.plusDays(60))
        val undated = blood.copy(id = 3, dueAt = null)
        val oldNote = trip.copy(id = 8, written = now.minusDays(5))
        val own = ThinkAhead.Todo(4, "Stop eating at 21:15", LocalDateTime.of(2026, 12, 3, 21, 15))
        val items = ThinkAhead.items(listOf(past, far, undated, own), emptyList(), listOf(oldNote), now, emptySet(), setOf("stop eating at 21:15"))
        assertTrue(items.isEmpty())
    }

    @Test fun atMostAFewPerPlanSoonestFirst() {
        val many = (1..9L).map { ThinkAhead.Todo(it, "Thing $it", now.plusDays(10 - it)) }
        val items = ThinkAhead.items(many, emptyList(), emptyList(), now, emptySet(), emptySet())
        assertEquals(ThinkAhead.MAX_PER_PLAN, items.size)
        assertEquals("Thing 9", items.first().what)
    }

    @Test fun theInstructionAsksForOneQuestionAboutTheItem() {
        val p = ThinkAhead.prompt(ThinkAhead.items(listOf(blood), emptyList(), emptyList(), now, emptySet(), emptySet()).single(), now, "Europe/London")
        assertTrue(p.contains("A reminder they set: \"Blood test\", on Friday 4 December 2026 at 09:15."))
        assertTrue(p.contains("Ask, don't tell"))
        assertTrue(p.contains("Now: Monday 30 November 2026 at 14:00 (Europe/London)."))
    }

    private val item = ThinkAhead.Item("todo:31", "Blood test", LocalDateTime.of(2026, 12, 4, 9, 15), "")

    @Test fun theAnswerIsReadSafely() {
        val t = ThinkAhead.parse("""Here: {"say": true, "question": "Did the clinic say to fast before it?", "why": "Blood tests often need 8–12 hours without food.",
            "remind_title": "Stop eating", "remind_at": "2026-12-03T21:15"}""", item, now)
        assertTrue(t.say); assertEquals("Did the clinic say to fast before it?", t.question)
        assertEquals(LocalDateTime.of(2026, 12, 3, 21, 15), t.remindAt); assertEquals("Stop eating", t.remindTitle)
        assertFalse(ThinkAhead.parse("""{"say": false}""", item, now).say)
        assertFalse(ThinkAhead.parse("""{"say": true, "question": ""}""", item, now).say)
        assertFalse(ThinkAhead.parse("I can't help with that.", item, now).say)
    }

    @Test fun aReminderAfterTheItemOrInThePastIsDropped() {
        val late = ThinkAhead.parse("""{"say": true, "question": "Fast?", "remind_title": "Stop eating", "remind_at": "2026-12-05T08:00"}""", item, now)
        assertTrue(late.say); assertNull(late.remindAt); assertNull(late.remindTitle)
        val past = ThinkAhead.parse("""{"say": true, "question": "Fast?", "remind_title": "Stop eating", "remind_at": "2026-11-29T08:00"}""", item, now)
        assertNull(past.remindAt)
    }

    @Test fun aQuestionWaitsUntilItsItemHasPassed() {
        val at = item.at!!.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val q = OutboxMessage(id = 3, key = "think:todo:31", job = Loop.THINK, title = "Did the clinic say to fast?", text = "", why = "",
            createdAt = 0, itemAt = at)
        assertEquals(listOf(3L), LoopRules.refresh(listOf(q), LoopRules.Items(), now).current.map { it.id })
        assertEquals("kept word for word", "Did the clinic say to fast?", LoopRules.refresh(listOf(q), LoopRules.Items(), now).current.single().title)
        assertEquals(listOf(3L), LoopRules.refresh(listOf(q), LoopRules.Items(), item.at.plusHours(1)).stale.map { it.id })
        assertEquals("a question about a reminder that is done is dropped", listOf(3L),
            LoopRules.refresh(listOf(q), LoopRules.Items(), now, ahead = emptySet()).stale.map { it.id })
        assertEquals(listOf(3L), LoopRules.refresh(listOf(q), LoopRules.Items(), now, ahead = setOf("think:todo:31")).current.map { it.id })
    }

    @Test fun aTokenThatWasntSentIsCaught() {
        val sent = "An appointment at [ORG_3]: \"[PERSON_4]'s blood test\""
        assertTrue(ThinkAhead.unknownTokens("Did [ORG_3] say to fast?", sent).isEmpty())
        assertEquals(setOf("[ORG_9]"), ThinkAhead.unknownTokens("Did [ORG_9] say to fast?", sent))
    }
}
