package app.kept.genui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BriefRulesTest {
    private val today = LocalDate.of(2026, 11, 22)   // Sunday

    @Test fun dueDatesAreRelativeToWhenThePromiseWasWritten() {
        assertEquals(LocalDate.of(2026, 11, 26), BriefRules.dueOf("Promise to send the Leeds deck by Thursday night.", LocalDate.of(2026, 11, 20)))
        assertEquals(LocalDate.of(2026, 11, 29), BriefRules.dueOf("Visit Mum on the 29th.", LocalDate.of(2026, 11, 21)))
        assertEquals(null, BriefRules.dueOf("Need to return Priya's copy of The Overstory.", LocalDate.of(2026, 11, 2)))
    }

    @Test fun rankingOverdueThenSoonThenChangesThenQuiet() {
        val open = listOf(
            BriefRules.Promise(1, "Send the Leeds deck", LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 26), 10, "Tom"),
            BriefRules.Promise(2, "Pay the gas bill", LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 20), 11, null),
            BriefRules.Promise(3, "Return Priya's copy of The Overstory", LocalDate.of(2026, 11, 2), null, 12, "Priya"),
        )
        val changed = listOf(BriefRules.Event(4, "Send the deck by Thursday night", LocalDate.of(2026, 11, 20), 13, "by Sunday night"),
            BriefRules.Event(1, "Promise to send the Leeds deck by Thursday night", LocalDate.of(2026, 11, 20), 10, "Promise to send the Leeds deck by Sunday night"))
        val mum = BriefRules.Person(9, "Mum", listOf(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 8), LocalDate.of(2026, 9, 15), LocalDate.of(2026, 10, 20)))
        val items = BriefRules.build(today, open, changed, emptyList(), listOf(mum))
        assertEquals(listOf("overdue", "week", "changed", "quiet", "open"), items.map { it.kind })
        assertTrue(items[0].reason.contains("2 days ago"))
        assertTrue(items[3].title.contains("Mum"))
        assertEquals("Send the Leeds deck", items[1].title)                       // tidied
        assertTrue(items[1].reason, items[1].reason.contains("was Sunday night"))   // merged, not a second item; only what changed
        // Months-old loose ends are not brought up.
        val stale = BriefRules.build(today, listOf(BriefRules.Promise(5, "Message Tom", LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 4), 14, null)), emptyList(), emptyList(), emptyList())
        assertTrue(stale.isEmpty())
        val twice = BriefRules.build(today, listOf(
            BriefRules.Promise(6, "Visit Mum on the 29th", LocalDate.of(2026, 11, 17), LocalDate.of(2026, 11, 29), 15, "Mum"),
            BriefRules.Promise(7, "Promise to visit on the 29th.", LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 29), 16, null)), emptyList(), emptyList(), emptyList())
        assertEquals(listOf("Visit Mum on the 29th"), twice.map { it.title })
    }

    @Test fun eachSuggestionHasOneTap() {
        val now = today.atTime(9, 30)
        val items = BriefRules.build(today, listOf(
            BriefRules.Promise(1, "Send the Leeds deck", LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 24), 10, "Tom"),
            BriefRules.Promise(2, "Pay the gas bill", LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 20), 11, null),
        ), emptyList(), emptyList(), emptyList(), now = now)
        assertEquals("remind:2026-11-24T09:00", items.first { it.key == "promise:1" }.act)
        assertEquals("remind:2026-11-23T09:00", items.first { it.key == "promise:2" }.act)   // overdue: tomorrow morning
        assertEquals("Remind me", items.first().action)
    }

    @Test fun dueTodayRemindsThisEveningOrSoon() {
        assertEquals(today.atTime(18, 0), BriefRules.remindAt("today", today, today.atTime(9, 0)))
        assertEquals(today.atTime(20, 0), BriefRules.remindAt("today", today, today.atTime(18, 40)))
    }

    @Test fun appointmentsFromDocumentsAndMissingMeals() {
        val now = today.atTime(14, 30)
        val appts = listOf(
            BriefRules.Appointment(5, "Blood test", today.plusDays(2).atTime(10, 30), "letter"),
            BriefRules.Appointment(6, "Dentist", today.plusDays(20).atTime(9, 0), "letter"),     // too far off
            BriefRules.Appointment(7, "Physio", today.minusDays(1).atTime(9, 0), "medical"),    // already past
        )
        val x = BriefRules.extras(now, appts, mealsToday = setOf("breakfast"), mealDaysThisWeek = 3)
        assertEquals(listOf("appointment", "meal"), x.map { it.kind })
        assertEquals("calendar:2026-11-24T10:30|Blood test", x[0].act)
        assertTrue(x[0].reason.startsWith("Tue 24 Nov, 10:30 am"))
        assertEquals("Log lunch", x[1].action)
        // Lunch already logged, or someone who doesn't log meals: no nudge.
        assertTrue(BriefRules.extras(now, emptyList(), setOf("lunch"), 3).isEmpty())
        assertTrue(BriefRules.extras(now, emptyList(), emptySet(), 1).isEmpty())
    }
}
