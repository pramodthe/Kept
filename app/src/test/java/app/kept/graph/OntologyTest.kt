package app.kept.graph

import app.kept.ai.Prompts
import app.kept.extract.Validator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OntologyTest {
    @Test fun promptVocabularyMatchesOntology() {
        // The extraction prompt is versioned text (changing it re-runs Nano over every note), so a test keeps it in step.
        val prompt = Prompts.extract("2026-01-01", "x")
        Ontology.PREDICATES.forEach { assertTrue("prompt is missing predicate $it", prompt.contains(it)) }
        val listed = Regex("\\b[a-z]+(?:_[a-z]+)*_(?:of|at|in)\\b|\\bmanages\\b|\\bowns\\b").findAll(prompt).map { it.value }.toSet()
        assertTrue("prompt lists predicates the ontology lacks: ${listed - Ontology.PREDICATES}", (listed - Ontology.PREDICATES).isEmpty())
    }

    @Test fun domainAndRange() {
        assertFalse(Ontology.allows("friend_of", "org", "person"))        // Halcyon cannot be a friend
        assertTrue(Ontology.allows("works_at", "person", "org"))
        assertFalse(Ontology.allows("works_at", "person", "person"))
        assertTrue(Ontology.allows("client_of", "org", "person"))
        assertTrue(Ontology.allows("lives_in", "person", null))           // unknown type is not held against it
    }

    @Test fun rangeEntailmentTypesUnknownEndpoints() {
        assertEquals(Ontology.Cls.ORGANIZATION, Ontology.inferClass("works_at", asSubject = false))
        assertEquals(Ontology.Cls.PERSON, Ontology.inferClass("client_of", asSubject = false))
        assertEquals(Ontology.Cls.PLACE, Ontology.inferClass("lives_in", asSubject = false))
    }

    @Test fun ddlHasTypedTablesWithDomainRangePairs() {
        val ddl = Ontology.ddl()
        assertTrue(ddl.any { it.startsWith("CREATE NODE TABLE IF NOT EXISTS Person(") })
        val worksAt = ddl.single { it.contains(" WORKS_AT(") }
        assertTrue(worksAt.contains("FROM Person TO Organization"))
        assertFalse(worksAt.contains("FROM Organization"))
        assertEquals(Ontology.relations.size, ddl.count { it.startsWith("CREATE REL TABLE") && it.contains("qualifier STRING") })
    }

    @Test fun synonymsAndInversesComeFromOntology() {
        assertEquals(Triple("manages", null, true), Validator.normalizePredicate("reports_to", null))
        assertEquals(Triple("family_of", "mother", false), Validator.normalizePredicate("mum_of", null))
        assertEquals("works_at", Validator.normalizePredicate("employed_by", null)?.first)
    }
}
