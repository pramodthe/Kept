package app.kept.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FactTextTest {
    @Test fun theWriterIsYou() {
        assertEquals("Split a £300 deposit between you and Theo.", FactText.clean("Split a £300 deposit between the writer and Theo."))
        assertEquals("You do not know the answer.", FactText.clean("Writer does not know the answer."))
        assertEquals("Your bike was stolen.", FactText.clean("The writer's bike was stolen."))
        assertEquals("Lent you £20.", FactText.clean("Lent the user £20."))
        assertEquals("Ghostwriter booked.", FactText.clean("Ghostwriter booked."))
    }

    @Test fun emptyFactsAreNotShown() {
        assertTrue(FactText.isEmpty("No specific event mentioned."))
        assertTrue(FactText.isEmpty("Writer does not know something."))
        assertFalse(FactText.isEmpty("Went swimming."))
    }

    @Test fun aQuoteThatRepeatsTheSummaryIsSkipped() {
        assertTrue(FactText.quoteAddsNothing("Paid Theo back £40 for concert tickets.", "Paid Theo back the £40 for the concert tickets. Finally."))
        assertFalse(FactText.quoteAddsNothing("Decided to take the flat.", "living with my best friend beats living alone anyway"))
    }
}
