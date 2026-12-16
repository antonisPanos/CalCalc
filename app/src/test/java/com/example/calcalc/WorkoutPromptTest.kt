package com.example.calcalc

import com.example.calcalc.ai.Candidate
import com.example.calcalc.ai.Content
import com.example.calcalc.ai.GeminiApi
import com.example.calcalc.ai.GeminiError
import com.example.calcalc.ai.GeminiRepository
import com.example.calcalc.ai.GeminiRequest
import com.example.calcalc.ai.GeminiResponse
import com.example.calcalc.ai.Part
import com.example.calcalc.ai.TurnInput
import com.example.calcalc.ai.WorkoutPrompt
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class WorkoutPromptTest {

    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()

    /** Unit tests run with the module directory as the working directory. */
    private val assetFile = File("src/main/assets/${WorkoutPrompt.ASSET_NAME}")

    private val prompt by lazy { WorkoutPrompt.parse(assetFile.readText(), moshi) }

    @Test
    fun `the prompt file is byte for byte the one the web app ships`() {
        val digest = MessageDigest.getInstance("SHA-256").digest(assetFile.readBytes())
        val hex = digest.joinToString("") { "%02x".format(it) }
        // Same constant as calcalc-web tests/routinePrompt.test.ts. Change both files together.
        assertEquals(WORKOUT_PROMPT_SHA256, hex)
    }

    @Test
    fun `joins the instruction lines and keeps the schema`() {
        assertEquals(1, prompt.version)
        assertTrue(prompt.systemInstruction.contains("Always return the COMPLETE current routine"))
        assertTrue(prompt.systemInstruction.split("\n").size > 10)
        assertEquals("OBJECT", prompt.responseSchema["type"])
        @Suppress("UNCHECKED_CAST")
        val required = prompt.responseSchema["required"] as List<String>
        assertEquals(listOf("reply", "questions", "routine", "ready"), required)
    }

    @Test
    fun `prefixes the first turn with the exercise library only when there is one`() {
        assertEquals(
            "Existing exercise library: Bench; Squat\n\nPush day",
            WorkoutPrompt.firstTurnText(listOf("Bench", " Squat ", " "), "Push day"),
        )
        assertEquals("Push day", WorkoutPrompt.firstTurnText(emptyList(), "Push day"))
    }

    private fun repo(onRequest: (GeminiRequest) -> Unit = {}, json: String) = GeminiRepository(
        api = object : GeminiApi {
            override suspend fun generateContent(model: String, apiKey: String, body: GeminiRequest): GeminiResponse {
                onRequest(body)
                return GeminiResponse(candidates = listOf(Candidate(content = Content(parts = listOf(Part(text = json))))))
            }
        },
        apiKeyProvider = { "key" },
        moshi = moshi,
    )

    @Test
    fun `sends the shared instruction and schema and reads the routine`() = runTest {
        var sent: GeminiRequest? = null
        val json = """
            {"reply":"Built Push day.","questions":[{"id":"q1","text":"Which press?","options":["Bench","Overhead"]}],
             "routine":{"name":"Push day","notes":null,"exercises":[
               {"name":"Barbell bench press","kind":"WEIGHT_REPS","muscle_group":"CHEST","equipment":"BARBELL",
                "rest_seconds":120,"superset_group":null,"notes":null,
                "sets":[{"type":"NORMAL","reps_min":8,"reps_max":10,"weight_kg":80,"seconds":null,"distance_m":null,"per_side":false}]}
             ]},"ready":false}
        """.trimIndent()

        val parse = repo(onRequest = { sent = it }, json = json)
            .sendRoutineTurn(prompt, emptyList(), TurnInput("push day"))
            .getOrThrow()

        assertEquals(prompt.systemInstruction, sent!!.systemInstruction!!.parts.single().text)
        assertEquals(prompt.responseSchema, sent!!.generationConfig.responseSchema)
        assertEquals("Built Push day.", parse.reply)
        assertFalse(parse.ready)
        assertEquals(listOf("Bench", "Overhead"), parse.questions.single().options)
        val exercise = parse.routine.exercises.single()
        assertEquals("CHEST", exercise.muscleGroup)
        assertEquals(120.0, exercise.restSeconds!!, 0.0)
        assertEquals(80.0, exercise.sets.single().weightKg!!, 0.0)
    }

    @Test
    fun `a reply without a routine is an unreadable response`() = runTest {
        val result = repo(json = """{"reply":"x"}""").sendRoutineTurn(prompt, emptyList(), TurnInput("x"))
        assertTrue(result.exceptionOrNull() is GeminiError.Unexpected)
    }

    private companion object {
        const val WORKOUT_PROMPT_SHA256 = "e7daf4e0198a646e316a1671bc6df67298093c79546d14d0efb784edcc43ad1d"
    }
}
