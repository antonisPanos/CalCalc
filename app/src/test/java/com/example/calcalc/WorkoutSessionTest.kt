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
import com.example.calcalc.data.model.Workout
import com.example.calcalc.domain.WorkoutSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Same cases as the web app's workoutSession.test.ts. */
class WorkoutSessionTest {

    private fun logged(w: Double?, reps: Int?, done: Boolean = false, type: SetType = SetType.NORMAL) =
        LoggedSet(type = type, weightKg = w, reps = reps, done = done, completedAt = if (done) 1 else null)

    private fun sessionEx(id: String, sets: List<LoggedSet>) =
        SessionExercise(exerciseId = id, exerciseName = id, restSeconds = 90, sets = sets)

    private fun active(vararg exercises: SessionExercise) = ActiveWorkout(
        routineId = "r1", routineName = "Push", dateLocal = "2026-12-16", startedAt = 1000, updatedAt = 1000,
        exercises = exercises.toList(),
    )

    @Test fun completesOnlyWhenEverySetDoneAndClearsOnUntick() {
        var a = active(sessionEx("bench", listOf(logged(60.0, 8), logged(60.0, 8))))
        a = WorkoutSession.setSetDone(a, 0, 0, true, 5000)
        assertTrue(a.exercises[0].sets[0].done)
        assertEquals(5000L, a.exercises[0].sets[0].completedAt)
        assertNull(a.exercises[0].completedAt)
        a = WorkoutSession.setSetDone(a, 0, 1, true, 6000)
        assertEquals(6000L, a.exercises[0].completedAt)
        a = WorkoutSession.setSetDone(a, 0, 1, false, 7000)
        assertNull(a.exercises[0].completedAt)
        assertNull(a.exercises[0].sets[1].completedAt)
    }

    @Test fun ignoresOutOfRangeIndexes() {
        val a = active(sessionEx("bench", listOf(logged(60.0, 8))))
        assertSame(a, WorkoutSession.setSetDone(a, 3, 0, true, 5))
        assertEquals(a.exercises[0], WorkoutSession.setSetDone(a, 0, 3, true, 5).exercises[0])
    }

    @Test fun addSetCopiesLastWorkingSetAndReopens() {
        val base = active(sessionEx("bench", listOf(logged(40.0, 10, true, SetType.WARMUP), logged(80.0, 6, true))))
        val a = base.copy(exercises = listOf(base.exercises[0].copy(completedAt = 99)))
        val next = WorkoutSession.addSet(a, 0)
        val added = next.exercises[0].sets[2]
        assertEquals(SetType.NORMAL, added.type)
        assertEquals(80.0, added.weightKg!!, 0.0)
        assertEquals(6, added.reps)
        assertEquals(false, added.done)
        assertNull(added.completedAt)
        assertNull(next.exercises[0].completedAt)
    }

    @Test fun addSetAfterWarmupsOrOnEmpty() {
        val warm = WorkoutSession.addSet(active(sessionEx("bench", listOf(logged(40.0, 10, false, SetType.WARMUP)))), 0)
        assertEquals(SetType.NORMAL, warm.exercises[0].sets[1].type)
        val empty = WorkoutSession.addSet(active(sessionEx("bench", emptyList())), 0)
        assertEquals(listOf(LoggedSet()), empty.exercises[0].sets)
    }

    @Test fun removingOnlyUndoneSetCompletes() {
        val next = WorkoutSession.removeSet(active(sessionEx("bench", listOf(logged(60.0, 8, true), logged(60.0, 8)))), 0, 1, 42)
        assertEquals(1, next.exercises[0].sets.size)
        assertEquals(42L, next.exercises[0].completedAt)
    }

    @Test fun removesExercise() {
        assertEquals(listOf("b"), WorkoutSession.removeExercise(active(sessionEx("a", emptyList()), sessionEx("b", emptyList())), 0).exercises.map { it.exerciseId })
    }

    @Test fun addsLibraryExercisePrefilledFromLastTime() {
        val ex = Exercise(id = "row", name = "Barbell row", last = ExercisePerformance("w0", "2026-12-10", 1, listOf(logged(50.0, 10, true), logged(55.0, 8, true))))
        val added = WorkoutSession.addExerciseToSession(active(), ex).exercises[0]
        assertEquals("row", added.exerciseId)
        assertEquals(listOf(Triple(50.0, 10, false), Triple(55.0, 8, false)), added.sets.map { Triple(it.weightKg, it.reps, it.done) })
    }

    @Test fun addsNewExerciseWithThreeEmptySets() {
        val added = WorkoutSession.addExerciseToSession(active(), Exercise(id = "row", name = "Barbell row")).exercises[0]
        assertEquals(3, added.sets.size)
        assertTrue(added.sets.all { !it.done && it.weightKg == null })
    }

    @Test fun progressCountsSetsExercisesVolume() {
        val exs = listOf(
            sessionEx("a", listOf(logged(100.0, 5, true), logged(100.0, 5))),
            sessionEx("b", listOf(logged(20.0, 10, true))).copy(completedAt = 5),
        )
        assertEquals(WorkoutSession.Progress(2, 3, 1, 2, 700.0), WorkoutSession.progress(exs))
    }

    @Test fun checklistPutsPendingFirstThenDoneInFinishOrder() {
        val exs = listOf(
            sessionEx("a", emptyList()).copy(completedAt = 20),
            sessionEx("b", emptyList()),
            sessionEx("c", emptyList()).copy(completedAt = 10),
            sessionEx("d", emptyList()),
        )
        assertEquals(listOf(1, 3, 2, 0), WorkoutSession.checklistOrder(exs))
    }

    @Test fun formatsDurations() {
        assertEquals("0:00", WorkoutSession.formatDuration(0))
        assertEquals("1:05", WorkoutSession.formatDuration(65_000))
        assertEquals("1:05:09", WorkoutSession.formatDuration(3_909_000))
        assertEquals("42 min", WorkoutSession.formatDurationShort(42 * 60_000L))
        assertEquals("1 h 5 min", WorkoutSession.formatDurationShort(65 * 60_000L))
        assertEquals("2 h", WorkoutSession.formatDurationShort(120 * 60_000L))
    }

    @Test fun formatsLoggedSetsByKind() {
        assertEquals("80 kg × 8", WorkoutSession.formatLoggedSet(logged(80.0, 8), ExerciseKind.WEIGHT_REPS))
        assertEquals("12 reps", WorkoutSession.formatLoggedSet(logged(null, 12), ExerciseKind.BODYWEIGHT_REPS))
        assertEquals("+10 kg × 12", WorkoutSession.formatLoggedSet(logged(10.0, 12), ExerciseKind.BODYWEIGHT_REPS))
        assertEquals("45 s", WorkoutSession.formatLoggedSet(LoggedSet(seconds = 45), ExerciseKind.DURATION))
        assertEquals("2.5 km", WorkoutSession.formatLoggedSet(LoggedSet(distanceM = 2500.0), ExerciseKind.DISTANCE))
        assertEquals("400 m", WorkoutSession.formatLoggedSet(LoggedSet(distanceM = 400.0), ExerciseKind.DISTANCE))
    }

    private val ws = listOf(
        Workout(id = "a", dateLocal = "2026-12-16"),
        Workout(id = "b", dateLocal = "2026-12-16"),
        Workout(id = "c", dateLocal = "2026-12-10"),
        Workout(id = "d", dateLocal = "2026-11-01"),
    )

    @Test fun filtersByRangeWithTodayIncluded() {
        val today = LocalDate.parse("2026-12-16")
        assertEquals(listOf("a", "b", "c"), WorkoutSession.inRange(ws, 7, today).map { it.id })
        assertEquals(listOf("a", "b", "c"), WorkoutSession.inRange(ws, 30, today).map { it.id })
        assertEquals(listOf("a", "b", "c", "d"), WorkoutSession.inRange(ws, 90, today).map { it.id })
        assertEquals(4, WorkoutSession.inRange(ws, 0, today).size)
    }

    @Test fun groupsByDayNewestFirst() {
        val groups = WorkoutSession.groupByDay(listOf(ws[2], ws[0], ws[1]))
        assertEquals(listOf("2026-12-16" to listOf("a", "b"), "2026-12-10" to listOf("c")), groups.map { (d, l) -> d to l.map { it.id } })
    }

    @Test fun statsOfFinishedWorkout() {
        val w = Workout(exercises = listOf(sessionEx("a", listOf(logged(100.0, 5, true), logged(100.0, 5), logged(20.0, 10, true, SetType.WARMUP)))))
        assertEquals(WorkoutSession.Stats(2, 500.0), WorkoutSession.stats(w))
    }

    private fun routineEx(id: String, weights: List<Double?>) = RoutineExercise(
        exerciseId = id, exerciseName = id, restSeconds = 90,
        sets = weights.map { TargetSet(repsMin = 8, repsMax = 10, weightKg = it) },
    )

    @Test fun routineTargetsCopyDoneWeightsByPosition() {
        val routine = Routine(exercises = listOf(routineEx("bench", listOf(60.0, 60.0, 60.0)), routineEx("fly", listOf(10.0))))
        val workout = Workout(exercises = listOf(sessionEx("bench", listOf(logged(65.0, 8, true), logged(65.0, 8), logged(70.0, 6, true)))))
        val next = WorkoutSession.routineTargetsFromWorkout(routine, workout)!!
        assertEquals(listOf(65.0, 60.0, 70.0), next[0].sets.map { it.weightKg })
        assertEquals(8, next[0].sets[0].repsMin)
        assertSame(routine.exercises[1], next[1])
    }

    @Test fun routineTargetsNullWhenNothingChanges() {
        val routine = Routine(exercises = listOf(routineEx("bench", listOf(60.0))))
        assertNull(WorkoutSession.routineTargetsFromWorkout(routine, Workout(exercises = listOf(sessionEx("bench", listOf(logged(60.0, 8, true)))))))
        assertNull(WorkoutSession.routineTargetsFromWorkout(routine, Workout(exercises = listOf(sessionEx("bench", listOf(logged(80.0, 8)))))))
    }

    @Test fun routineTargetsMergeRepeatedExerciseInSessionOrder() {
        val routine = Routine(exercises = listOf(routineEx("bench", listOf(60.0, 60.0, 60.0))))
        val workout = Workout(exercises = listOf(
            sessionEx("bench", listOf(logged(60.0, 8, true), logged(62.5, 8, true))),
            sessionEx("bench", listOf(logged(65.0, 6, true))),
        ))
        val next = WorkoutSession.routineTargetsFromWorkout(routine, workout)!!
        assertEquals(listOf(60.0, 62.5, 65.0), next[0].sets.map { it.weightKg })
        assertTrue(next[0].sets.all { it.repsMin == 8 && it.repsMax == 10 })
    }
}
