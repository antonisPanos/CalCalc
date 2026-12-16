package com.example.calcalc.domain

import com.example.calcalc.ai.ParsedExercise
import com.example.calcalc.ai.ParsedRoutine
import com.example.calcalc.ai.ParsedSet
import com.example.calcalc.ai.RoutineParse
import com.example.calcalc.ai.RoutineQuestion
import com.example.calcalc.data.NewExerciseInput
import com.example.calcalc.data.RoutineInput
import com.example.calcalc.data.WorkoutCodec
import com.example.calcalc.data.model.Equipment
import com.example.calcalc.data.model.Exercise
import com.example.calcalc.data.model.ExerciseKind
import com.example.calcalc.data.model.MuscleGroup
import com.example.calcalc.data.model.Routine
import com.example.calcalc.data.model.RoutineExercise
import com.example.calcalc.data.model.SetType
import com.example.calcalc.data.model.TargetSet
import com.example.calcalc.data.model.nameKey
import kotlin.math.roundToInt

/** One exercise of a routine being built or edited, before it has an exercise id. */
data class DraftExercise(
    val name: String,
    val kind: ExerciseKind = ExerciseKind.WEIGHT_REPS,
    val muscleGroup: MuscleGroup? = null,
    val equipment: Equipment? = null,
    val restSeconds: Int? = null,
    val supersetGroup: String? = null,
    val notes: String? = null,
    val sets: List<TargetSet> = emptyList(),
)

/** The routine shown in the builder's preview and the hand editor. */
data class RoutineDraft(
    val name: String = "",
    val notes: String? = null,
    val exercises: List<DraftExercise> = emptyList(),
)

/** Conversions between the model's wire shape, the editable draft and the stored routine. Mirrors web. */
object RoutineDrafts {

    private fun String?.blankToNull(): String? = this?.takeIf { it.isNotBlank() }

    fun toTarget(s: ParsedSet): TargetSet = TargetSet(
        type = WorkoutCodec.setType(s.type),
        repsMin = s.repsMin?.roundToInt(),
        repsMax = s.repsMax?.roundToInt(),
        weightKg = s.weightKg,
        seconds = s.seconds?.roundToInt(),
        distanceM = s.distanceM,
        perSide = s.perSide == true,
    )

    fun toParsed(t: TargetSet): ParsedSet = ParsedSet(
        type = t.type.name,
        repsMin = t.repsMin?.toDouble(),
        repsMax = t.repsMax?.toDouble(),
        weightKg = t.weightKg,
        seconds = t.seconds?.toDouble(),
        distanceM = t.distanceM,
        perSide = t.perSide,
    )

    /** Drops nameless exercises and blank questions; enum strings fall back like stored data. */
    fun fromParse(r: ParsedRoutine): RoutineDraft = RoutineDraft(
        name = r.name.trim(),
        notes = r.notes.blankToNull(),
        exercises = r.exercises
            .filter { it.name.isNotBlank() }
            .map { e ->
                DraftExercise(
                    name = e.name.trim(),
                    kind = WorkoutCodec.exerciseKind(e.kind),
                    muscleGroup = WorkoutCodec.muscleGroup(e.muscleGroup),
                    equipment = WorkoutCodec.equipment(e.equipment),
                    restSeconds = e.restSeconds?.roundToInt(),
                    supersetGroup = e.supersetGroup.blankToNull(),
                    notes = e.notes.blankToNull(),
                    sets = e.sets.map(::toTarget),
                )
            },
    )

    fun questions(parse: RoutineParse): List<RoutineQuestion> =
        parse.questions
            .filter { it.text.isNotBlank() }
            .mapIndexed { index, q ->
                RoutineQuestion(
                    id = q.id.ifBlank { "q${index + 1}" },
                    text = q.text.trim(),
                    options = q.options.filter { it.isNotBlank() },
                )
            }

    fun toParsed(d: RoutineDraft): ParsedRoutine = ParsedRoutine(
        name = d.name,
        notes = d.notes,
        exercises = d.exercises.map { e ->
            ParsedExercise(
                name = e.name,
                kind = e.kind.name,
                muscleGroup = e.muscleGroup?.name,
                equipment = e.equipment?.name,
                restSeconds = e.restSeconds?.toDouble(),
                supersetGroup = e.supersetGroup,
                notes = e.notes,
                sets = e.sets.map(::toParsed),
            )
        },
    )

    /** The model turn recorded after a hand edit, so the next AI turn starts from the edited routine. */
    fun asHistoryParse(d: RoutineDraft): RoutineParse =
        RoutineParse(reply = "", questions = emptyList(), routine = toParsed(d), ready = true)

    /** Exercise inputs for `ensureExercises`, one per exercise in the draft. */
    fun exerciseInputs(d: RoutineDraft): List<NewExerciseInput> = d.exercises.map {
        NewExerciseInput(name = it.name, kind = it.kind, muscleGroup = it.muscleGroup, equipment = it.equipment)
    }

    /** The routine to save once every exercise name has an id (keys are [nameKey]s). */
    fun toRoutineInput(
        d: RoutineDraft,
        idsByKey: Map<String, String>,
        sourceText: String,
        order: Long,
        archived: Boolean = false,
    ): RoutineInput = RoutineInput(
        name = d.name.trim().ifEmpty { "New routine" },
        notes = d.notes,
        sourceText = sourceText,
        order = order,
        archived = archived,
        exercises = d.exercises.map { e ->
            val id = idsByKey[nameKey(e.name)] ?: error("No exercise id for \"${e.name}\".")
            RoutineExercise(
                exerciseId = id,
                exerciseName = e.name,
                restSeconds = e.restSeconds,
                supersetGroup = e.supersetGroup,
                notes = e.notes,
                sets = e.sets,
            )
        },
    )

    /** A saved routine as an editable draft; kind, muscle group and equipment come from the exercises. */
    fun fromRoutine(routine: Routine, exercisesById: Map<String, Exercise>): RoutineDraft = RoutineDraft(
        name = routine.name,
        notes = routine.notes,
        exercises = routine.exercises.map { re ->
            val ex = exercisesById[re.exerciseId]
            DraftExercise(
                name = re.exerciseName,
                kind = ex?.kind ?: ExerciseKind.WEIGHT_REPS,
                muscleGroup = ex?.muscleGroup,
                equipment = ex?.equipment,
                restSeconds = re.restSeconds,
                supersetGroup = re.supersetGroup,
                notes = re.notes,
                sets = re.sets,
            )
        },
    )

    /** "3 × 8–10 @ 80 kg" style summary of a set list, for previews and lists. Same text as web. */
    fun summarizeSets(sets: List<TargetSet>, kind: ExerciseKind): String {
        if (sets.isEmpty()) return "No sets"
        val working = sets.filter { it.type != SetType.WARMUP }
        val warmups = sets.size - working.size

        fun describe(s: TargetSet): String {
            val side = if (s.perSide) " each side" else ""
            if (kind == ExerciseKind.DURATION || (s.seconds != null && s.repsMin == null && s.repsMax == null)) {
                return if (s.seconds != null) "${s.seconds} s$side" else "timed"
            }
            if (kind == ExerciseKind.DISTANCE) {
                val d = s.distanceM ?: return "distance"
                return if (d >= 1000) "${trimNum(d / 1000)} km" else "${trimNum(d)} m"
            }
            if (s.type == SetType.FAILURE && s.repsMin == null && s.repsMax == null) return "to failure"
            val reps = when {
                s.repsMin != null && s.repsMax != null && s.repsMin != s.repsMax -> "${s.repsMin}–${s.repsMax}"
                s.repsMax != null || s.repsMin != null -> "${s.repsMax ?: s.repsMin}"
                else -> "?"
            }
            return "$reps$side"
        }

        data class Group(val text: String, var count: Int, val weight: Double?)
        val groups = mutableListOf<Group>()
        working.forEach { s ->
            val text = describe(s)
            val prev = groups.lastOrNull()
            if (prev != null && prev.text == text && prev.weight == s.weightKg) prev.count++
            else groups += Group(text, 1, s.weightKg)
        }
        val parts = groups.map { g ->
            val base = if (g.count > 1) "${g.count} × ${g.text}" else g.text
            if (g.weight != null) "$base @ ${trimNum(g.weight)} kg" else base
        }.toMutableList()
        if (warmups > 0) parts.add(0, "$warmups warm-up")
        return parts.joinToString(", ")
    }

    fun trimNum(n: Double): String {
        if (n == Math.floor(n) && !n.isInfinite()) return n.toLong().toString()
        val rounded = Math.round(n * 100) / 100.0
        return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
    }

    /**
     * The routine's `sourceText`: what was saved before (when editing), then every message the
     * user sent in this conversation, blank ones dropped, joined by a blank line. Same as web.
     */
    fun sourceText(existing: String, userTexts: List<String>): String =
        (listOf(existing) + userTexts).filter { it.isNotBlank() }.joinToString("\n\n")
}
