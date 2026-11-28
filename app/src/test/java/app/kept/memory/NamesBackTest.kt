package app.kept.memory

import org.junit.Assert.assertEquals
import org.junit.Test

class NamesBackTest {
    private val tokens = mapOf("[PERSON_1]" to "Anna", "[PLACE_12]" to "Hotel Granvia")

    @Test fun bracketedTokens() {
        assertEquals("Anna recommended Hotel Granvia.", KeptChatModel.namesBack("[PERSON_1] recommended [PLACE_12].", tokens))
    }

    @Test fun tokensTheModelWroteWithoutBrackets() {
        assertEquals("""{"source": "Anna", "target": "Hotel Granvia"}""",
            KeptChatModel.namesBack("""{"source": "PERSON_1", "target": "PLACE_12"}""", tokens))
    }

    @Test fun unknownTokensAndRelationTypesAreLeftAlone() {
        assertEquals("""{"type": "SIBLING_OF", "x": "[ORG_3]", "y": "PERSON_10"}""",
            KeptChatModel.namesBack("""{"type": "SIBLING_OF", "x": "[ORG_3]", "y": "PERSON_10"}""", tokens))
    }
}
