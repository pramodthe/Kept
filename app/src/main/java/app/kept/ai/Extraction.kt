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

@Serializable
@Generable(description = "A structured reading of the user's question about their own diary")
data class ParsedQuery(
    @Guide(description = "Names of people, places, organizations or things in the question, exactly as written")
    val entities: List<String> = emptyList(),
    @Guide(description = "Start of the time range the question asks about, as YYYY-MM-DD, or null if none")
    val timeStart: String? = null,
    @Guide(description = "End of the time range the question asks about, as YYYY-MM-DD, or null if none")
    val timeEnd: String? = null,
    @Guide(description = "One of: recall_fact, recall_decision, people, commitments, money, period_summary")
    val intent: String = "recall_fact",
    @Guide(description = "2 to 6 important search words from the question, lowercase")
    val keywords: List<String> = emptyList(),
) {
    companion object
}

@Serializable
@Generable(description = "Patterns noticed across weeks of the user's redacted memory outline")
data class Reflection(
    @Guide(description = "2 to 5 observations, each supported by fact ids from the outline")
    val claims: List<Claim> = emptyList(),
) {
    companion object
}

@Serializable
@Generable(description = "One observation about the user's life")
data class Claim(
    @Guide(description = "One or two sentences addressed to the user as 'you'. Keep tokens like [PERSON_1] unchanged.")
    val text: String,
    @Guide(description = "Ids of the facts that support this observation, exactly as written in the outline, e.g. f12")
    val factRefs: List<String> = emptyList(),
) {
    companion object
}
