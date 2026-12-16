package com.example.calcalc.domain

import com.example.calcalc.data.model.LoggedSet
import com.example.calcalc.data.model.Workout

/**
 * One exercise across finished workouts, built from the logged sets (no extra index or
 * collection: it reads the same recent workouts the journal already loads).
 */
object ExerciseHistory {

    data class Entry(
        val workoutId: String,
        val dateLocal: String,
        val endedAt: Long,
        val routineName: String,
        /** Done sets only, every instance of the exercise in that workout merged in order. */
        val sets: List<LoggedSet>,
        /** Heaviest done, non-warm-up set with a weight; null for unweighted work. */
        val topWeightKg: Double?,
        val topWeightReps: Int?,
        val e1rmKg: Double?,
        val volumeKg: Double,
    )

    enum class Metric { TOP_WEIGHT, E1RM }

    /** Newest first. Workouts where the exercise had no done set are left out. */
    fun entries(workouts: List<Workout>, exerciseId: String): List<Entry> =
        workouts
            .filter { w -> w.exercises.any { it.exerciseId == exerciseId } }
            .sortedByDescending { it.endedAt }
            .mapNotNull { w ->
                val sets = w.exercises.filter { it.exerciseId == exerciseId }.flatMap { ex -> ex.sets.filter { it.done } }
                if (sets.isEmpty()) return@mapNotNull null
                val working = sets.filter { WorkoutMath.isWorkingSet(it) && (it.weightKg ?: 0.0) > 0 }
                val top = working.maxByOrNull { it.weightKg!! }
                Entry(
                    workoutId = w.id,
                    dateLocal = w.dateLocal,
                    endedAt = w.endedAt,
                    routineName = w.routineName,
                    sets = sets,
                    topWeightKg = top?.weightKg,
                    topWeightReps = top?.reps,
                    e1rmKg = working.mapNotNull { WorkoutMath.estimatedOneRepMaxKg(it.weightKg, it.reps) }.maxOrNull(),
                    volumeKg = WorkoutMath.roundTo1(sets.sumOf(WorkoutMath::setVolumeKg)),
                )
            }

    /** One point per day (the day's best), oldest first; days without a value are skipped. */
    fun series(entries: List<Entry>, metric: Metric): List<Pair<String, Double>> =
        entries
            .mapNotNull { e ->
                val v = when (metric) {
                    Metric.TOP_WEIGHT -> e.topWeightKg
                    Metric.E1RM -> e.e1rmKg
                } ?: return@mapNotNull null
                e.dateLocal to v
            }
            .groupBy({ it.first }, { it.second })
            .map { (day, values) -> day to values.max() }
            .sortedBy { it.first }
}
