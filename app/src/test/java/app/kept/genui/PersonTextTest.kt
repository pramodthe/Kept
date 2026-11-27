package app.kept.genui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PersonTextTest {
    private val today = LocalDate.of(2026, 11, 27)

    @Test fun theDiscSkipsTitles() {
        assertEquals("O", PersonText.initial("Dr. Okafor"))
        assertEquals("P", PersonText.initial("Priya"))
        assertEquals("R", PersonText.initial("Auntie Rosa"))
        assertEquals("D", PersonText.initial("Dr"))
    }

    @Test fun theLineSaysNotesNotFriendship() {
        assertEquals("In 3 of your notes since August", PersonText.line(3, LocalDate.of(2026, 8, 21), today))
        assertEquals("In 12 of your notes since Mar 2025", PersonText.line(12, LocalDate.of(2025, 3, 2), today))
        assertEquals("In one of your notes, 18 Nov", PersonText.line(1, LocalDate.of(2026, 11, 18), today))
        assertNull(PersonText.line(0, null, today))
    }

    @Test fun memoriesDropTheirOwnNameAndEmptyEndings() {
        assertEquals("Neurologist appointment", PersonText.tidy("Neurologist appointment with Dr. Okafor occurred", "Dr. Okafor"))
        assertEquals("Appointment with Dr. Okafor's clinic", PersonText.tidy("Appointment with Dr. Okafor's clinic", "Dr. Okafor"))
        assertEquals("Lunch at Bincho, then a walk", PersonText.tidy("Lunch with Tom at Bincho, then a walk", "Tom"))
        assertEquals("Dinner", PersonText.tidy("dinner with Tom", "Tom"))
    }
}
