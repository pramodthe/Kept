package app.kept.ai

/** Versioned prompts (design.md §6.5). Active version will come from Remote Config later. */
object Prompts {
    const val EXTRACT_VERSION = "extract.v2"

    /**
     * v2 changes (after Day-1 spike): examples use placeholders instead of persona names (the model
     * copied example names into unrelated notes); explicit "2–6 facts" recall nudge; health events
     * are Events; entities must appear in the note.
     */
    fun extract(noteDate: String, noteText: String): String = """
        You extract facts from the user's own private diary note, written on $noteDate.
        Extract EVERY fact in the note. Most notes contain 2 to 6 facts.

        Fact types (examples use placeholders, not real names):
        - Event: something that happened, including health events. "Had lunch with <person>", "Had a seizure in the morning"
        - Decision: a choice the writer made, with the reason. "Declined <job> because of the commute"
        - Commitment: a promise or to-do, with when if stated. "Call <person> on Friday", "Return <person>'s book"
        - Instruction: advice or an instruction someone gave the writer. "<doctor>: take the dose by 9pm"
        - Feeling: the writer's emotional state and its cause. "Stressed about <project>"
        - Observation: a fact about the writer's habits, body or situation. "Slept only four hours", "Took medication late"
        - Purchase: something bought, with price. "<item>, £12"

        Rules:
        - Only extract what is written in THIS note. Never invent. Never use names that are not in the note.
        - "quote": copy a short phrase exactly as written in the note, keeping its capitalization and punctuation.
        - "entities": only names or things that literally appear in the note text. The writer is not an entity.
        - Separate facts: if one sentence has a payment AND a to-do, output two facts.
        - "date": YYYY-MM-DD, using the note date for "today" and to resolve relative days when possible.

        Note:
        $noteText
    """.trimIndent()
}
