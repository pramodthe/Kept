package app.kept.health

import android.os.SystemClock
import app.kept.core.ai.AiClient
import app.kept.core.ai.AiResult
import app.kept.core.ai.Source
import app.kept.core.ai.fillPrompt
import app.kept.core.privacy.CloudPayload
import com.google.firebase.ai.annotations.Generable
import com.google.firebase.ai.annotations.Guide
import kotlinx.serialization.Serializable

// What the health agent sends to Gemini: meals (a photo or words) and free-form questions over the user's own log.

/** The health agent's prompts, versioned. */
object HealthPrompts {
    const val FOOD_VERSION = "food.v1"

    /** A meal photo. The same prompt is used in the cloud and, as a fallback, by Gemini Nano on the phone. */
    fun food(hint: String?): String = fillPrompt("""
        This is a photo of a meal or snack the user is about to eat. Identify each food and drink, estimate the portion
        from what is visible (plate size, slices, utensils) and estimate its nutrition from standard food composition data.
        Include oil, butter, sauces and dressings you can see. If something is partly hidden, estimate conservatively and
        widen the kcal range. If it is not food, set isFood to false.
        {{hint}}
    """, "hint" to (hint?.takeIf { it.isNotBlank() }?.let { "The user says: $it" } ?: ""))

    /** A meal described in words ("two eggs and toast") instead of a photo. */
    fun foodText(description: String): String = fillPrompt("""
        The user ate this. Estimate each item's typical portion (use the amounts they give, if any) and its nutrition
        from standard food composition data.

        Meal: {{meal}}
    """, "meal" to description)

    const val HEALTH_VERSION = "health.v4"

    /** The health agent's free-form answers: Gemini Nano on the phone, over the user's own health log (computed in code). */
    fun healthChat(question: String, context: String, today: String, history: String): String = fillPrompt("""
        You are Kept, a friendly assistant on the user's phone. Today is {{today}}. Below is the user's own health log,
        kept privately on this phone. Use only these numbers when talking about what they ate, burned, walked or weigh;
        never invent meals or numbers. Answer the question in your first sentence: no greeting, and don't restate the
        date. Bring in today's numbers only when the question is about them (what they've eaten, what's left of the
        target, their steps). If the log doesn't have what's needed, say so and suggest logging it.
        You may suggest everyday ideas (meals, snacks, walks) that fit their goal and what's left today, with rough kcal.
        If the log ends with what the user told Kept about themselves (an allergy, a diet, a dislike), respect it: never
        suggest food that goes against it, and when they ask what to avoid, start with it.
        No medical advice: no diagnoses, no medication advice, no extreme diets; suggest a doctor for medical questions.
        Be warm and brief: at most 120 words, plain sentences, no headings.

        HEALTH LOG
        {{context}}

        {{history}}
        User: {{question}}
        Kept:
    """, "question" to question, "context" to context, "today" to today, "history" to history)
}

/** A meal photo (or a typed meal), analysed by Gemini: what's on the plate and its nutrition (task 54). */
@Serializable
@Generable(description = "The food in a photo of a meal, with estimated nutrition")
data class FoodAnalysis(
    @Guide(description = "true if the photo shows food or drink someone is about to eat; false otherwise")
    val isFood: Boolean = true,
    @Guide(description = "A short name for the meal, e.g. 'Pepperoni pizza, 2 slices' or 'Porridge with banana'")
    val dish: String = "",
    @Guide(description = "Each food or drink visible, with its estimated portion and nutrition")
    val items: List<FoodItem> = emptyList(),
    @Guide(description = "Total energy in kcal for everything in the photo")
    val kcal: Int = 0,
    @Guide(description = "A realistic lower bound for the total kcal, allowing for hidden oil, sauces and portion size")
    val kcalLow: Int = 0,
    @Guide(description = "A realistic upper bound for the total kcal")
    val kcalHigh: Int = 0,
    @Guide(description = "Total protein in grams") val proteinG: Double = 0.0,
    @Guide(description = "Total carbohydrate in grams") val carbsG: Double = 0.0,
    @Guide(description = "Total fat in grams") val fatG: Double = 0.0,
    @Guide(description = "Total fibre in grams") val fiberG: Double = 0.0,
    @Guide(description = "Total sugars in grams") val sugarG: Double = 0.0,
    @Guide(description = "Total sodium in milligrams") val sodiumMg: Int = 0,
    @Guide(description = "high, medium or low: how sure the estimate is, given what the photo shows")
    val confidence: String = "medium",
    @Guide(description = "One short, neutral sentence about this meal's nutrition, e.g. 'High in protein; most of the fat is from the cheese.' No advice about weight or medical conditions.")
    val note: String = "",
) {
    companion object
}

@Serializable
@Generable(description = "One food or drink in the meal")
data class FoodItem(
    @Guide(description = "Food name, e.g. 'pepperoni pizza'") val name: String,
    @Guide(description = "The portion in everyday words, e.g. '2 slices', '1 cup', '1 medium'") val portion: String = "",
    @Guide(description = "Estimated weight in grams") val grams: Int = 0,
    @Guide(description = "Estimated energy in kcal") val kcal: Int = 0,
) {
    companion object
}

/**
 * Meal photo → nutrition (task 54). The user chose to send food photos to the cloud: a plate identifies no one.
 * Only the downscaled photo and a fixed prompt go; never the profile, weight, goals or food history.
 */
suspend fun AiClient.foodCloud(photo: android.graphics.Bitmap, hint: String?): AiResult<FoodAnalysis> {
    val t0 = SystemClock.elapsedRealtime()
    val prompt = com.google.firebase.ai.type.content { image(photo); text(HealthPrompts.food(hint)) }
    val food = cloud { it.generateObject(FoodAnalysis.firebaseAISchema(), prompt).getObject() }
    return AiResult(food ?: FoodAnalysis(isFood = false), Source.IN_CLOUD, SystemClock.elapsedRealtime() - t0)
}

/** A typed meal in the cloud, over a sealed payload (names redacted, like every other cloud call). */
suspend fun AiClient.foodTextCloud(payload: CloudPayload): AiResult<FoodAnalysis> {
    val t0 = SystemClock.elapsedRealtime()
    val food = cloud { it.generateObject(FoodAnalysis.firebaseAISchema(), payload.text).getObject() }
    return AiResult(food ?: FoodAnalysis(isFood = false), Source.IN_CLOUD, SystemClock.elapsedRealtime() - t0)
}

/** The fallback when the cloud is unavailable: Gemini Nano on the phone, with the photo when there is one. */
suspend fun AiClient.foodOnDevice(photo: android.graphics.Bitmap?, prompt: String): AiResult<FoodAnalysis> {
    val t0 = SystemClock.elapsedRealtime()
    return onDevice { m ->
        val c = com.google.firebase.ai.type.content { if (photo != null) image(photo); text(prompt) }
        val r = m.generateObject(FoodAnalysis.firebaseAISchema(), c)
        AiResult(r.getObject() ?: FoodAnalysis(isFood = false), AiClient.sourceOf(r.response.inferenceSource), SystemClock.elapsedRealtime() - t0)
    }
}
