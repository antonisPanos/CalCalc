package com.example.calcalc

import com.example.calcalc.ai.ParsedExercise
import com.example.calcalc.ai.ParsedRoutine
import com.example.calcalc.ai.ParsedSet
import com.example.calcalc.ai.RoutineParse
import com.example.calcalc.ai.RoutineQuestion
import com.example.calcalc.data.WorkoutRepository
import com.example.calcalc.data.NewExerciseInput
import com.example.calcalc.data.model.Equipment
import com.example.calcalc.data.model.Exercise
import com.example.calcalc.data.model.ExerciseKind
import com.example.calcalc.data.model.MuscleGroup
import com.example.calcalc.data.model.Routine
import com.example.calcalc.data.model.RoutineExercise
import com.example.calcalc.data.model.SetType
import com.example.calcalc.data.model.TargetSet
import com.example.calcalc.data.model.nameKey
import com.example.calcalc.domain.DraftExercise
import com.example.calcalc.domain.RoutineDraft
import com.example.calcalc.domain.RoutineDrafts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class RoutineDraftsTest {

    private val parsed = ParsedRoutine(
        name = " Push day ",
        notes = "",
        exercises = listOf(
            ParsedExercise(
                name = "Barbell bench press",
                kind = "WEIGHT_REPS",
                muscleGroup = "CHEST",
                equipment = "BARBELL",
                restSeconds = 120.0,
                sets = listOf(
                    ParsedSet(type = "WARMUP", repsMin = 10.0, repsMax = 10.0, weightKg = 40.0, perSide = false),
                    ParsedSet(type = "NORMAL", repsMin = 8.0, repsMax = 10.0, weightKg = 80.0, perSide = false),
                ),
            ),
            ParsedExercise(
                name = "Plank",
                kind = "DURATION",
                sets = listOf(ParsedSet(type = "NORMAL", seconds = 45.0, perSide = false)),
            ),
        ),
    )

    @Test
    fun `maps the wire routine to a draft and back`() {
        val draft = RoutineDrafts.fromParse(parsed)
        assertEquals("Push day", draft.name)
        assertNull(draft.notes)
        val bench = draft.exercises[0]
        assertEquals(ExerciseKind.WEIGHT_REPS, bench.kind)
        assertEquals(MuscleGroup.CHEST, bench.muscleGroup)
        assertEquals(Equipment.BARBELL, bench.equipment)
        assertEquals(120, bench.restSeconds)
        assertEquals(TargetSet(SetType.NORMAL, 8, 10, 80.0, null, null, false), bench.sets[1])
        assertEquals(45, draft.exercises[1].sets[0].seconds)
        assertEquals(draft, RoutineDrafts.fromParse(RoutineDrafts.toParsed(draft)))
    }

    @Test
    fun `falls back on unknown enums and drops nameless exercises`() {
        val draft = RoutineDrafts.fromParse(
            ParsedRoutine(
                name = "Legs",
                exercises = listOf(
                    ParsedExercise(name = "Squat", kind = "SPRINTS", muscleGroup = "TOES", equipment = "ROCK",
                        sets = listOf(ParsedSet(type = "MEGA", repsMin = 5.0))),
                    ParsedExercise(name = "  ", kind = "WEIGHT_REPS"),
                ),
            )
        )
        val squat = draft.exercises.single()
        assertEquals(ExerciseKind.WEIGHT_REPS, squat.kind)
        assertNull(squat.muscleGroup)
        assertNull(squat.equipment)
        assertEquals(SetType.NORMAL, squat.sets[0].type)
        assertEquals(5, squat.sets[0].repsMin)
        assertEquals(false, squat.sets[0].perSide)
    }

    @Test
    fun `questions get ids and lose blank text and options`() {
        val parse = RoutineParse(
            reply = "",
            questions = listOf(
                RoutineQuestion(id = "", text = " Which press do you mean? ", options = listOf("Bench", " ", "Overhead")),
                RoutineQuestion(id = "q9", text = " "),
            ),
            routine = ParsedRoutine(),
            ready = false,
        )
        assertEquals(
            listOf(RoutineQuestion("q1", "Which press do you mean?", listOf("Bench", "Overhead"))),
            RoutineDrafts.questions(parse),
        )
    }

    @Test
    fun `records a hand edit as a complete ready model turn`() {
        val encoded = RoutineDrafts.asHistoryParse(RoutineDrafts.fromParse(parsed))
        assertEquals("", encoded.reply)
        assertEquals(true, encoded.ready)
        assertEquals(120.0, encoded.routine.exercises[0].restSeconds!!, 0.0)
    }

    @Test
    fun `builds the routine with library ids by name key`() {
        val draft = RoutineDrafts.fromParse(parsed)
        val ids = mapOf(nameKey("barbell  BENCH press") to "ex1", "plank" to "ex2")
        val input = RoutineDrafts.toRoutineInput(draft, ids, "source", order = 3)
        assertEquals("Push day", input.name)
        assertEquals(3L, input.order)
        assertEquals(listOf("ex1", "ex2"), input.exercises.map { it.exerciseId })
        assertEquals(120, input.exercises[0].restSeconds)
        assertEquals(2, input.exercises[0].sets.size)
        assertThrows(IllegalStateException::class.java) {
            RoutineDrafts.toRoutineInput(draft, emptyMap(), "s", 0)
        }
        assertEquals("New routine", RoutineDrafts.toRoutineInput(draft.copy(name = " "), ids, "s", 0).name)
    }

    @Test
    fun `turns a saved routine back into a draft using the library`() {
        val routine = Routine(
            id = "r1",
            name = "Pull",
            exercises = listOf(RoutineExercise("e1", "Pull-up", 90, "A", null, listOf(TargetSet(repsMin = 8, repsMax = 8)))),
        )
        val library = mapOf("e1" to Exercise(id = "e1", name = "Pull-up", kind = ExerciseKind.BODYWEIGHT_REPS))
        val draft = RoutineDrafts.fromRoutine(routine, library)
        assertEquals(
            RoutineDraft(
                name = "Pull",
                exercises = listOf(
                    DraftExercise("Pull-up", ExerciseKind.BODYWEIGHT_REPS, null, null, 90, "A", null, listOf(TargetSet(repsMin = 8, repsMax = 8)))
                ),
            ),
            draft,
        )
    }

    @Test
    fun `summarises sets like the web app`() {
        val bench = RoutineDrafts.fromParse(parsed).exercises[0]
        assertEquals("1 warm-up, 8–10 @ 80 kg", RoutineDrafts.summarizeSets(bench.sets, bench.kind))
        val three = List(3) { TargetSet(repsMin = 10, repsMax = 10, weightKg = 62.5) }
        assertEquals("3 × 10 @ 62.5 kg", RoutineDrafts.summarizeSets(three, ExerciseKind.WEIGHT_REPS))
        assertEquals("3 × 45 s", RoutineDrafts.summarizeSets(List(3) { TargetSet(seconds = 45) }, ExerciseKind.DURATION))
        assertEquals("5 km", RoutineDrafts.summarizeSets(listOf(TargetSet(distanceM = 5000.0)), ExerciseKind.DISTANCE))
        assertEquals("to failure", RoutineDrafts.summarizeSets(listOf(TargetSet(type = SetType.FAILURE)), ExerciseKind.BODYWEIGHT_REPS))
        assertEquals("2 × 12 each side", RoutineDrafts.summarizeSets(List(2) { TargetSet(repsMin = 12, repsMax = 12, perSide = true) }, ExerciseKind.BODYWEIGHT_REPS))
        assertEquals("No sets", RoutineDrafts.summarizeSets(emptyList(), ExerciseKind.WEIGHT_REPS))
    }

    @Test
    fun `exercise detail patch follows the draft's kind and only named details`() {
        val existing = Exercise(id = "e1", name = "Row", kind = ExerciseKind.WEIGHT_REPS, muscleGroup = MuscleGroup.BACK)
        assertNull(WorkoutRepository.exerciseDetailPatch(existing, NewExerciseInput("Row", ExerciseKind.WEIGHT_REPS, null, null)))
        assertEquals(
            mapOf("kind" to "DISTANCE", "equipment" to "MACHINE"),
            WorkoutRepository.exerciseDetailPatch(existing, NewExerciseInput("Row", ExerciseKind.DISTANCE, MuscleGroup.BACK, Equipment.MACHINE)),
        )
    }

    @Test
    fun sourceTextKeepsSavedTextThenEveryUserMessage() {
        assertEquals("bench 3x8\n\nadd squats\n\nyes", RoutineDrafts.sourceText("bench 3x8", listOf("add squats", " ", "yes")))
        assertEquals("push day\n\nmake it 4 sets", RoutineDrafts.sourceText("", listOf("push day", "make it 4 sets")))
        assertEquals("", RoutineDrafts.sourceText("", emptyList()))
    }
}
