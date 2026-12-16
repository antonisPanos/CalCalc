package com.example.calcalc.domain

import com.example.calcalc.data.model.ActiveWorkout
import com.example.calcalc.data.model.Exercise
import com.example.calcalc.data.model.ExerciseBest
import com.example.calcalc.data.model.ExerciseKind
import com.example.calcalc.data.model.ExercisePerformance
import com.example.calcalc.data.model.LoggedSet
import com.example.calcalc.data.model.Routine
import com.example.calcalc.data.model.RoutineExercise
import com.example.calcalc.data.model.SessionExercise
import com.example.calcalc.data.model.SetType
import com.example.calcalc.data.model.TargetSet
import com.example.calcalc.data.model.Workout
import kotlin.math.roundToLong

/**
 * Pure workout maths. Mirrors the web app's `workoutMath.ts`; both share the test cases in the
 * workouts data contract (volume, Epley 1RM, best tracking).
 */
object WorkoutMath {

    fun roundTo1(value: Double): Double = (value * 10).roundToLong() / 10.0

    /** A set counts toward volume and bests only when it is done and not a warm-up. */
    fun isWorkingSet(set: LoggedSet): Boolean = set.done && set.type != SetType.WARMUP

    /** weight × reps for done, non-warm-up sets that have both numbers; otherwise 0. */
    fun setVolumeKg(set: LoggedSet): Double {
        if (!isWorkingSet(set)) return 0.0
        val weight = set.weightKg ?: return 0.0
        val reps = set.reps ?: return 0.0
        if (weight <= 0 || reps <= 0) return 0.0
        return weight * reps
    }

    fun exerciseVolumeKg(exercise: SessionExercise): Double = exercise.sets.sumOf(::setVolumeKg)

    /** Total volume over every exercise, rounded to 0.1 kg. */
    fun totalVolumeKg(exercises: List<SessionExercise>): Double = roundTo1(exercises.sumOf(::exerciseVolumeKg))

    /** Null without a positive weight and reps; the weight for a single; else Epley, to 0.1 kg. */
    fun estimatedOneRepMaxKg(weightKg: Double?, reps: Int?): Double? {
        if (weightKg == null || weightKg <= 0 || reps == null || reps <= 0) return null
        if (reps == 1) return roundTo1(weightKg)
        return roundTo1(weightKg * (1 + reps / 30.0))
    }

    fun allSetsDone(exercise: SessionExercise): Boolean =
        exercise.sets.isNotEmpty() && exercise.sets.all { it.done }

    /** What gets stored as `exercise.last`, or null if nothing was done. */
    fun performanceFromSession(
        workoutId: String,
        dateLocal: String,
        endedAt: Long,
        exercise: SessionExercise,
    ): ExercisePerformance? {
        val sets = exercise.sets.filter { it.done }
        if (sets.isEmpty()) return null
        return ExercisePerformance(workoutId, dateLocal, endedAt, sets)
    }

    /**
     * Folds a session's working sets into the previous bests. A strictly greater value wins;
     * ties keep the older record.
     */
    fun mergeBest(previous: ExerciseBest?, exercise: SessionExercise, dateLocal: String): ExerciseBest {
        var best = previous ?: ExerciseBest()
        for (set in exercise.sets) {
            val weight = set.weightKg
            if (!isWorkingSet(set) || weight == null || weight <= 0) continue
            val reps = set.reps?.takeIf { it > 0 }
            if (best.maxWeightKg == null || weight > best.maxWeightKg!!) {
                best = best.copy(maxWeightKg = weight, maxWeightReps = reps, maxWeightDateLocal = dateLocal)
            }
            val e1rm = estimatedOneRepMaxKg(weight, reps)
            if (e1rm != null && (best.e1rmKg == null || e1rm > best.e1rmKg!!)) {
                best = best.copy(e1rmKg = e1rm, e1rmDateLocal = dateLocal)
            }
        }
        return best
    }

    fun isEmptyBest(best: ExerciseBest?): Boolean = best == null || (best.maxWeightKg == null && best.e1rmKg == null)

    enum class RecordKind { MAX_WEIGHT, E1RM }

    data class PersonalRecord(
        val exerciseId: String,
        val exerciseName: String,
        val kind: RecordKind,
        val valueKg: Double,
    )

    /** New records set in this session, compared with the bests stored before it. */
    fun personalRecords(exercise: SessionExercise, previous: ExerciseBest?, dateLocal: String): List<PersonalRecord> {
        val next = mergeBest(previous, exercise, dateLocal)
        return buildList {
            val maxW = next.maxWeightKg
            if (maxW != null && (previous?.maxWeightKg == null || maxW > previous.maxWeightKg)) {
                add(PersonalRecord(exercise.exerciseId, exercise.exerciseName, RecordKind.MAX_WEIGHT, maxW))
            }
            val e1rm = next.e1rmKg
            if (e1rm != null && (previous?.e1rmKg == null || e1rm > previous.e1rmKg)) {
                add(PersonalRecord(exercise.exerciseId, exercise.exerciseName, RecordKind.E1RM, e1rm))
            }
        }
    }

    /**
     * The set from last time shown beside set [index] (the "Previous" column). Matches by
     * position among last time's done sets of the same warm-up-ness.
     */
    fun previousSetFor(last: ExercisePerformance?, sets: List<LoggedSet>, index: Int): LoggedSet? {
        if (last == null || last.sets.isEmpty()) return null
        val current = sets.getOrNull(index) ?: return null
        val isWarmup = current.type == SetType.WARMUP
        val position = sets.take(index).count { (it.type == SetType.WARMUP) == isWarmup }
        return last.sets.filter { (it.type == SetType.WARMUP) == isWarmup }.getOrNull(position)
    }

    private fun loggedFromTarget(target: TargetSet) = LoggedSet(
        type = target.type,
        targetRepsMin = target.repsMin,
        targetRepsMax = target.repsMax,
        weightKg = target.weightKg,
        reps = target.repsMax ?: target.repsMin,
        seconds = target.seconds,
        distanceM = target.distanceM,
    )

    /** Session sets prefilled from the last time in any routine, falling back to the routine's target. */
    fun prefillSets(routineExercise: RoutineExercise, exercise: Exercise?): List<LoggedSet> {
        val sets = routineExercise.sets.map(::loggedFromTarget)
        val last = exercise?.last
        return sets.mapIndexed { index, set ->
            val prev = previousSetFor(last, sets, index) ?: return@mapIndexed set
            set.copy(
                weightKg = prev.weightKg ?: set.weightKg,
                reps = prev.reps ?: set.reps,
                seconds = prev.seconds ?: set.seconds,
                distanceM = prev.distanceM ?: set.distanceM,
            )
        }
    }

    fun startWorkoutFromRoutine(
        routine: Routine,
        exercisesById: Map<String, Exercise>,
        now: Long,
        dateLocal: String,
    ): ActiveWorkout = ActiveWorkout(
        routineId = routine.id,
        routineName = routine.name,
        dateLocal = dateLocal,
        startedAt = now,
        updatedAt = now,
        exercises = routine.exercises.map { re ->
            val exercise = exercisesById[re.exerciseId]
            SessionExercise(
                exerciseId = re.exerciseId,
                exerciseName = re.exerciseName,
                kind = exercise?.kind ?: ExerciseKind.WEIGHT_REPS,
                restSeconds = re.restSeconds,
                notes = re.notes,
                sets = prefillSets(re, exercise),
            )
        },
    )

    fun distinctExerciseIds(exercises: List<SessionExercise>): List<String> =
        exercises.map { it.exerciseId }.filter { it.isNotEmpty() }.distinct()

    /** The workout document written at Finish. All sets are kept as logged. */
    fun buildWorkout(active: ActiveWorkout, endedAt: Long): Workout = Workout(
        routineId = active.routineId,
        routineName = active.routineName,
        dateLocal = active.dateLocal,
        startedAt = active.startedAt,
        endedAt = endedAt,
        notes = active.notes,
        exerciseIds = distinctExerciseIds(active.exercises),
        exercises = active.exercises,
        totalVolumeKg = totalVolumeKg(active.exercises),
    )

    data class ExerciseFinishUpdate(
        val exerciseId: String,
        val last: ExercisePerformance,
        /** Null until a done, non-warm-up set with a weight has ever been logged. */
        val best: ExerciseBest?,
        val records: List<PersonalRecord>,
    )

    /**
     * The `last` / `best` writes for a finished session. Instances of the same exercise are
     * merged in session order first, so no done set is lost. Only exercises in [storedBestById]
     * (i.e. that still exist) are updated.
     */
    fun exerciseUpdatesAtFinish(
        exercises: List<SessionExercise>,
        storedBestById: Map<String, ExerciseBest?>,
        workoutId: String,
        dateLocal: String,
        endedAt: Long,
    ): List<ExerciseFinishUpdate> {
        val merged = LinkedHashMap<String, SessionExercise>()
        for (ex in exercises) {
            if (ex.exerciseId.isEmpty() || !storedBestById.containsKey(ex.exerciseId)) continue
            val existing = merged[ex.exerciseId]
            merged[ex.exerciseId] = existing?.copy(sets = existing.sets + ex.sets) ?: ex
        }
        return merged.mapNotNull { (id, ex) ->
            val last = performanceFromSession(workoutId, dateLocal, endedAt, ex) ?: return@mapNotNull null
            val stored = storedBestById[id]
            val best = mergeBest(stored, ex, dateLocal)
            ExerciseFinishUpdate(
                exerciseId = id,
                last = last,
                best = if (isEmptyBest(best)) null else best,
                records = personalRecords(ex, stored, dateLocal),
            )
        }
    }
}
