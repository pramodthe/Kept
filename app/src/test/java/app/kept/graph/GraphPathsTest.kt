package app.kept.graph

import app.kept.graph.GraphPaths.Link
import app.kept.graph.GraphPaths.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphPathsTest {
    // 1 You, 2 Priya, 3 Halcyon, 4 Tom, 5 Leeds; fact 10 involves Tom and Leeds; fact 11 involves You and Tom.
    private val relations = listOf(Link(1, 2, "friend_of"), Link(2, 3, "WORKS_AT"))
    private val inFacts = listOf(10L to 4L, 10L to 5L, 11L to 1L, 11L to 4L)

    @Test fun aDirectRelationshipIsOneStep() {
        assertEquals(listOf(Step.Entity(1, null), Step.Entity(2, "friend_of")), GraphPaths.shortest(1, 2, relations, inFacts))
    }

    @Test fun relationshipsChainAndDirectionIsIgnored() {
        assertEquals(listOf(Step.Entity(3, null), Step.Entity(2, "works_at"), Step.Entity(1, "friend_of")), GraphPaths.shortest(3, 1, relations, inFacts))
    }

    @Test fun aSharedFactConnectsTwoEntities() {
        assertEquals(listOf(Step.Entity(1, null), Step.Fact(11), Step.Entity(4, null), Step.Fact(10), Step.Entity(5, null)),
            GraphPaths.shortest(1, 5, relations, inFacts))
    }

    @Test fun aRelationshipBeatsASharedFact() {
        val both = relations + Link(1, 4, "works_with")
        assertEquals(listOf(Step.Entity(1, null), Step.Entity(4, "works_with")), GraphPaths.shortest(1, 4, both, inFacts))
    }

    @Test fun nothingWhenThereIsNoPathOrItIsTooLong() {
        assertTrue(GraphPaths.shortest(1, 1, relations, inFacts).isEmpty())
        assertTrue(GraphPaths.shortest(1, 99, relations, inFacts).isEmpty())
        assertTrue(GraphPaths.shortest(3, 5, relations, inFacts, maxLinks = 3).isEmpty())
        // Six links: Halcyon - Priya - You - fact - Tom - fact - Leeds, so seven steps.
        assertEquals(7, GraphPaths.shortest(3, 5, relations, inFacts, maxLinks = 6).size)
        assertTrue(GraphPaths.shortest(3, 5, relations, inFacts, maxLinks = 5).isEmpty())
    }
}
