package app.kept.genui

import app.kept.health.HealthRequest
import app.kept.health.HealthRequest.Period
import app.kept.health.HealthRequest.What
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Health screens are picked on the phone and never offered to the cloud writer. */
class HealthScreenTest {
    @Test fun eachQuestionGetsItsCard() {
        assertEquals("HealthToday", HealthScreen.componentFor(HealthRequest.Query(What.CALORIES, Period.TODAY)))
        assertEquals("MealList", HealthScreen.componentFor(HealthRequest.Query(What.MEALS, Period.YESTERDAY)))
        assertEquals("Macros", HealthScreen.componentFor(HealthRequest.Query(What.PROTEIN, Period.TODAY)))
        assertEquals("HealthWeek", HealthScreen.componentFor(HealthRequest.Query(What.CALORIES, Period.WEEK)))
        assertEquals("WeightTrend", HealthScreen.componentFor(HealthRequest.Query(What.WEIGHT, Period.WEEK)))
        assertEquals("WeightTrend", HealthScreen.componentFor(HealthRequest.LogWeight(72.4)))
        assertNull(HealthScreen.componentFor(HealthRequest.Ask("Is pasta ok before a run?")))
    }

    @Test fun theCloudWriterNeverSeesHealthComponents() {
        val menu = GenCatalog.menu()
        listOf("HealthToday", "MealList", "Macros", "HealthWeek", "WeightTrend").forEach { assertFalse(it, it in menu) }
    }
}
