package com.example.calcalc

import com.example.calcalc.data.model.LoggedSet
import com.example.calcalc.data.model.SessionExercise
import com.example.calcalc.data.model.SetType
import com.example.calcalc.data.model.Workout
import com.example.calcalc.domain.ExerciseHistory
import com.example.calcalc.domain.ExerciseHistory.Metric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExerciseHistoryTest {

    private fun set(w: Double?, reps: Int?, done: Boolean = true, type: SetType = SetType.NORMAL) =
        LoggedSet(type = type, weightKg = w, reps = reps, done = done)

    private fun ex(id: String, vararg sets: LoggedSet) = SessionExercise(exerciseId = id, exerciseName = id, sets = sets.toList())

    private val workouts = listOf(
        Workout(id = "w1", dateLocal = "2026-12-01", endedAt = 100, routineName = "Push",
            exercises = listOf(ex("bench", set(40.0, 10, type = SetType.WARMUP), set(80.0, 8), set(85.0, 5)))),
        Workout(id = "w3", dateLocal = "2026-12-10", endedAt = 300, routineName = "Push",
            exercises = listOf(ex("bench", set(90.0, 3)), ex("fly", set(10.0, 12)), ex("bench", set(100.0, 1), set(110.0, 1, done = false)))),
        Workout(id = "w2", dateLocal = "2026-12-05", endedAt = 200, routineName = "Legs",
            exercises = listOf(ex("squat", set(100.0, 5)), ex("bench", set(80.0, 8, done = false)))),
        Workout(id = "w4", dateLocal = "2026-12-10", endedAt = 400, routineName = "Extra",
            exercises = listOf(ex("bench", set(null, 20)))),
    )

    @Test fun entriesNewestFirstMergedAndOnlyDone() {
        val entries = ExerciseHistory.entries(workouts, "bench")
        assertEquals(listOf("w4", "w3", "w1"), entries.map { it.workoutId })
        val w3 = entries[1]
        assertEquals(listOf(90.0, 100.0), w3.sets.map { it.weightKg })
        assertEquals(100.0, w3.topWeightKg!!, 0.0)
        assertEquals(1, w3.topWeightReps)
        assertEquals(100.0, w3.e1rmKg!!, 0.0)
        assertEquals(370.0, w3.volumeKg, 0.0)
        val w1 = entries[2]
        assertEquals(85.0, w1.topWeightKg!!, 0.0)
        assertEquals(101.3, w1.e1rmKg!!, 0.0) // 80×8 beats 85×5 on e1RM
    }

    @Test fun unweightedEntryHasNoTopWeight() {
        val w4 = ExerciseHistory.entries(workouts, "bench").first()
        assertNull(w4.topWeightKg)
        assertNull(w4.e1rmKg)
    }

    @Test fun seriesOnePointPerDayOldestFirst() {
        val entries = ExerciseHistory.entries(workouts, "bench")
        assertEquals(listOf("2026-12-01" to 85.0, "2026-12-10" to 100.0), ExerciseHistory.series(entries, Metric.TOP_WEIGHT))
        assertEquals(listOf("2026-12-01" to 101.3, "2026-12-10" to 100.0), ExerciseHistory.series(entries, Metric.E1RM))
    }
}
