package app.kept.ai

import com.google.firebase.ai.annotations.Generable
import com.google.firebase.ai.annotations.Guide
import kotlinx.serialization.Serializable

/**
 * On-device extraction schema (design.md §6.4). On-device structured output requires
 * @Generable data classes; KSP generates `Extraction.firebaseAISchema()`.
 */
@Serializable
@Generable(description = "People, things and facts extracted from one personal diary note")
data class Extraction(
    @Guide(description = "Every person, project, organization, place, health item, resource or topic mentioned")
    val entities: List<XEntity> = emptyList(),
    @Guide(description = "Facts stated in the note. Only include facts that are explicitly written.")
    val facts: List<XFact> = emptyList(),
) {
    companion object
}

@Serializable
@Generable(description = "An entity mentioned in the note")
data class XEntity(
    @Guide(description = "Name exactly as written in the note, e.g. 'Priya', 'Mum', 'Halcyon'")
    val name: String,
    @Guide(description = "One of: Person, Project, Organization, Place, HealthItem, Resource, Topic")
    val type: String,
    @Guide(description = "Relationship to the writer if stated, e.g. 'mother', 'friend', 'manager', 'doctor'")
    val relationship: String? = null,
) {
    companion object
}

@Serializable
@Generable(description = "One fact from the note, backed by an exact quote")
data class XFact(
    @Guide(description = "One of: Event, Decision, Commitment, Instruction, Feeling, Observation, Purchase")
    val type: String,
    @Guide(description = "Short neutral summary, at most 20 words")
    val summary: String,
    @Guide(description = "Names of entities involved, exactly as written in the note")
    val entities: List<String> = emptyList(),
    @Guide(description = "A short phrase copied EXACTLY, character for character, from the note that supports this fact")
    val quote: String,
    @Guide(description = "Date of the fact as YYYY-MM-DD if stated or inferable from the note date, else null")
    val date: String? = null,
    @Guide(description = "For a Commitment: when it is due, as written (e.g. 'Thursday', 'Sunday night'), else null")
    val due: String? = null,
    @Guide(description = "For a Decision: the reason given, else null")
    val reason: String? = null,
    @Guide(description = "high, medium or low")
    val confidence: String = "medium",
) {
    companion object
}
