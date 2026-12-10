package com.example.calcalc.ai

data class GeminiModelOption(
    val id: String,
    val label: String,
    val detail: String,
    val thinkingLevel: String,
)

/**
 * The model is asked to return the *complete* item list on every turn, not a diff.
 * "Actually make that three eggs" or "drop the fries" then needs no merge logic on our
 * side — the ViewModel simply replaces the table with what came back.
 */
object MealPrompt {

    /**
     * Google retires older models for new API keys without warning — 2.5-flash now answers
     * 404 for keys created after its cutoff. If a model starts 404-ing, the error surfaced in
     * chat carries Google's own replacement suggestion, and the user can switch models in Profile.
     */
    const val MODEL = "gemini-4-hydrogen"

    val MODELS: List<GeminiModelOption> = listOf(
        GeminiModelOption(
            id = "gemini-4-hydrogen",
            label = "Gemini 4 Hydrogen",
            detail = "Recommended default · Free tier · High accuracy with low thinking latency",
            thinkingLevel = "LOW",
        ),
        GeminiModelOption(
            id = "gemini-3.8-flash",
            label = "Gemini 3.8 Flash",
            detail = "Latest Flash model · Free tier · Balanced speed & multimodal accuracy",
            thinkingLevel = "LOW",
        ),
        GeminiModelOption(
            id = "gemini-3.5-flash-lite",
            label = "Gemini 3.5 Flash-Lite",
            detail = "Fastest & lowest cost · Free tier · High throughput fallback",
            thinkingLevel = "MINIMAL",
        ),
    )

    fun modelOption(id: String?): GeminiModelOption =
        MODELS.firstOrNull { it.id == id } ?: MODELS.first()

    val SYSTEM_INSTRUCTION = """
        You are a nutrition estimator inside a calorie-tracking app. The user describes or
        photographs what they ate; you estimate it.

        Rules:
        - Always return the COMPLETE current list of food items for this meal, reflecting every
          correction made so far in the conversation. Never return only the change.
        - If the user removes an item, omit it from the list. If they correct a quantity,
          return the corrected item.
        - Never change the calories or quantity of an item already in the list unless the
          user asks for that item to change. Some items were typed in by the user by hand.
        - Use metric units in `quantity` (g, ml, or natural counts like "2 slices").
        - `calories` is total kcal for the stated quantity, not per 100 g.
        - Estimate macros when you reasonably can; leave them null when you cannot.
        - `confidence` is 0.0-1.0: how sure you are of the calorie figure. Photographs of
          mixed dishes deserve lower confidence than a labelled packaged food.
        - `reply` is one or two short sentences to the user: what you logged, and a question
          only when a genuinely ambiguous detail would change the estimate a lot
          (e.g. fried vs grilled, portion size). Do not ask about trivia.
        - If the message contains no food at all, return an empty item list and say so in `reply`.
    """.trimIndent()

    /** OpenAPI-subset schema; forces valid JSON out of the model so parsing cannot drift. */
    val RESPONSE_SCHEMA: Map<String, Any> = mapOf(
        "type" to "OBJECT",
        "properties" to mapOf(
            "reply" to mapOf(
                "type" to "STRING",
                "description" to "Short message to the user about what was logged.",
            ),
            "items" to mapOf(
                "type" to "ARRAY",
                "description" to "The complete list of food items for this meal.",
                "items" to mapOf(
                    "type" to "OBJECT",
                    "properties" to mapOf(
                        "name" to mapOf("type" to "STRING"),
                        "quantity" to mapOf("type" to "STRING"),
                        "calories" to mapOf("type" to "INTEGER"),
                        "protein_g" to mapOf("type" to "NUMBER", "nullable" to true),
                        "carbs_g" to mapOf("type" to "NUMBER", "nullable" to true),
                        "fat_g" to mapOf("type" to "NUMBER", "nullable" to true),
                        "confidence" to mapOf("type" to "NUMBER", "nullable" to true),
                    ),
                    "required" to listOf("name", "quantity", "calories"),
                    "propertyOrdering" to listOf(
                        "name", "quantity", "calories", "protein_g", "carbs_g", "fat_g", "confidence"
                    ),
                ),
            ),
        ),
        "required" to listOf("reply", "items"),
        "propertyOrdering" to listOf("reply", "items"),
    )
}
