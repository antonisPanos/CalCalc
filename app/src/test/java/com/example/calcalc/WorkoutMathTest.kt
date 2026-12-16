package com.example.calcalc

import com.example.calcalc.data.model.ActiveWorkout
import com.example.calcalc.data.model.Exercise
import com.example.calcalc.data.model.ExerciseKind
import com.example.calcalc.data.model.ExercisePerformance
import com.example.calcalc.data.model.LoggedSet
import com.example.calcalc.data.model.Routine
import com.example.calcalc.data.model.RoutineExercise
import com.example.calcalc.data.model.SessionExercise
import com.example.calcalc.data.model.SetType
import com.example.calcalc.data.model.TargetSet
import com.example.calcalc.domain.WorkoutMath
import com.example.calcalc.domain.WorkoutMath.RecordKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as the web app's workoutMath.test.ts and the shared data contract. */
class WorkoutMathTest {

    private fun set(w: Double?, reps: Int?, done: Boolean = true, type: SetType = SetType.NORMAL) =
        LoggedSet(type = type, weightKg = w, reps = reps, done = done)

    private fun ex(sets: List<LoggedSet>, id: String = "bench") =
        SessionExercise(exerciseId = id, exerciseName = "Barbell bench press", restSeconds = 90, sets = sets)

    @Test fun e1rmContractCases() {
        assertEquals(100.0, WorkoutMath.estimatedOneRepMaxKg(100.0, 1)!!, 0.0)
        assertEquals(116.7, WorkoutMath.estimatedOneRepMaxKg(100.0, 5)!!, 0.0)
        assertEquals(80.0, WorkoutMath.estimatedOneRepMaxKg(60.0, 10)!!, 0.0)
        assertNull(WorkoutMath.estimatedOneRepMaxKg(0.0, 5))
        assertNull(WorkoutMath.estimatedOneRepMaxKg(100.0, 0))
        assertNull(WorkoutMath.estimatedOneRepMaxKg(null, 5))
    }

    @Test fun volumeContractCase() {
        val e = ex(listOf(set(40.0, 10, type = SetType.WARMUP), set(60.0, 8), set(60.0, 8), set(60.0, 6, done = false)))
        assertEquals(960.0, WorkoutMath.totalVolumeKg(listOf(e)), 0.0)
    }

    @Test fun volumeIgnoresIncompleteSetsAndRounds() {
        val e = ex(listOf(set(null, 12), set(22.25, 3), set(10.0, null)))
        assertEquals(66.8, WorkoutMath.totalVolumeKg(listOf(e)), 0.0)
    }

    @Test fun bestRecordsHeaviestWorkingSetAndE1rm() {
        val best = WorkoutMath.mergeBest(null, ex(listOf(set(100.0, 5), set(105.0, 2), set(120.0, 1, type = SetType.WARMUP))), "2026-12-16")
        assertEquals(105.0, best.maxWeightKg!!, 0.0)
        assertEquals(2, best.maxWeightReps)
        assertEquals("2026-12-16", best.maxWeightDateLocal)
        assertEquals(116.7, best.e1rmKg!!, 0.0)
        assertEquals("2026-12-16", best.e1rmDateLocal)
    }

    @Test fun tieKeepsOlderRecord() {
        val previous = WorkoutMath.mergeBest(null, ex(listOf(set(100.0, 5))), "2026-12-01")
        assertEquals(previous, WorkoutMath.mergeBest(previous, ex(listOf(set(100.0, 5))), "2026-12-16"))
        assertTrue(WorkoutMath.personalRecords(ex(listOf(set(100.0, 5))), previous, "2026-12-16").isEmpty())
    }

    @Test fun reportsNewRecords() {
        val previous = WorkoutMath.mergeBest(null, ex(listOf(set(100.0, 5))), "2026-12-01")
        val records = WorkoutMath.personalRecords(ex(listOf(set(102.5, 5))), previous, "2026-12-16")
        assertEquals(listOf(RecordKind.MAX_WEIGHT to 102.5, RecordKind.E1RM to 119.6), records.map { it.kind to it.valueKg })
    }

    @Test fun lastPerformanceKeepsOnlyDoneSets() {
        assertEquals(1, WorkoutMath.performanceFromSession("w1", "2026-12-16", 5, ex(listOf(set(60.0, 8), set(60.0, 8, done = false))))!!.sets.size)
        assertNull(WorkoutMath.performanceFromSession("w1", "2026-12-16", 5, ex(listOf(set(60.0, 8, done = false)))))
    }

    private val last = ExercisePerformance("w0", "2026-12-10", 1, listOf(set(40.0, 10, type = SetType.WARMUP), set(80.0, 8), set(82.5, 6)))

    @Test fun previousSetsLineUpByWarmupness() {
        val sets = listOf(set(null, null, false, SetType.WARMUP), set(null, null, false), set(null, null, false), set(null, null, false))
        assertEquals(40.0, WorkoutMath.previousSetFor(last, sets, 0)!!.weightKg!!, 0.0)
        assertEquals(80.0, WorkoutMath.previousSetFor(last, sets, 1)!!.weightKg!!, 0.0)
        assertEquals(82.5, WorkoutMath.previousSetFor(last, sets, 2)!!.weightKg!!, 0.0)
        assertNull(WorkoutMath.previousSetFor(last, sets, 3))
        assertNull(WorkoutMath.previousSetFor(null, sets, 0))
    }

    @Test fun prefillFromLastTimeThenRoutineTarget() {
        val target = TargetSet(repsMin = 8, repsMax = 10, weightKg = 70.0)
        val re = RoutineExercise(exerciseId = "bench", exerciseName = "Bench", restSeconds = 120, sets = listOf(target, target, target))
        val withHistory = WorkoutMath.prefillSets(re, Exercise(id = "bench", last = last))
        assertEquals(listOf(80.0 to 8, 82.5 to 6, 70.0 to 10), withHistory.map { it.weightKg to it.reps })
        assertTrue(withHistory.all { !it.done && it.targetRepsMin == 8 && it.targetRepsMax == 10 })
        assertEquals(List(3) { 70.0 to 10 }, WorkoutMath.prefillSets(re, null).map { it.weightKg to it.reps })
    }

    @Test fun startsSessionFromRoutine() {
        val routine = Routine(
            id = "r1", name = "Push",
            exercises = listOf(
                RoutineExercise(exerciseId = "plank", exerciseName = "Plank", restSeconds = 60, sets = listOf(TargetSet(seconds = 45))),
                RoutineExercise(exerciseId = "bench", exerciseName = "Bench", notes = "pause", sets = listOf(TargetSet())),
            ),
        )
        val active = WorkoutMath.startWorkoutFromRoutine(routine, mapOf("plank" to Exercise(id = "plank", kind = ExerciseKind.DURATION)), 1000, "2026-12-16")
        assertEquals("r1", active.routineId)
        assertEquals(1000L, active.startedAt)
        assertEquals(1000L, active.updatedAt)
        assertEquals(
            listOf(Triple("plank", ExerciseKind.DURATION, 60), Triple("bench", ExerciseKind.WEIGHT_REPS, null)),
            active.exercises.map { Triple(it.exerciseId, it.kind, it.restSeconds) },
        )
        assertTrue(active.exercises.all { it.completedAt == null })
        assertEquals(45, active.exercises[0].sets[0].seconds)
    }

    @Test fun buildsWorkoutWithDistinctIdsAndVolume() {
        val active = ActiveWorkout(
            routineId = "r1", routineName = "Push", dateLocal = "2026-12-16", startedAt = 1, updatedAt = 2,
            exercises = listOf(ex(listOf(set(50.0, 10))), ex(listOf(set(50.0, 10))), ex(listOf(set(10.0, 10)), "fly")),
        )
        val w = WorkoutMath.buildWorkout(active, 99)
        assertEquals(listOf("bench", "fly"), w.exerciseIds)
        assertEquals(1100.0, w.totalVolumeKg, 0.0)
        assertEquals(99L, w.endedAt)
    }

    @Test fun allSetsDone() {
        assertTrue(WorkoutMath.allSetsDone(ex(listOf(set(1.0, 1), set(1.0, 1)))))
        assertFalse(WorkoutMath.allSetsDone(ex(listOf(set(1.0, 1), set(1.0, 1, done = false)))))
        assertFalse(WorkoutMath.allSetsDone(ex(emptyList())))
    }

    @Test fun finishUpdatesMergeDuplicatesAndKeepBestNullWhenUnweighted() {
        val plank = ex(listOf(LoggedSet(seconds = 45, done = true)), "plank").copy(kind = ExerciseKind.DURATION)
        val updates = WorkoutMath.exerciseUpdatesAtFinish(
            listOf(plank, ex(listOf(set(60.0, 8))), ex(listOf(set(70.0, 5), set(80.0, 1, done = false)))),
            mapOf("plank" to null, "bench" to null), "w1", "2026-12-16", 9,
        ).associateBy { it.exerciseId }
        assertNull(updates["plank"]!!.best)
        assertEquals(1, updates["plank"]!!.last.sets.size)
        assertEquals(listOf(60.0, 70.0), updates["bench"]!!.last.sets.map { it.weightKg })
        assertEquals(70.0, updates["bench"]!!.best!!.maxWeightKg!!, 0.0)
    }

    @Test fun finishSkipsMissingExercisesAndUndoneOnes() {
        val updates = WorkoutMath.exerciseUpdatesAtFinish(
            listOf(ex(listOf(set(60.0, 8)), "ghost"), ex(listOf(set(60.0, 8, done = false)))),
            mapOf("bench" to null), "w1", "2026-12-16", 9,
        )
        assertTrue(updates.isEmpty())
    }
}
