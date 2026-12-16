package com.example.calcalc

import com.example.calcalc.data.WorkoutCodec
import com.example.calcalc.data.model.ActiveWorkout
import com.example.calcalc.data.model.Equipment
import com.example.calcalc.data.model.Exercise
import com.example.calcalc.data.model.ExerciseBest
import com.example.calcalc.data.model.ExerciseKind
import com.example.calcalc.data.model.ExercisePerformance
import com.example.calcalc.data.model.LoggedSet
import com.example.calcalc.data.model.MuscleGroup
import com.example.calcalc.data.model.Routine
import com.example.calcalc.data.model.RoutineExercise
import com.example.calcalc.data.model.SessionExercise
import com.example.calcalc.data.model.SetType
import com.example.calcalc.data.model.TargetSet
import com.example.calcalc.data.model.Workout
import com.example.calcalc.data.model.nameKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutCodecTest {

    @Test
    fun `name key trims, lower-cases and collapses whitespace`() {
        assertEquals("barbell bench press", nameKey("  Barbell   Bench\tPRESS "))
    }

    @Test
    fun `an exercise round-trips through its document`() {
        val exercise = Exercise(
            id = "e1",
            name = "Barbell bench press",
            nameKey = "barbell bench press",
            kind = ExerciseKind.WEIGHT_REPS,
            muscleGroup = MuscleGroup.CHEST,
            equipment = Equipment.BARBELL,
            gifId = "g1",
            gifUpdatedAt = 5L,
            last = ExercisePerformance("w1", "2026-12-16", 99L, listOf(LoggedSet(weightKg = 80.0, reps = 8, done = true))),
            best = ExerciseBest(maxWeightKg = 80.0, maxWeightReps = 8, maxWeightDateLocal = "2026-12-16", e1rmKg = 101.3, e1rmDateLocal = "2026-12-16"),
            createdAt = 1L,
            updatedAt = 2L,
        )
        val doc = WorkoutCodec.serialize(exercise)
        assertTrue("no id field in the body", "id" !in doc)
        assertEquals(exercise, WorkoutCodec.exercise("e1", doc))
    }

    @Test
    fun `optional fields are written as explicit nulls`() {
        val doc = WorkoutCodec.serialize(Exercise(name = "Plank", nameKey = "plank", kind = ExerciseKind.DURATION))
        listOf("muscleGroup", "equipment", "notes", "gifId", "gifUpdatedAt", "last", "best").forEach { key ->
            assertTrue("$key present", doc.containsKey(key))
            assertNull(doc[key])
        }
    }

    @Test
    fun `numbers written by the web app as integers or doubles both read`() {
        val set = WorkoutCodec.loggedSet(
            mapOf("type" to "NORMAL", "weightKg" to 60L, "reps" to 8.0, "seconds" to null, "done" to true, "completedAt" to 1_700_000_000_000L)
        )
        assertEquals(60.0, set.weightKg!!, 0.0)
        assertEquals(8, set.reps)
        assertNull(set.seconds)
        assertEquals(1_700_000_000_000L, set.completedAt)
    }

    @Test
    fun `unknown enums fall back to the contract's defaults`() {
        val ex = WorkoutCodec.exercise("e", mapOf("name" to "X", "kind" to "SWIM", "muscleGroup" to "TOES", "equipment" to "ROCK"))
        assertEquals(ExerciseKind.WEIGHT_REPS, ex.kind)
        assertNull(ex.muscleGroup)
        assertNull(ex.equipment)
        assertEquals("x", ex.nameKey) // missing nameKey is derived from the name
        assertEquals(SetType.NORMAL, WorkoutCodec.targetSet(mapOf("type" to "SUPER")).type)
    }

    @Test
    fun `wrong-typed and missing fields never throw`() {
        val routine = WorkoutCodec.routine("r", mapOf("name" to 5, "exercises" to "nope", "archived" to "yes"))
        assertEquals("", routine.name)
        assertTrue(routine.exercises.isEmpty())
        assertEquals(false, routine.archived)
        assertEquals(Routine(id = "r"), WorkoutCodec.routine("r", null))
    }

    @Test
    fun `a routine round-trips`() {
        val routine = Routine(
            id = "r1",
            name = "Push day",
            sourceText = "bench 3x8",
            order = 2,
            exercises = listOf(
                RoutineExercise("e1", "Bench", 120, "A", "pause at the bottom", listOf(TargetSet(SetType.WARMUP, 10, 10, 40.0, null, null, false))),
                RoutineExercise("e2", "Run", null, null, null, listOf(TargetSet(distanceM = 5000.0))),
            ),
            lastPerformedAt = 7L,
            createdAt = 1L,
            updatedAt = 2L,
        )
        assertEquals(routine, WorkoutCodec.routine("r1", WorkoutCodec.serialize(routine)))
    }

    @Test
    fun `sessions round-trip and a missing start means no session`() {
        val active = ActiveWorkout(
            routineId = "r1",
            routineName = "Push day",
            dateLocal = "2026-12-16",
            startedAt = 10L,
            updatedAt = 20L,
            exercises = listOf(
                SessionExercise("e1", "Bench", ExerciseKind.WEIGHT_REPS, 120, null, 30L,
                    listOf(LoggedSet(SetType.NORMAL, 8, 10, 80.0, 9, null, null, true, 25L))),
            ),
        )
        assertEquals(active, WorkoutCodec.activeWorkout(WorkoutCodec.serialize(active)))
        assertNull(WorkoutCodec.activeWorkout(mapOf("routineName" to "x")))
        assertNull(WorkoutCodec.activeWorkout(null))

        val workout = Workout(
            id = "w1", routineId = null, routineName = "Free", dateLocal = "2026-12-16", startedAt = 1L, endedAt = 2L,
            exerciseIds = listOf("e1"), exercises = active.exercises, totalVolumeKg = 720.0,
        )
        assertEquals(workout, WorkoutCodec.workout("w1", WorkoutCodec.serialize(workout)))
        // An older document without exerciseIds derives them from the exercises.
        val noIds = WorkoutCodec.serialize(workout) - "exerciseIds"
        assertEquals(listOf("e1"), WorkoutCodec.workout("w1", noIds).exerciseIds)
    }
}
