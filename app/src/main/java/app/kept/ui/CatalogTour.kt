package app.kept.ui

import android.content.Context
import app.kept.AppGraph
import app.kept.genui.Dataset
import app.kept.genui.GenCatalog
import app.kept.genui.GenUiEngine
import app.kept.genui.Gatherer
import app.kept.genui.Part
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Debug builds only: every component in Kept's A2UI catalogue, one message each, in the Ask conversation, filled
 * from the notes on this phone, so the whole catalogue can be looked over in place. Each message is labelled with
 * its component and the question its data came from. The tour's messages are never saved, so they are gone when
 * Kept restarts. Started with `adb shell am start -n app.kept/.MainActivity --es screen ask --ez catalog_tour true`.
 */
object CatalogTour {
    /** One stop: the component, and a question whose gathered data has a record it can show. */
    private data class Stop(val component: String, val ask: String, val prefer: String? = null)

    private val stops = listOf(
        Stop("PersonCard", "Who is Priya?", "d.person"),
        Stop("PersonHeader", "Who is Priya?", "d.person"),
        Stop("RelationChips", "Who is Priya?"),
        Stop("StatTiles", "How much did I spend this month?", "d.money.stats"),
        Stop("FactList", "Who is Priya?", "d.person.recentRows"),
        Stop("QuoteCard", "Who is Priya?"),
        Stop("BarChart", "How much did I spend this month?", "d.money.byWeek"),
        Stop("PathView", "How is Priya connected to Daniel?", "d.path"),
        Stop("PeopleTable", "Who are the people in my notes?"),
        Stop("Timeline", "What happened last week?", "d.timeline"),
        Stop("PromiseList", "What do I need to do this week?"),
        Stop("DecisionCard", "DECISION"),
        Stop("MoneySummary", "How much did I spend this month?"),
        Stop("PurchaseList", "How much did I spend this month?"),
        Stop("ReminderForm", "Remind me to call Priya tomorrow at 6pm"),
        Stop("EventForm", "Plan dinner with Priya on Friday at Bincho"),
        Stop("NoteForm", "Make a note that the spare key is with Tom"),
        Stop("ExpenseForm", "I spent £12 on lunch today"),
    )

    suspend fun run(graph: AppGraph, context: Context) {
        val today = LocalDate.now()
        add("Catalogue tour: ${stops.size + 3 + HEALTH.size + 3} components", "Each message below is one component from Kept's A2UI catalogue, " +
            "filled from your notes. These messages aren't saved: they're gone when Kept restarts.")
        // Column is the root of every screen below; Heading is a part with a title and no data.
        add("Column + Heading", screen = GenUiEngine.compile(listOf(Part("h", "Heading", null, "This is a Heading")), Dataset(kotlinx.serialization.json.buildJsonObject {})))
        // DailyBrief is Home's list of suggestions, built the same way Home builds it.
        val brief = runCatching { app.kept.genui.Brief(graph, context).messages(today) }.getOrDefault(emptyList())
        if (brief.isNotEmpty()) add("DailyBrief", "Home's suggestions", screen = brief) else add("DailyBrief", "Not shown: Home has nothing to suggest today.")

        for (s in stops) {
            val question = if (s.ask == "DECISION") decisionQuestion(graph) ?: "Why did I decide that?" else s.ask
            val shown = runCatching {
                val q = graph.ask.parse(question, today)
                val (d, _) = Gatherer(graph).gather(q)
                val accepts = GenCatalog.byName[s.component]?.accepts.orEmpty()
                val path = s.prefer?.takeIf { p -> d.kindAt(p) in accepts } ?: d.records().firstOrNull { it.second in accepts }?.first
                path?.let { GenUiEngine.compile(listOf(Part("p0", s.component, it, null)), d) }
            }.getOrNull()
            if (shown != null) add(s.component, "Data from: \"$question\"", screen = shown, form = GenCatalog.byName[s.component]?.form == true)
            else add(s.component, "Not shown: nothing on this phone for \"$question\".")
        }
        health(graph, today)
        val labs = runCatching { graph.labs.all() }.getOrDefault(emptyList())
        val labNote = "Data from your lab reports in Documents. Laid out on this phone only."
        app.kept.genui.LabScreen.reportMessages(labs)?.let { add("LabReport", labNote, screen = it) } ?: add("LabReport", "Not shown: no lab report on this phone.")
        labs.lastOrNull()?.results?.firstOrNull { it.status != app.kept.extract.LabParser.Status.IN_RANGE }?.let { r ->
            app.kept.genui.LabScreen.testMessages(labs, r.key)?.let { add("LabTest", labNote, screen = it) }
        } ?: add("LabTest", "Not shown: no lab report on this phone.")
        val meds = runCatching { graph.medicines.current() }.getOrDefault(emptyList())
        app.kept.genui.MedScreen.messages(meds)?.let { add("MedicineList", "Data from your prescriptions in Documents. Laid out on this phone only.", screen = it) }
            ?: add("MedicineList", "Not shown: no prescription on this phone.")
    }

    /** Health components: laid out on the phone from the log, as Ask does for a health question. Meals from the last day with any. */
    private val HEALTH = listOf("HealthToday", "MealList", "Macros", "HealthWeek", "WeightTrend")

    private suspend fun health(graph: AppGraph, today: LocalDate) {
        val mealDay = app.kept.genui.HealthScreen.lastDayWithMeals(graph, today) ?: today
        for (c in HEALTH) {
            val day = if (c == "MealList" || c == "Macros" || c == "HealthToday") mealDay else today
            val msgs = runCatching { app.kept.genui.HealthScreen.messages(graph, c, day, today) }.getOrNull()
            val when_ = when (day) { today -> "today"; today.minusDays(1) -> "yesterday"; else -> day.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.UK)) }
            if (msgs != null) add(c, "Data from your health log, $when_. Laid out on this phone only.", screen = msgs)
            else add(c, "Not shown: couldn't read the health log.")
        }
    }

    /** A "why" question about a decision in your notes, so DecisionCard has something to show. */
    private suspend fun decisionQuestion(graph: AppGraph): String? = withContext(Dispatchers.IO) {
        graph.db.retrieval().factsOfType("Decision", 20).firstOrNull()?.let { "Why did I decide: ${app.kept.extract.FactText.display(it.summary)}?" }
    }

    private suspend fun add(label: String, note: String? = null, screen: List<String>? = null, form: Boolean = false) = withContext(Dispatchers.Main) {
        Conversation.turns += Turn(label).apply {
            busy = false; tour = true
            pastReply = note
            pastFoot = if (screen != null) "Catalogue tour" else null
            screen?.let { this.screen = GenUiEngine.Screen(it, if (form) listOf(Part("p0", label, "d.draft", null)) else emptyList(), "tour", 0L, false, emptyList(), "") }
        }
    }
}
