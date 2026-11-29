package app.kept.memory

import app.kept.core.ai.AiFailure
import app.kept.core.data.Note
import app.kept.core.privacy.HealthWords
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryIngestRulesTest {
    @Test fun healthNotesStayOnThePhone() {
        assertTrue(HealthWords.matches("I am allergic to penicillin."))
        assertTrue(HealthWords.matches("Took 500 mg of levetiracetam after the seizure"))
        assertTrue(HealthWords.matches("Dr. Okafor at Riverside Clinic is my doctor."))
        assertTrue(HealthWords.matches("Repeat slip", docType = "prescription"))
        assertTrue(HealthWords.matches("Fernhill letter about results", docType = "medical"))
    }

    @Test fun ordinaryNotesAreNotHealth() {
        assertFalse(HealthWords.matches("My sister Anna lives in Hove and works at Halcyon Design."))
        assertFalse(HealthWords.matches("Changed my mind about the Kemp Town flat. Priya and I are taking it together."))
        assertFalse(HealthWords.matches("Kettle, 24.99", docType = "receipt"))
    }

    @Test fun sessionsMapToNotesAndBack() {
        assertEquals("note-42", MemoryIngest.sessionOf(42))
        assertEquals(42L, MemoryIngest.noteOf("note-42"))
        assertNull(MemoryIngest.noteOf("chat"))
        assertNull(MemoryIngest.noteOf("note-x"))
    }

    @Test fun rateLimitsWaitMinutesAndGrow() {
        assertEquals(120_000L, MemoryIngest.backoff(AiFailure.BUSY, 1))
        assertEquals(240_000L, MemoryIngest.backoff(AiFailure.QUOTA, 2))
        assertEquals(15 * 60_000L, MemoryIngest.backoff(AiFailure.BUSY, 6))
        assertEquals(5_000L, MemoryIngest.backoff(AiFailure.BACKGROUND_BLOCKED, 3))
        assertEquals(60_000L, MemoryIngest.backoff(AiFailure.OTHER, 2))
    }

    @Test fun aNoteDatedTheDayItWasMadeKeepsItsMoment() {
        val zone = ZoneId.of("Europe/London")
        val made = ZonedDateTime.of(2026, 11, 28, 16, 40, 0, 0, zone)
        val note = Note(createdAt = made.toInstant().toEpochMilli(), noteDate = "2026-11-28", kind = Note.Kind.TEXT, text = "x")
        assertEquals(made.toOffsetDateTime(), MemoryIngest.writtenAt(note, zone))
    }

    @Test fun aBackdatedNoteIsNoonOfItsDate() {
        val zone = ZoneId.of("Europe/London")
        val made = ZonedDateTime.of(2026, 11, 28, 16, 40, 0, 0, zone)
        val note = Note(createdAt = made.toInstant().toEpochMilli(), noteDate = "2026-03-02", kind = Note.Kind.TEXT, text = "x")
        assertEquals(ZonedDateTime.of(2026, 3, 2, 12, 0, 0, 0, zone).toOffsetDateTime(), MemoryIngest.writtenAt(note, zone))
    }
}
