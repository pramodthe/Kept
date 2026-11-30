package app.kept.genui

import android.content.Context
import app.kept.AppGraph
import app.kept.chat.Conversation
import app.kept.chat.Turn
import app.kept.genui.Dataset
import app.kept.genui.GenUiEngine
import app.kept.genui.Part
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Debug builds only: every component in Kept's A2UI catalogue, one message each, in the Ask conversation, filled
 * from the notes on this phone, so the whole catalogue can be looked over in place. Each message is labelled with
 * its component and the question its data came from. The tour's messages are never saved, so they are gone when
 * Kept restarts. Started with `adb shell am start -n app.kept/.MainActivity --es screen ask --ez catalog_tour true`.
 */
object CatalogTour {
    suspend fun run(graph: AppGraph, context: Context) {
        val today = LocalDate.now()
        add("Catalogue tour: ${4 + HEALTH.size + 3} components", "Each message below is one component from Kept's A2UI catalogue, " +
            "filled from your notes. These messages aren't saved: they're gone when Kept restarts.")
        // Column is the root of every screen below; Heading is a part with a title and no data.
        add("Column + Heading", screen = GenUiEngine.compile(listOf(Part("h", "Heading", null, "This is a Heading")), Dataset(kotlinx.serialization.json.buildJsonObject {})))
        // DailyBrief is Home's list of suggestions, built the same way Home builds it.
        val brief = runCatching { app.kept.genui.Brief(graph, context).messages(today) }.getOrDefault(emptyList())
        if (brief.isNotEmpty()) add("DailyBrief", "Home's suggestions", screen = brief) else add("DailyBrief", "Not shown: Home has nothing to suggest today.")

        // PersonCard is "Who is …?" for the first person memory knows something about.
        val person = runCatching { graph.noteMemory.people().firstNotNullOfOrNull { graph.noteMemory.whoIs(it) } }.getOrNull()
        if (person != null) add("PersonCard", "Who is ${person.name}? From your memory, on this phone.", screen = app.kept.genui.PersonSurface.messages(person))
        else add("PersonCard", "Not shown: memory doesn't know anyone yet.")

        health(graph, today)
        val labs = runCatching { graph.labs.all() }.getOrDefault(emptyList())
        val labNote = "Data from your lab reports in Documents. Laid out on this phone only."
        app.kept.genui.LabSurface.reportMessages(labs)?.let { add("LabReport", labNote, screen = it) } ?: add("LabReport", "Not shown: no lab report on this phone.")
        labs.lastOrNull()?.results?.firstOrNull { it.status != app.kept.health.LabParser.Status.IN_RANGE }?.let { r ->
            app.kept.genui.LabSurface.testMessages(labs, r.key)?.let { add("LabTest", labNote, screen = it) }
        } ?: add("LabTest", "Not shown: no lab report on this phone.")
        val meds = runCatching { graph.medicines.current() }.getOrDefault(emptyList())
        app.kept.genui.MedSurface.messages(meds)?.let { add("MedicineList", "Data from your prescriptions in Documents. Laid out on this phone only.", screen = it) }
            ?: add("MedicineList", "Not shown: no prescription on this phone.")
    }

    /** Health components: laid out on the phone from the log, as Ask does for a health question. Meals from the last day with any. */
    private val HEALTH = listOf("HealthToday", "MealList", "Macros", "HealthWeek", "WeightTrend")

    private suspend fun health(graph: AppGraph, today: LocalDate) {
        val mealDay = app.kept.genui.HealthSurface.lastDayWithMeals(graph, today) ?: today
        for (c in HEALTH) {
            val day = if (c == "MealList" || c == "Macros" || c == "HealthToday") mealDay else today
            val msgs = runCatching { app.kept.genui.HealthSurface.messages(graph, c, day, today) }.getOrNull()
            val when_ = when (day) { today -> "today"; today.minusDays(1) -> "yesterday"; else -> day.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.UK)) }
            if (msgs != null) add(c, "Data from your health log, $when_. Laid out on this phone only.", screen = msgs)
            else add(c, "Not shown: couldn't read the health log.")
        }
    }

    private suspend fun add(label: String, note: String? = null, screen: List<String>? = null) = withContext(Dispatchers.Main) {
        Conversation.turns += Turn(label).apply {
            busy = false; tour = true
            pastReply = note
            pastFoot = if (screen != null) "Catalogue tour" else null
            screen?.let { this.screen = GenUiEngine.Screen(it) }
        }
    }
}
