package com.example.calcalc.data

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
import kotlin.math.roundToInt

/**
 * Hand-written Firestore mapping for the workouts documents, mirroring the web app's
 * `workoutParsing.ts`. Parsers accept a raw `Map` (what `DocumentSnapshot.getData()` returns) and
 * never throw: a missing or wrong-typed field falls back to its default, and an unknown enum
 * string uses the fallback the shared contract names. Serializers write every optional field as
 * an explicit null, as the contract requires.
 *
 * Numbers may arrive as Long or Double: the web app writes whole numbers as integers.
 */
object WorkoutCodec {

    // --- Field readers ---

    private fun Any?.asMap(): Map<String, Any?> =
        (this as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v } ?: emptyMap()

    private fun Any?.asList(): List<Any?> = this as? List<*> ?: emptyList()

    private fun Any?.str(fallback: String = ""): String = this as? String ?: fallback

    private fun Any?.strOrNull(): String? = this as? String

    private fun Any?.numOrNull(): Double? =
        (this as? Number)?.toDouble()?.takeIf { it.isFinite() }

    private fun Any?.intOrNull(): Int? = numOrNull()?.roundToInt()

    private fun Any?.longOrNull(): Long? = numOrNull()?.toLong()

    private fun Any?.long(fallback: Long = 0L): Long = longOrNull() ?: fallback

    private fun Any?.bool(fallback: Boolean = false): Boolean = this as? Boolean ?: fallback

    private inline fun <reified E : Enum<E>> Any?.enumOrNull(): E? =
        (this as? String)?.let { value -> enumValues<E>().firstOrNull { it.name == value } }

    fun exerciseKind(raw: Any?): ExerciseKind = raw.enumOrNull<ExerciseKind>() ?: ExerciseKind.WEIGHT_REPS
    fun equipment(raw: Any?): Equipment? = raw.enumOrNull<Equipment>()
    fun muscleGroup(raw: Any?): MuscleGroup? = raw.enumOrNull<MuscleGroup>()
    fun setType(raw: Any?): SetType = raw.enumOrNull<SetType>() ?: SetType.NORMAL

    // --- Parsers ---

    fun targetSet(raw: Any?): TargetSet {
        val r = raw.asMap()
        return TargetSet(
            type = setType(r["type"]),
            repsMin = r["repsMin"].intOrNull(),
            repsMax = r["repsMax"].intOrNull(),
            weightKg = r["weightKg"].numOrNull(),
            seconds = r["seconds"].intOrNull(),
            distanceM = r["distanceM"].numOrNull(),
            perSide = r["perSide"].bool(),
        )
    }

    fun loggedSet(raw: Any?): LoggedSet {
        val r = raw.asMap()
        return LoggedSet(
            type = setType(r["type"]),
            targetRepsMin = r["targetRepsMin"].intOrNull(),
            targetRepsMax = r["targetRepsMax"].intOrNull(),
            weightKg = r["weightKg"].numOrNull(),
            reps = r["reps"].intOrNull(),
            seconds = r["seconds"].intOrNull(),
            distanceM = r["distanceM"].numOrNull(),
            done = r["done"].bool(),
            completedAt = r["completedAt"].longOrNull(),
        )
    }

    private fun performance(raw: Any?): ExercisePerformance? {
        if (raw !is Map<*, *>) return null
        val r = raw.asMap()
        return ExercisePerformance(
            workoutId = r["workoutId"].str(),
            dateLocal = r["dateLocal"].str(),
            endedAt = r["endedAt"].long(),
            sets = r["sets"].asList().map(::loggedSet),
        )
    }

    private fun best(raw: Any?): ExerciseBest? {
        if (raw !is Map<*, *>) return null
        val r = raw.asMap()
        return ExerciseBest(
            maxWeightKg = r["maxWeightKg"].numOrNull(),
            maxWeightReps = r["maxWeightReps"].intOrNull(),
            maxWeightDateLocal = r["maxWeightDateLocal"].strOrNull(),
            e1rmKg = r["e1rmKg"].numOrNull(),
            e1rmDateLocal = r["e1rmDateLocal"].strOrNull(),
        )
    }

    fun exercise(id: String, data: Map<String, Any?>?): Exercise {
        val r = data.asMap()
        val name = r["name"].str()
        return Exercise(
            id = id,
            name = name,
            nameKey = r["nameKey"].str(nameKey(name)),
            kind = exerciseKind(r["kind"]),
            muscleGroup = muscleGroup(r["muscleGroup"]),
            equipment = equipment(r["equipment"]),
            notes = r["notes"].strOrNull(),
            gifId = r["gifId"].strOrNull(),
            gifUpdatedAt = r["gifUpdatedAt"].longOrNull(),
            last = performance(r["last"]),
            best = best(r["best"]),
            createdAt = r["createdAt"].long(),
            updatedAt = r["updatedAt"].long(),
        )
    }

    fun routineExercise(raw: Any?): RoutineExercise {
        val r = raw.asMap()
        return RoutineExercise(
            exerciseId = r["exerciseId"].str(),
            exerciseName = r["exerciseName"].str(),
            restSeconds = r["restSeconds"].intOrNull(),
            supersetGroup = r["supersetGroup"].strOrNull(),
            notes = r["notes"].strOrNull(),
            sets = r["sets"].asList().map(::targetSet),
        )
    }

    fun routine(id: String, data: Map<String, Any?>?): Routine {
        val r = data.asMap()
        return Routine(
            id = id,
            name = r["name"].str(),
            notes = r["notes"].strOrNull(),
            sourceText = r["sourceText"].str(),
            order = r["order"].long(),
            archived = r["archived"].bool(),
            exercises = r["exercises"].asList().map(::routineExercise),
            lastPerformedAt = r["lastPerformedAt"].longOrNull(),
            createdAt = r["createdAt"].long(),
            updatedAt = r["updatedAt"].long(),
        )
    }

    fun sessionExercise(raw: Any?): SessionExercise {
        val r = raw.asMap()
        return SessionExercise(
            exerciseId = r["exerciseId"].str(),
            exerciseName = r["exerciseName"].str(),
            kind = exerciseKind(r["kind"]),
            restSeconds = r["restSeconds"].intOrNull(),
            notes = r["notes"].strOrNull(),
            completedAt = r["completedAt"].longOrNull(),
            sets = r["sets"].asList().map(::loggedSet),
        )
    }

    /** Null when the document is missing or has no start time: there is no session. */
    fun activeWorkout(data: Map<String, Any?>?): ActiveWorkout? {
        if (data == null) return null
        val startedAt = data["startedAt"].long()
        if (startedAt <= 0L) return null
        return ActiveWorkout(
            routineId = data["routineId"].strOrNull(),
            routineName = data["routineName"].str(),
            dateLocal = data["dateLocal"].str(),
            startedAt = startedAt,
            updatedAt = data["updatedAt"].long(startedAt),
            notes = data["notes"].strOrNull(),
            exercises = data["exercises"].asList().map(::sessionExercise),
        )
    }

    fun workout(id: String, data: Map<String, Any?>?): Workout {
        val r = data.asMap()
        val exercises = r["exercises"].asList().map(::sessionExercise)
        val ids = r["exerciseIds"].asList().filterIsInstance<String>()
        return Workout(
            id = id,
            routineId = r["routineId"].strOrNull(),
            routineName = r["routineName"].str(),
            dateLocal = r["dateLocal"].str(),
            startedAt = r["startedAt"].long(),
            endedAt = r["endedAt"].long(),
            notes = r["notes"].strOrNull(),
            exerciseIds = ids.ifEmpty { exercises.map { it.exerciseId }.filter { it.isNotEmpty() }.distinct() },
            exercises = exercises,
            totalVolumeKg = r["totalVolumeKg"].numOrNull() ?: 0.0,
        )
    }

    // --- Serializers: exact document bodies, no `id` field, nulls explicit ---

    fun serialize(s: TargetSet): Map<String, Any?> = mapOf(
        "type" to s.type.name,
        "repsMin" to s.repsMin,
        "repsMax" to s.repsMax,
        "weightKg" to s.weightKg,
        "seconds" to s.seconds,
        "distanceM" to s.distanceM,
        "perSide" to s.perSide,
    )

    fun serialize(s: LoggedSet): Map<String, Any?> = mapOf(
        "type" to s.type.name,
        "targetRepsMin" to s.targetRepsMin,
        "targetRepsMax" to s.targetRepsMax,
        "weightKg" to s.weightKg,
        "reps" to s.reps,
        "seconds" to s.seconds,
        "distanceM" to s.distanceM,
        "done" to s.done,
        "completedAt" to s.completedAt,
    )

    fun serialize(p: ExercisePerformance?): Map<String, Any?>? = p?.let {
        mapOf(
            "workoutId" to it.workoutId,
            "dateLocal" to it.dateLocal,
            "endedAt" to it.endedAt,
            "sets" to it.sets.map(::serialize),
        )
    }

    fun serialize(b: ExerciseBest?): Map<String, Any?>? = b?.let {
        mapOf(
            "maxWeightKg" to it.maxWeightKg,
            "maxWeightReps" to it.maxWeightReps,
            "maxWeightDateLocal" to it.maxWeightDateLocal,
            "e1rmKg" to it.e1rmKg,
            "e1rmDateLocal" to it.e1rmDateLocal,
        )
    }

    fun serialize(e: Exercise): Map<String, Any?> = mapOf(
        "name" to e.name,
        "nameKey" to e.nameKey,
        "kind" to e.kind.name,
        "muscleGroup" to e.muscleGroup?.name,
        "equipment" to e.equipment?.name,
        "notes" to e.notes,
        "gifId" to e.gifId,
        "gifUpdatedAt" to e.gifUpdatedAt,
        "last" to serialize(e.last),
        "best" to serialize(e.best),
        "createdAt" to e.createdAt,
        "updatedAt" to e.updatedAt,
    )

    fun serialize(re: RoutineExercise): Map<String, Any?> = mapOf(
        "exerciseId" to re.exerciseId,
        "exerciseName" to re.exerciseName,
        "restSeconds" to re.restSeconds,
        "supersetGroup" to re.supersetGroup,
        "notes" to re.notes,
        "sets" to re.sets.map(::serialize),
    )

    fun serialize(r: Routine): Map<String, Any?> = mapOf(
        "name" to r.name,
        "notes" to r.notes,
        "sourceText" to r.sourceText,
        "order" to r.order,
        "archived" to r.archived,
        "exercises" to r.exercises.map(::serialize),
        "lastPerformedAt" to r.lastPerformedAt,
        "createdAt" to r.createdAt,
        "updatedAt" to r.updatedAt,
    )

    fun serialize(e: SessionExercise): Map<String, Any?> = mapOf(
        "exerciseId" to e.exerciseId,
        "exerciseName" to e.exerciseName,
        "kind" to e.kind.name,
        "restSeconds" to e.restSeconds,
        "notes" to e.notes,
        "completedAt" to e.completedAt,
        "sets" to e.sets.map(::serialize),
    )

    fun serialize(a: ActiveWorkout): Map<String, Any?> = mapOf(
        "routineId" to a.routineId,
        "routineName" to a.routineName,
        "dateLocal" to a.dateLocal,
        "startedAt" to a.startedAt,
        "updatedAt" to a.updatedAt,
        "notes" to a.notes,
        "exercises" to a.exercises.map(::serialize),
    )

    fun serialize(w: Workout): Map<String, Any?> = mapOf(
        "routineId" to w.routineId,
        "routineName" to w.routineName,
        "dateLocal" to w.dateLocal,
        "startedAt" to w.startedAt,
        "endedAt" to w.endedAt,
        "notes" to w.notes,
        "exerciseIds" to w.exerciseIds,
        "exercises" to w.exercises.map(::serialize),
        "totalVolumeKg" to w.totalVolumeKg,
    )
}
