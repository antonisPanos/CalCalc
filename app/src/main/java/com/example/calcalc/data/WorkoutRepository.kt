package com.example.calcalc.data

import com.example.calcalc.data.model.ActiveWorkout
import com.example.calcalc.data.model.Equipment
import com.example.calcalc.data.model.Exercise
import com.example.calcalc.data.model.ExerciseKind
import com.example.calcalc.data.model.MuscleGroup
import com.example.calcalc.data.model.Routine
import com.example.calcalc.data.model.RoutineExercise
import com.example.calcalc.data.model.Workout
import com.example.calcalc.data.model.nameKey
import com.example.calcalc.domain.WorkoutMath
import com.google.firebase.Firebase
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.firestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** What Finish wrote, so the summary can show it before the history listener catches up. */
data class FinishResult(
    val workout: Workout,
    val records: List<WorkoutMath.PersonalRecord>,
)

/** Fields needed to create an exercise; the rest start empty. */
data class NewExerciseInput(
    val name: String,
    val kind: ExerciseKind,
    val muscleGroup: MuscleGroup?,
    val equipment: Equipment?,
)

/** A routine as the editor hands it over; timestamps and `lastPerformedAt` are the repository's job. */
data class RoutineInput(
    val name: String,
    val notes: String?,
    val sourceText: String,
    val order: Long,
    val archived: Boolean,
    val exercises: List<RoutineExercise>,
)

/**
 * Firestore reads and writes for the Workouts section of one signed-in user. Paths, fields and
 * write order follow the shared workouts data contract with the web app, and mirror its
 * `workoutRepository.ts`. Like [UserDataRepository], the Firestore cache is the offline layer.
 */
class WorkoutRepository(
    private val uid: String,
    private val db: FirebaseFirestore = Firebase.firestore,
) {
    private val userDoc: DocumentReference get() = db.collection("users").document(uid)
    private val exercises: CollectionReference get() = userDoc.collection("exercises")
    private val routines: CollectionReference get() = userDoc.collection("routines")
    private val workouts: CollectionReference get() = userDoc.collection("workouts")
    private val activeDoc: DocumentReference get() = userDoc.collection("training").document("active")

    // --- Exercises ---

    /** Every exercise, by name. */
    fun exercisesFlow(): Flow<List<Exercise>> =
        exercises.snapshots().map { snap ->
            snap.documents.map { WorkoutCodec.exercise(it.id, it.data) }.sortedBy { it.name.lowercase() }
        }

    /**
     * Returns an exercise id for every input, keyed by [nameKey]. An existing exercise with the
     * same key is reused; the rest are created in one batch. A reused exercise whose kind, muscle
     * group or equipment differs is updated in the same batch (see [exerciseDetailPatch]).
     */
    suspend fun ensureExercises(
        inputs: List<NewExerciseInput>,
        existing: List<Exercise>,
    ): Map<String, String> {
        val ids = LinkedHashMap<String, String>()
        val byKey = HashMap<String, Exercise>()
        existing.forEach { ex ->
            if (ex.nameKey !in ids) {
                ids[ex.nameKey] = ex.id
                byKey[ex.nameKey] = ex
            }
        }
        val batch = db.batch()
        val now = System.currentTimeMillis()
        var writes = 0
        val patched = HashSet<String>()
        for (input in inputs) {
            val name = input.name.trim()
            val key = nameKey(name)
            if (key.isEmpty()) continue
            val found = byKey[key]
            if (found != null) {
                val patch = if (key in patched) null else exerciseDetailPatch(found, input)
                if (patch != null) {
                    batch.update(exercises.document(found.id), patch + ("updatedAt" to now))
                    patched += key
                    writes++
                }
                continue
            }
            if (key in ids) continue
            val ref = exercises.document()
            batch.set(
                ref,
                WorkoutCodec.serialize(
                    Exercise(
                        name = name,
                        nameKey = key,
                        kind = input.kind,
                        muscleGroup = input.muscleGroup,
                        equipment = input.equipment,
                        createdAt = now,
                        updatedAt = now,
                    )
                ),
            )
            ids[key] = ref.id
            writes++
        }
        if (writes > 0) batch.commit().await()
        return ids
    }

    // --- Routines ---

    /** Every routine, archived ones included, in library order. */
    fun routinesFlow(): Flow<List<Routine>> =
        routines.snapshots().map { snap ->
            snap.documents.map { WorkoutCodec.routine(it.id, it.data) }
                .sortedWith(compareBy<Routine> { it.order }.thenBy { it.createdAt })
        }

    suspend fun routine(id: String): Routine? =
        routines.document(id).get().await()
            .takeIf { it.exists() }
            ?.let { WorkoutCodec.routine(it.id, it.data) }

    /** Creates ([id] null) or replaces a routine, keeping its `createdAt` and `lastPerformedAt`. */
    suspend fun saveRoutine(id: String?, input: RoutineInput): String {
        val now = System.currentTimeMillis()
        val ref = if (id.isNullOrEmpty()) routines.document() else routines.document(id)
        val existing = if (id.isNullOrEmpty()) null else routine(id)
        ref.set(
            WorkoutCodec.serialize(
                Routine(
                    name = input.name.trim(),
                    notes = input.notes,
                    sourceText = input.sourceText,
                    order = input.order,
                    archived = input.archived,
                    exercises = input.exercises,
                    lastPerformedAt = existing?.lastPerformedAt,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now,
                )
            )
        ).await()
        return ref.id
    }

    suspend fun setRoutineArchived(id: String, archived: Boolean) {
        routines.document(id)
            .update(mapOf("archived" to archived, "updatedAt" to System.currentTimeMillis()))
            .await()
    }

    suspend fun deleteRoutine(id: String) {
        routines.document(id).delete().await()
    }

    /** Replaces a routine's exercises ("Update routine targets" after a workout). */
    suspend fun updateRoutineExercises(id: String, exercises: List<RoutineExercise>) {
        routines.document(id).update(
            mapOf(
                "exercises" to exercises.map(WorkoutCodec::serialize),
                "updatedAt" to System.currentTimeMillis(),
            )
        ).await()
    }

    // --- Active session ---

    /** Emits null whenever no session is running. Local writes show up at once (latency compensation). */
    fun activeWorkoutFlow(): Flow<ActiveWorkout?> =
        activeDoc.snapshots().map { snap -> if (snap.exists()) WorkoutCodec.activeWorkout(snap.data) else null }

    /** Starts a session: the only write that creates `training/active`. */
    suspend fun startActiveWorkout(active: ActiveWorkout) {
        activeDoc.set(WorkoutCodec.serialize(active.copy(updatedAt = System.currentTimeMillis()))).await()
    }

    /**
     * Saves an edit of a running session with an update, never a set, so a late edit cannot bring
     * back a session another device already finished or discarded. Not awaited: offline it stays
     * queued, and a rejected update simply disappears from the snapshot.
     */
    fun updateActiveWorkout(active: ActiveWorkout) {
        activeDoc.update(WorkoutCodec.serialize(active.copy(updatedAt = System.currentTimeMillis())))
    }

    suspend fun cancelActiveWorkout() {
        activeDoc.delete().await()
    }

    /**
     * Finishes in the contract's crash-safe order: one batch writes the workout, each exercise's
     * `last` and `best`, and the routine's `lastPerformedAt`; only then is the active doc deleted.
     * Offline the batch never acknowledges, so after [FINISH_ACK_WAIT_MS] the delete is queued
     * behind it (writes are applied in order) instead of leaving Finish spinning at the gym.
     */
    suspend fun finishWorkout(
        active: ActiveWorkout,
        exercisesById: Map<String, Exercise>,
        endedAt: Long = System.currentTimeMillis(),
    ): FinishResult {
        val ref = workouts.document()
        val workout = WorkoutMath.buildWorkout(active, endedAt).copy(id = ref.id)
        val batch = db.batch()
        batch.set(ref, WorkoutCodec.serialize(workout))

        val storedBest = exercisesById.mapValues { it.value.best }
        val updates = WorkoutMath.exerciseUpdatesAtFinish(active.exercises, storedBest, ref.id, workout.dateLocal, endedAt)
        updates.forEach { update ->
            batch.update(
                exercises.document(update.exerciseId),
                mapOf(
                    "last" to WorkoutCodec.serialize(update.last),
                    "best" to WorkoutCodec.serialize(update.best),
                    "updatedAt" to endedAt,
                ),
            )
        }
        active.routineId?.let { routineId ->
            val exists = runCatching { routines.document(routineId).get().await().exists() }.getOrDefault(false)
            if (exists) batch.update(routines.document(routineId), "lastPerformedAt", endedAt)
        }

        val commit = batch.commit()
        withTimeoutOrNull(FINISH_ACK_WAIT_MS) { commit.await() }
        // A quick server rejection surfaces above and keeps the session; anything else is queued.
        activeDoc.delete()
        return FinishResult(workout, updates.flatMap { it.records })
    }

    // --- History ---

    fun recentWorkouts(limit: Long = 400): Flow<List<Workout>> =
        workouts.orderBy("endedAt", Query.Direction.DESCENDING)
            .limit(limit)
            .snapshots()
            .map { snap -> snap.documents.map { WorkoutCodec.workout(it.id, it.data) } }

    suspend fun deleteWorkout(id: String) {
        workouts.document(id).delete().await()
    }

    companion object {
        const val FINISH_ACK_WAIT_MS = 4_000L

        /**
         * Fields to change on an existing exercise when a routine draft describes it differently.
         * `kind` always follows the draft; muscle group and equipment only when the draft names
         * one. Null when nothing changes. Same rule as the web app.
         */
        fun exerciseDetailPatch(existing: Exercise, input: NewExerciseInput): Map<String, Any?>? {
            val patch = LinkedHashMap<String, Any?>()
            if (input.kind != existing.kind) patch["kind"] = input.kind.name
            if (input.muscleGroup != null && input.muscleGroup != existing.muscleGroup) {
                patch["muscleGroup"] = input.muscleGroup.name
            }
            if (input.equipment != null && input.equipment != existing.equipment) {
                patch["equipment"] = input.equipment.name
            }
            return patch.ifEmpty { null }
        }
    }
}
