package app.kept.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reflect's outline (found in a real payload on 25 Nov): one line per fact, no commands, no note words, no names. */
class ReflectOutlineTest {
    private fun item(id: Long, type: String, summary: String, week: String = "2026-W44", quote: String = "", ents: List<String> = emptyList()) =
        ReflectOutline.Item(week, id, type, summary, quote, ents)

    @Test fun theSamePurchaseIsSentOncePerWeek() {
        val lines = ReflectOutline.lines(listOf(
            item(1, "Purchase", "Bought a rice cooker at Currys for £45.00."),
            item(2, "Purchase", "Total of the purchase was £45.00."),
            item(3, "Purchase", "Rice cooker from Currys costing £45."),
            item(4, "Purchase", "Bought a rice cooker for £45.00.", week = "2026-W46"),
            item(5, "Purchase", "Paid £12.50 for parking."),
        ))
        assertEquals(listOf(1L, 4L, 5L), lines.map { it.id })
    }

    @Test fun theSameLineIsSentOnce() {
        val lines = ReflectOutline.lines(listOf(item(1, "Event", "Went climbing with Theo."), item(2, "Event", "went climbing with Theo"), item(1, "Event", "Went climbing with Theo.")))
        assertEquals(1, lines.size)
    }

    @Test fun commandsToThePhoneAreNotFactsAboutTheUser() {
        val lines = ReflectOutline.lines(listOf(item(1, "Instruction", "Set a timer for 20 minutes."), item(2, "Decision", "Decided to cycle to work.")))
        assertEquals(listOf(2L), lines.map { it.id })
    }

    @Test fun aSummaryRepeatingTheNoteIsCutNotBlanked() {
        val quote = "honestly I finally slept eight full hours for the first time in ages last night"
        val text = ReflectOutline.summaryOf(item(1, "Observation", "Finally slept eight full hours for the first time in ages.", quote = quote))!!
        assertTrue(text, text.endsWith("…"))
        assertTrue(text, text.startsWith("Finally slept eight full hours"))
        val w = text.lowercase().filter { it.isLetterOrDigit() || it == ' ' }.split(' ').filter { it.isNotEmpty() }
        assertTrue("at most 7 words of the note", w.size <= 7)
        assertEquals("Paid the deposit.", ReflectOutline.summaryOf(item(2, "Purchase", "Paid the deposit.", quote = quote)))
    }

    @Test fun namesKeptNeverLearnedAreFound() {
        val known = listOf("Theo", "Nadia")
        assertEquals(listOf("Harbour Lane"), ReflectOutline.unknownNames(listOf("Lunch with Theo and Nadia at the Harbour Lane deli."), known))
        assertEquals(listOf("Leeds Bradford"), ReflectOutline.unknownNames(listOf("Flew to Leeds Bradford on Sunday."), known))
        assertEquals(emptyList<String>(), ReflectOutline.unknownNames(listOf("Gas bill for Oct-31 Oct 2026 was £61.40."), known))
        // A cut summary ends in "…": the name before it is still the known one, not a new one.
        assertEquals(emptyList<String>(), ReflectOutline.unknownNames(listOf("Decided not to go for the Kemp…"), known + "Kemp"))
        // Sentence starts, days, months, holidays and generic words alone are not names.
        assertEquals(emptyList<String>(), ReflectOutline.unknownNames(listOf("Halloween party on Friday in October.", "Nadia rang. Theo came to the Station Road flat? No."), known))
    }

    @Test fun anOutlinePayloadCarriesNoNameAtAll() {
        val scope = listOf(ScopeEntity(1, "person", "Aunt Philippa", listOf("Aunt Philippa")), ScopeEntity(-2000, "org", "SAINSBURY'S LOCAL", listOf("SAINSBURY'S LOCAL")))
        val lines = ReflectOutline.lines(listOf(
            item(1, "Commitment", "Send Philippa the photos this week."),
            item(2, "Purchase", "Groceries from Sainsbury's Local for £8.20."),
            item(3, "Event", "Drinks with Philippa at the Crown and Anchor."),
        ))
        val texts = lines.map { it.text }
        val known = scope.flatMap { it.aliases } + Redactor.nameParts(scope.flatMap { it.aliases })
        val unknown = ReflectOutline.unknownNames(texts, known)
        val all = scope + unknown.mapIndexed { i, n -> ScopeEntity(-3000L - i, "name", n, listOf(n)) }
        val sealed = CloudPayload.seal(texts.joinToString("\n"), all, ConsentLevel.STRUCTURE)
        assertTrue(sealed is CloudPayload.Outcome.Sealed)
        val text = (sealed as CloudPayload.Outcome.Sealed).payload.text
        listOf("Philippa", "Sainsbury", "Crown").forEach { assertFalse("$it in: $text", text.contains(it, ignoreCase = true)) }
        assertTrue(text, text.contains("[PERSON_1]") && text.contains("[ORG_1]") && text.contains("[NAME_"))
    }

    @Test fun aHyphenatedNameIsHiddenWhole() {
        val names = ReflectOutline.unknownNames(listOf("Met Jean-Luc at the gallery."), emptyList())
        val sc = names.mapIndexed { i, n -> ScopeEntity(-3000L - i, "name", n, listOf(n)) }
        val text = Redactor.redact("Met Jean-Luc at the gallery.", sc).text
        assertFalse(text, text.contains("Jean") || text.contains("Luc"))
    }

    // R26.5: the outline carries what the graph knows, not just a list of facts.
    @Test fun linesAreMarkedWithWhatTheGraphKnows() {
        val lines = ReflectOutline.lines(listOf(
            item(1, "Commitment", "Promise to repay Oskar £15."), item(2, "Event", "Repaid Oskar £15."),
            item(3, "Commitment", "Promise to email the landlord."),
            item(4, "Decision", "Decided to stay in the flat."), item(5, "Decision", "Decided to move out after all."),
            item(6, "Decision", "Decided to cycle to work."), item(7, "Event", "Sold the car."),
        ))
        val earlier = mapOf(9L to item(9, "Decision", "Planned to quit the choir.", week = "2026-W40"))
        val notes = ReflectOutline.annotations(lines, listOf(
            ReflectOutline.Link(2, 1, "fulfils"), ReflectOutline.Link(5, 4, "supersedes"), ReflectOutline.Link(6, 7, "led_to"),
            ReflectOutline.Link(7, 9, "because")), earlier)
        assertEquals("kept: f2", notes[1L]); assertEquals("keeps f1", notes[2L]); assertEquals("still open", notes[3L])
        assertEquals("later replaced by f5", notes[4L]); assertEquals("replaces f4", notes[5L])
        assertEquals("led to f7", notes[6L]); assertEquals("because: Planned to quit the choir", notes[7L])
    }

    @Test fun relationshipsReadAsSentences() {
        assertEquals("Ruth is your grandmother", ReflectOutline.relationLine(ReflectOutline.Rel("Ruth", "family_of", "grandmother", "you", false, true)))
        assertEquals("Ines is Joao's cousin", ReflectOutline.relationLine(ReflectOutline.Rel("Ines", "family_of", "cousin", "Joao", false, false)))
        assertEquals("You are Petra's colleague", ReflectOutline.relationLine(ReflectOutline.Rel("you", "colleague_of", null, "Petra", true, false)))
        assertEquals("You live in Leeds", ReflectOutline.relationLine(ReflectOutline.Rel("you", "lives_in", null, "Leeds", true, false)))
    }

    @Test fun aLongWindowIsCutFromTheLeastTellingLines() {
        val many = (1..40).map { item(it.toLong(), if (it % 2 == 0) "Purchase" else "Decision", "Line number $it with some words to take up space £$it.00.") }
        val (kept, left) = ReflectOutline.fit(ReflectOutline.lines(many), 1_200)
        assertTrue(left > 0)
        assertTrue(kept.sumOf { it.text.length + 28 } <= 1_200)
        assertTrue("decisions are kept before purchases", kept.count { it.type == "Decision" } > kept.count { it.type == "Purchase" })
    }

    @Test fun theOutlineHasPeopleThenWeeks() {
        val lines = ReflectOutline.lines(listOf(item(1, "Event", "Climbed with Theo.", ents = listOf("Theo")), item(2, "Commitment", "Promise to call Nadia.", week = "2026-W45")))
        val text = ReflectOutline.render(listOf(ReflectOutline.Person("Theo", 1, 1)), listOf(ReflectOutline.Rel("Theo", "friend_of", null, "you", false, true)),
            lines, ReflectOutline.annotations(lines, emptyList(), emptyMap()), 4, 3)
        assertEquals("""People, and how often they come up:
- Theo: in 1 of 4 weeks, 1 fact
How they relate:
- Theo is your friend

Week 2026-W44
- f1 Event: Climbed with Theo.
Week 2026-W45
- f2 Commitment: Promise to call Nadia. (still open)
(3 smaller facts left out to keep this short)""", text)
    }

    @Test fun emptyFactsFromTheExtractorAreNotSent() {
        val lines = ReflectOutline.lines(listOf(item(1, "Event", "No specific event mentioned."), item(2, "Observation", "Writer does not know something."),
            item(3, "Event", "Went to the market.")))
        assertEquals(listOf(3L), lines.map { it.id })
    }
}
