package com.example.calcalc.ai

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types

/**
 * The routine builder's instruction and response schema. Both live in
 * `assets/workout-prompt.json`, a byte-for-byte copy of the web app's file; a unit test pins its
 * SHA-256 so the two apps cannot drift. Like meals, the model returns the COMPLETE routine on
 * every turn, so a correction needs no merge logic.
 */
class WorkoutPrompt(
    val version: Int,
    val systemInstruction: String,
    val responseSchema: Map<String, Any>,
) {
    companion object {
        const val ASSET_NAME = "workout-prompt.json"

        /** Parses the asset's text. The instruction is stored as lines joined with "\n". */
        fun parse(json: String, moshi: Moshi): WorkoutPrompt {
            val type = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
            val root: Map<String, Any> = moshi.adapter<Map<String, Any>>(type).fromJson(json)
                ?: error("Empty $ASSET_NAME")
            @Suppress("UNCHECKED_CAST")
            val lines = root["systemInstruction"] as? List<String> ?: error("No systemInstruction")
            @Suppress("UNCHECKED_CAST")
            val schema = root["responseSchema"] as? Map<String, Any> ?: error("No responseSchema")
            return WorkoutPrompt(
                version = (root["version"] as? Number)?.toInt() ?: 0,
                systemInstruction = lines.joinToString("\n"),
                responseSchema = schema,
            )
        }

        /**
         * The first user turn: the existing library (names only), so the model reuses those
         * names, then a blank line and the user's text. Same format as the web app.
         */
        fun firstTurnText(libraryNames: List<String>, userText: String): String {
            val names = libraryNames.map { it.trim() }.filter { it.isNotEmpty() }
            if (names.isEmpty()) return userText
            return "Existing exercise library: ${names.joinToString("; ")}\n\n$userText"
        }
    }
}

// --- Wire shapes, snake_case as in the schema. Enum fields stay strings so unknown values fall back. ---

@JsonClass(generateAdapter = true)
data class RoutineParse(
    val reply: String = "",
    val questions: List<RoutineQuestion> = emptyList(),
    val routine: ParsedRoutine,
    val ready: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class RoutineQuestion(
    val id: String = "",
    val text: String = "",
    val options: List<String> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class ParsedRoutine(
    val name: String = "",
    val notes: String? = null,
    val exercises: List<ParsedExercise> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class ParsedExercise(
    val name: String = "",
    val kind: String? = null,
    @Json(name = "muscle_group") val muscleGroup: String? = null,
    val equipment: String? = null,
    @Json(name = "rest_seconds") val restSeconds: Double? = null,
    @Json(name = "superset_group") val supersetGroup: String? = null,
    val notes: String? = null,
    val sets: List<ParsedSet> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class ParsedSet(
    val type: String? = null,
    @Json(name = "reps_min") val repsMin: Double? = null,
    @Json(name = "reps_max") val repsMax: Double? = null,
    @Json(name = "weight_kg") val weightKg: Double? = null,
    val seconds: Double? = null,
    @Json(name = "distance_m") val distanceM: Double? = null,
    @Json(name = "per_side") val perSide: Boolean? = null,
)
