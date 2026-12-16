package com.example.calcalc.ai

import com.example.calcalc.data.model.FoodItem
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import com.squareup.moshi.Moshi
import com.squareup.moshi.adapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException

/** A turn in the food-logging conversation, as sent to the model. */
data class TurnInput(
    val text: String?,
    /** Base64 JPEG, already downscaled. */
    val imageBase64: String? = null,
)

/** Failures the chat UI knows how to explain, instead of surfacing a raw exception. */
sealed class GeminiError(message: String) : Exception(message) {
    /** The model name is gone or renamed; [message] carries Google's own explanation. */
    class ModelUnavailable(detail: String) : GeminiError(detail)
    object MissingKey : GeminiError("No Gemini API key set. Add one in Profile.")
    object InvalidKey : GeminiError("That Gemini API key was rejected. Check it in Profile.")
    object RateLimited : GeminiError("Gemini is rate-limiting or out of quota. Try again shortly.")
    object Offline : GeminiError("No connection. The message wasn't sent.")

    /** A 5xx from Google — 503 "overloaded" is common and usually clears on a second try. */
    class ServerError(val code: Int) : GeminiError("Gemini is having trouble (HTTP $code).")
    class Blocked(reason: String) : GeminiError("Gemini refused to answer ($reason).")
    class Unexpected(detail: String) : GeminiError(detail)

    /**
     * Whether sending the exact same turn again might succeed. A rejected key or a blocked
     * prompt will fail identically every time, so retrying those only wastes quota.
     */
    val isRetryable: Boolean get() = this is ServerError || this is Offline
}

class GeminiRepository(
    private val api: GeminiApi,
    /** Indirection rather than [ApiKeyStore] so the repository is testable without Android. */
    private val apiKeyProvider: suspend () -> String?,
    private val moshi: Moshi,
    private val modelProvider: suspend () -> String? = { MealPrompt.MODEL },
) {
    /**
     * @param history prior turns of this meal's conversation, oldest first
     * @return the model's reply plus the full replacement item list
     */
    @OptIn(ExperimentalStdlibApi::class)
    suspend fun sendTurn(
        history: List<Pair<String, TurnInput>>,
        current: TurnInput,
    ): Result<MealParse> = requestJson(
        systemInstruction = MealPrompt.SYSTEM_INSTRUCTION,
        responseSchema = MealPrompt.RESPONSE_SCHEMA,
        history = history,
        current = current,
    ) { json -> moshi.adapter<MealParse>().fromJson(json) }

    /**
     * One turn of the routine builder. Same call path as meals; only the instruction, the schema
     * (both from the shared `workout-prompt.json`) and the result type differ.
     */
    @OptIn(ExperimentalStdlibApi::class)
    suspend fun sendRoutineTurn(
        prompt: WorkoutPrompt,
        history: List<Pair<String, TurnInput>>,
        current: TurnInput,
    ): Result<RoutineParse> = requestJson(
        systemInstruction = prompt.systemInstruction,
        responseSchema = prompt.responseSchema,
        history = history,
        current = current,
    ) { json -> moshi.adapter<RoutineParse>().fromJson(json) }

    /**
     * Sends the conversation with a forced JSON schema and decodes the structured part of the
     * answer with [decode]. Errors come back as [GeminiError]s the UI knows how to explain.
     */
    private suspend fun <T : Any> requestJson(
        systemInstruction: String,
        responseSchema: Map<String, Any>,
        history: List<Pair<String, TurnInput>>,
        current: TurnInput,
        decode: (String) -> T?,
    ): Result<T> = withContext(Dispatchers.IO) {
        val apiKey = apiKeyProvider()
        if (apiKey.isNullOrBlank()) return@withContext Result.failure(GeminiError.MissingKey)

        val modelOption = MealPrompt.modelOption(modelProvider())

        val contents = buildList {
            history.forEach { (role, turn) -> add(turn.toContent(role)) }
            add(current.toContent(ROLE_USER))
        }

        val request = GeminiRequest(
            systemInstruction = Content(parts = listOf(Part(text = systemInstruction))),
            contents = contents,
            generationConfig = GenerationConfig(
                responseMimeType = "application/json",
                responseSchema = responseSchema,
                thinkingConfig = ThinkingConfig(thinkingLevel = modelOption.thinkingLevel),
            ),
        )

        runCatching { api.generateContent(modelOption.id, apiKey, request) }
            .mapCatching { response ->
                response.promptFeedback?.blockReason?.let { throw GeminiError.Blocked(it) }
                val parts = response.candidates?.firstOrNull()?.content?.parts.orEmpty()
                // Skip reasoning parts on thinking models and pick the structured JSON output part.
                val json = parts.firstNotNullOfOrNull { if (it.thought == true) null else it.text }
                    ?: parts.firstNotNullOfOrNull { it.text }
                    ?: throw GeminiError.Unexpected("Gemini returned an empty response.")

                decode(json) ?: throw GeminiError.Unexpected("Couldn't read Gemini's response.")
            }
            .recoverCatching { throw it.toGeminiError(modelOption.id) }
    }

    private fun TurnInput.toContent(role: String): Content = Content(
        role = role,
        parts = buildList {
            imageBase64?.let { add(Part(inlineData = InlineData(mimeType = "image/jpeg", data = it))) }
            if (!text.isNullOrBlank()) add(Part(text = text))
            // Gemini rejects a message with no parts at all.
            if (isEmpty()) add(Part(text = ""))
        },
    )

    private fun Throwable.toGeminiError(modelId: String): Throwable = when {
        this is GeminiError -> this
        // Must precede the IOException branch: Moshi's JsonEncodingException extends
        // IOException, and a garbled model reply is not a connectivity problem.
        this is JsonDataException || this is JsonEncodingException ->
            GeminiError.Unexpected("Couldn't read Gemini's response.")
        this is HttpException -> {
            val serverMessage = serverErrorMessage()
            when (code()) {
                400, 401, 403 -> GeminiError.InvalidKey
                404 -> GeminiError.ModelUnavailable(
                    serverMessage ?: "Gemini model $modelId is unavailable."
                )
                429 -> GeminiError.RateLimited
                in 500..599 -> GeminiError.ServerError(code())
                else -> GeminiError.Unexpected(
                    serverMessage ?: "Gemini call failed (HTTP ${code()})."
                )
            }
        }
        this is IOException -> GeminiError.Offline
        else -> GeminiError.Unexpected(message ?: "Something went wrong talking to Gemini.")
    }

    /**
     * Google's error bodies explain retirements and quota problems far better than the
     * status code does, so surface that text when it is there.
     */
    @OptIn(ExperimentalStdlibApi::class)
    private fun HttpException.serverErrorMessage(): String? = runCatching {
        val body = response()?.errorBody()?.string().orEmpty()
        moshi.adapter<ApiErrorEnvelope>().fromJson(body)?.error?.message?.takeIf { it.isNotBlank() }
    }.getOrNull()

    companion object {
        const val ROLE_USER = "user"
        const val ROLE_MODEL = "model"
    }
}

fun ParsedItem.toFoodItem(): FoodItem = FoodItem(
    name = name,
    quantity = quantity,
    calories = calories,
    proteinG = proteinG,
    carbsG = carbsG,
    fatG = fatG,
    confidence = confidence,
)
