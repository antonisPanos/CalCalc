package com.example.calcalc.domain

import com.example.calcalc.data.model.ActiveWorkout
import com.example.calcalc.data.model.Exercise
import com.example.calcalc.data.model.ExerciseKind
import com.example.calcalc.data.model.LoggedSet
import com.example.calcalc.data.model.Routine
import com.example.calcalc.data.model.RoutineExercise
import com.example.calcalc.data.model.SessionExercise
import com.example.calcalc.data.model.SetType
import com.example.calcalc.data.model.TargetSet
import com.example.calcalc.data.model.Workout
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Pure edits of the live session and helpers for the workout journal. Mirrors the web app's
 * `workoutSession.ts`; every function returns a new value.
 */
object WorkoutSession {

    const val DEFAULT_REST_SECONDS = 90

    /** An exercise is done (`completedAt` set) once it has sets and every one is ticked. */
    private fun withCompletion(exercise: SessionExercise, now: Long): SessionExercise =
        if (exercise.sets.isNotEmpty() && exercise.sets.all { it.done }) {
            exercise.copy(completedAt = exercise.completedAt ?: now)
        } else {
            exercise.copy(completedAt = null)
        }

    private fun ActiveWorkout.replace(index: Int, change: (SessionExercise) -> SessionExercise): ActiveWorkout {
        if (index !in exercises.indices) return this
        return copy(exercises = exercises.toMutableList().apply { set(index, change(get(index))) })
    }

    fun setSetDone(active: ActiveWorkout, exIndex: Int, setIndex: Int, done: Boolean, now: Long): ActiveWorkout =
        active.replace(exIndex) { ex ->
            if (setIndex !in ex.sets.indices) return@replace ex
            val sets = ex.sets.toMutableList()
            sets[setIndex] = sets[setIndex].copy(done = done, completedAt = if (done) now else null)
            withCompletion(ex.copy(sets = sets), now)
        }

    fun patchSet(active: ActiveWorkout, exIndex: Int, setIndex: Int, change: (LoggedSet) -> LoggedSet): ActiveWorkout =
        active.replace(exIndex) { ex ->
            if (setIndex !in ex.sets.indices) return@replace ex
            ex.copy(sets = ex.sets.toMutableList().apply { set(setIndex, change(get(setIndex))) })
        }

    /** Adds a set copying the last working set's values, not yet done. */
    fun addSet(active: ActiveWorkout, exIndex: Int): ActiveWorkout =
        active.replace(exIndex) { ex ->
            val template = ex.sets.lastOrNull { it.type != SetType.WARMUP } ?: ex.sets.lastOrNull()
            val next = template?.copy(
                type = if (template.type == SetType.WARMUP) SetType.NORMAL else template.type,
                done = false,
                completedAt = null,
            ) ?: LoggedSet()
            ex.copy(sets = ex.sets + next, completedAt = null)
        }

    fun removeSet(active: ActiveWorkout, exIndex: Int, setIndex: Int, now: Long): ActiveWorkout =
        active.replace(exIndex) { ex ->
            if (setIndex !in ex.sets.indices) return@replace ex
            withCompletion(ex.copy(sets = ex.sets.filterIndexed { i, _ -> i != setIndex }), now)
        }

    fun removeExercise(active: ActiveWorkout, exIndex: Int): ActiveWorkout =
        if (exIndex !in active.exercises.indices) active
        else active.copy(exercises = active.exercises.filterIndexed { i, _ -> i != exIndex })

    fun setExerciseNotes(active: ActiveWorkout, exIndex: Int, notes: String?): ActiveWorkout =
        active.replace(exIndex) { it.copy(notes = notes?.takeIf { n -> n.isNotBlank() }) }

    /** Adds a library exercise: sets shaped like last time when there is one, else three empty sets. */
    fun addExerciseToSession(active: ActiveWorkout, exercise: Exercise): ActiveWorkout {
        val template = RoutineExercise(
            exerciseId = exercise.id,
            exerciseName = exercise.name,
            restSeconds = DEFAULT_REST_SECONDS,
            sets = exercise.last?.sets?.map {
                TargetSet(type = it.type, repsMin = it.targetRepsMin, repsMax = it.targetRepsMax)
            } ?: List(3) { TargetSet() },
        )
        val added = SessionExercise(
            exerciseId = exercise.id,
            exerciseName = exercise.name,
            kind = exercise.kind,
            restSeconds = DEFAULT_REST_SECONDS,
            sets = WorkoutMath.prefillSets(template, exercise),
        )
        return active.copy(exercises = active.exercises + added)
    }

    data class Progress(
        val doneSets: Int,
        val totalSets: Int,
        val doneExercises: Int,
        val totalExercises: Int,
        val volumeKg: Double,
    )

    fun progress(exercises: List<SessionExercise>): Progress = Progress(
        doneSets = exercises.sumOf { ex -> ex.sets.count { it.done } },
        totalSets = exercises.sumOf { it.sets.size },
        doneExercises = exercises.count { it.completedAt != null },
        totalExercises = exercises.size,
        volumeKg = WorkoutMath.totalVolumeKg(exercises),
    )

    /**
     * Display order for the checklist: exercises still to do keep routine order on top; done
     * ones follow in the order they were finished. Returns indices into [exercises].
     */
    fun checklistOrder(exercises: List<SessionExercise>): List<Int> {
        val pending = exercises.indices.filter { exercises[it].completedAt == null }
        val done = exercises.indices.filter { exercises[it].completedAt != null }.sortedBy { exercises[it].completedAt }
        return pending + done
    }

    /** "1:05:09" or "12:04". */
    fun formatDuration(ms: Long): String {
        val total = maxOf(0L, ms / 1000)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** "1 h 5 min" or "42 min". */
    fun formatDurationShort(ms: Long): String {
        val minutes = maxOf(0L, (ms / 60_000.0).roundToLong())
        if (minutes < 60) return "$minutes min"
        val h = minutes / 60
        val m = minutes % 60
        return if (m == 0L) "$h h" else "$h h $m min"
    }

    fun formatVolume(kg: Double): String = "${NumberFormat.getIntegerInstance(Locale.US).format(kg.roundToLong())} kg"

    private fun num(n: Double): String = RoutineDrafts.trimNum(n)

    /** "80 kg × 8", "12 reps", "45 s", "2.5 km". Same text as web. */
    fun formatLoggedSet(set: LoggedSet, kind: ExerciseKind): String {
        when (kind) {
            ExerciseKind.DURATION -> return set.seconds?.let { "$it s" } ?: "–"
            ExerciseKind.DISTANCE -> {
                val d = set.distanceM ?: return "–"
                return if (d >= 1000) "${num((d / 10).roundToLong() / 100.0)} km" else "${num(d)} m"
            }
            else -> Unit
        }
        val reps = set.reps?.toString() ?: "–"
        val weight = set.weightKg
        if (weight != null && weight > 0) {
            return if (kind == ExerciseKind.BODYWEIGHT_REPS) "+${num(weight)} kg × $reps" else "${num(weight)} kg × $reps"
        }
        return if (kind == ExerciseKind.WEIGHT_REPS) "– × $reps" else "$reps reps"
    }

    /** Workouts whose day is within the last [days] days, today included; 0 keeps all. */
    fun inRange(workouts: List<Workout>, days: Int, today: LocalDate): List<Workout> {
        if (days == 0) return workouts
        val first = today.minusDays((days - 1).toLong())
        return workouts.filter { w ->
            val date = runCatching { LocalDate.parse(w.dateLocal) }.getOrNull() ?: return@filter false
            !date.isBefore(first) && !date.isAfter(today)
        }
    }

    /** Groups by day, newest day first, keeping their order within a day. */
    fun groupByDay(workouts: List<Workout>): List<Pair<String, List<Workout>>> =
        workouts.groupBy { it.dateLocal }.toList().sortedByDescending { it.first }

    data class Stats(val doneSets: Int, val volumeKg: Double)

    fun stats(workout: Workout): Stats {
        var done = 0
        var volume = 0.0
        workout.exercises.forEach { ex ->
            ex.sets.filter { it.done }.forEach { s ->
                done++
                volume += WorkoutMath.setVolumeKg(s)
            }
        }
        return Stats(done, WorkoutMath.roundTo1(volume))
    }

    /**
     * Routine exercises with target weight, time or distance taken from what was done, for
     * "Update routine targets". Reps are not copied. Null when nothing changes. Same as web.
     */
    fun routineTargetsFromWorkout(routine: Routine, workout: Workout): List<RoutineExercise>? {
        val loggedById = LinkedHashMap<String, MutableList<LoggedSet>>()
        workout.exercises.forEach { loggedById.getOrPut(it.exerciseId) { mutableListOf() } += it.sets }
        var changed = false
        val exercises = routine.exercises.map { re ->
            val logged = loggedById[re.exerciseId]
            if (logged == null || logged.none { it.done }) return@map re
            re.copy(sets = re.sets.mapIndexed { i, target ->
                val s = logged.getOrNull(i)
                if (s == null || !s.done) return@mapIndexed target
                val next = target.copy(
                    weightKg = s.weightKg ?: target.weightKg,
                    seconds = s.seconds ?: target.seconds,
                    distanceM = s.distanceM ?: target.distanceM,
                )
                if (next != target) changed = true
                next
            })
        }
        return if (changed) exercises else null
    }
}
