package com.example.calcalc.data.model

/*
 * Workouts data model. Paths, field names and enum strings follow the shared data contract with
 * CalCalc Web (`workouts/data-contract.md`): both apps read and write the same documents.
 *
 *   users/{uid}/exercises/{id}        Exercise
 *   users/{uid}/routines/{id}         Routine
 *   users/{uid}/training/active       ActiveWorkout (absent when no session is running)
 *   users/{uid}/workouts/{id}         Workout
 *
 * Weights are kg, durations seconds, distances metres. These classes are not mapped with
 * Firestore's `toObject`, which throws on an unknown enum string; `WorkoutCodec` parses them by
 * hand so a value written by a newer app falls back to the contract's default instead.
 */

enum class ExerciseKind { WEIGHT_REPS, BODYWEIGHT_REPS, DURATION, DISTANCE }

enum class Equipment { BARBELL, DUMBBELL, MACHINE, CABLE, KETTLEBELL, BAND, BODYWEIGHT, OTHER }

enum class MuscleGroup {
    CHEST, BACK, SHOULDERS, BICEPS, TRICEPS, FOREARMS, CORE, QUADS, HAMSTRINGS, GLUTES, CALVES,
    FULL_BODY, CARDIO, OTHER,
}

enum class SetType { WARMUP, NORMAL, DROP, FAILURE }

/** Trim, lower-case, collapse inner whitespace: how a name is matched to an existing exercise. */
fun nameKey(name: String): String = name.trim().lowercase().replace(Regex("\\s+"), " ")

data class TargetSet(
    val type: SetType = SetType.NORMAL,
    val repsMin: Int? = null,
    val repsMax: Int? = null,
    val weightKg: Double? = null,
    val seconds: Int? = null,
    val distanceM: Double? = null,
    val perSide: Boolean = false,
)

data class LoggedSet(
    val type: SetType = SetType.NORMAL,
    val targetRepsMin: Int? = null,
    val targetRepsMax: Int? = null,
    val weightKg: Double? = null,
    val reps: Int? = null,
    val seconds: Int? = null,
    val distanceM: Double? = null,
    val done: Boolean = false,
    val completedAt: Long? = null,
)

/** The last session's done sets for one exercise, in logged order. */
data class ExercisePerformance(
    val workoutId: String = "",
    val dateLocal: String = "",
    val endedAt: Long = 0L,
    val sets: List<LoggedSet> = emptyList(),
)

/** All-time bests; stays null on the exercise until a weighted working set is logged. */
data class ExerciseBest(
    val maxWeightKg: Double? = null,
    val maxWeightReps: Int? = null,
    val maxWeightDateLocal: String? = null,
    val e1rmKg: Double? = null,
    val e1rmDateLocal: String? = null,
)

data class Exercise(
    val id: String = "",
    val name: String = "",
    val nameKey: String = "",
    val kind: ExerciseKind = ExerciseKind.WEIGHT_REPS,
    val muscleGroup: MuscleGroup? = null,
    val equipment: Equipment? = null,
    val notes: String? = null,
    val gifId: String? = null,
    val gifUpdatedAt: Long? = null,
    val last: ExercisePerformance? = null,
    val best: ExerciseBest? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

data class RoutineExercise(
    val exerciseId: String = "",
    val exerciseName: String = "",
    val restSeconds: Int? = null,
    val supersetGroup: String? = null,
    val notes: String? = null,
    val sets: List<TargetSet> = emptyList(),
)

data class Routine(
    val id: String = "",
    val name: String = "",
    val notes: String? = null,
    val sourceText: String = "",
    val order: Long = 0L,
    val archived: Boolean = false,
    /** Display order only; a session may do them in any order. */
    val exercises: List<RoutineExercise> = emptyList(),
    val lastPerformedAt: Long? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

data class SessionExercise(
    val exerciseId: String = "",
    val exerciseName: String = "",
    val kind: ExerciseKind = ExerciseKind.WEIGHT_REPS,
    val restSeconds: Int? = null,
    val notes: String? = null,
    /** Non-null once the exercise is done; also records the order exercises were really done in. */
    val completedAt: Long? = null,
    val sets: List<LoggedSet> = emptyList(),
)

data class ActiveWorkout(
    val routineId: String? = null,
    val routineName: String = "",
    val dateLocal: String = "",
    val startedAt: Long = 0L,
    val updatedAt: Long = 0L,
    val notes: String? = null,
    val exercises: List<SessionExercise> = emptyList(),
)

data class Workout(
    val id: String = "",
    val routineId: String? = null,
    val routineName: String = "",
    val dateLocal: String = "",
    val startedAt: Long = 0L,
    val endedAt: Long = 0L,
    val notes: String? = null,
    val exerciseIds: List<String> = emptyList(),
    val exercises: List<SessionExercise> = emptyList(),
    val totalVolumeKg: Double = 0.0,
)
