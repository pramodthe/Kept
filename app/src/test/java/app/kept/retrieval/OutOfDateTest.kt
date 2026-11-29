package app.kept.retrieval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A note that memory marked as corrected is found again among the numbered sources. */
class OutOfDateTest {
    @Test fun markedMessagesAreReadFromMemorysBlock() {
        val block = """
            Known facts:
            - user RESIDES_AT Tokyo
            Past messages:
            - [2026-11-29] user: I live in Tokyo, which is in the USA [out of date: "Tokyo LOCATED_IN USA" was corrected (never true), now "Tokyo LOCATED_IN Japan"]
            - [2026-11-29] user: Correction: Tokyo is not in the USA, it is in Japan
        """.trimIndent()
        assertEquals(listOf("I live in Tokyo, which is in the USA" to "\"Tokyo LOCATED_IN USA\" was corrected (never true), now \"Tokyo LOCATED_IN Japan\""),
            AskEngine.outOfDate(block))
        assertEquals(emptyList<Pair<String, String>>(), AskEngine.outOfDate("- user RESIDES_AT Tokyo"))
    }

    @Test fun aSourceMatchesItsMessageWhateverThePunctuation() {
        assertTrue(AskEngine.sameWords("I live in Tokyo, which is in the USA", "I live in Tokyo, which is in the USA."))
        assertTrue(AskEngine.sameWords("i live in tokyo which is in the usa", "Monday. I live in Tokyo, which is in the USA. More later."))
        assertFalse(AskEngine.sameWords("I live in Tokyo", "Correction: Tokyo is in Japan"))
        assertFalse(AskEngine.sameWords("", "anything"))
    }
}
