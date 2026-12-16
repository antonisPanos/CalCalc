package com.example.calcalc.ui.workouts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.calcalc.data.model.ExerciseKind
import com.example.calcalc.data.model.SetType
import com.example.calcalc.data.model.TargetSet
import com.example.calcalc.domain.DraftExercise
import com.example.calcalc.domain.RoutineDraft
import com.example.calcalc.domain.RoutineDrafts
import com.example.calcalc.ui.components.SegmentedChoice

val ExerciseKind.label: String
    get() = when (this) {
        ExerciseKind.WEIGHT_REPS -> "Weights"
        ExerciseKind.BODYWEIGHT_REPS -> "Bodyweight"
        ExerciseKind.DURATION -> "Timed"
        ExerciseKind.DISTANCE -> "Distance"
    }

val SetType.label: String
    get() = when (this) {
        SetType.WARMUP -> "Warm-up"
        SetType.NORMAL -> "Normal"
        SetType.DROP -> "Drop"
        SetType.FAILURE -> "To failure"
    }

/** One line per exercise: name, then sets × reps and rest. Rows open the editor when [onEdit] is set. */
@Composable
fun RoutineExerciseList(
    draft: RoutineDraft,
    modifier: Modifier = Modifier,
    onEdit: ((Int) -> Unit)? = null,
    trailing: (@Composable (Int) -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(vertical = 4.dp)
    ) {
        if (draft.exercises.isEmpty()) {
            Text(
                "No exercises yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
            return@Column
        }
        draft.exercises.forEachIndexed { index, exercise ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(if (onEdit != null) Modifier.clickable { onEdit(index) } else Modifier)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    exercise.supersetGroup?.let {
                        Text(
                            "$it ",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(exercise.name, style = MaterialTheme.typography.bodyLarge)
                }
                val rest = exercise.restSeconds?.let { " · rest ${formatRest(it)}" }.orEmpty()
                Text(
                    RoutineDrafts.summarizeSets(exercise.sets, exercise.kind) + rest,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                exercise.notes?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            trailing?.invoke(index)
            }
        }
    }
}

fun formatRest(seconds: Int): String =
    if (seconds >= 60 && seconds % 60 == 0) "${seconds / 60} min"
    else if (seconds > 60) "${seconds / 60} min ${seconds % 60} s"
    else "$seconds s"

private fun String.toIntOrNullTrimmed(): Int? = trim().toIntOrNull()
private fun String.toDoubleOrNullTrimmed(): Double? = trim().replace(',', '.').toDoubleOrNull()
private fun Int?.text(): String = this?.toString().orEmpty()
private fun Double?.text(): String = this?.let { RoutineDrafts.trimNum(it) }.orEmpty()

/**
 * Hand editor for one exercise of a draft: name, type, rest and every set. Changes apply on
 * Save; the sheet keeps the numbers as text so a half-typed "62." is not wiped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseEditSheet(
    exercise: DraftExercise,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onDismiss: () -> Unit,
    onSave: (DraftExercise) -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    var name by remember { mutableStateOf(exercise.name) }
    var kind by remember { mutableStateOf(exercise.kind) }
    var rest by remember { mutableStateOf(exercise.restSeconds.text()) }
    var notes by remember { mutableStateOf(exercise.notes.orEmpty()) }
    var sets by remember { mutableStateOf(exercise.sets.map(::SetRowText)) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Edit exercise", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                    Icon(Icons.Default.ArrowUpward, contentDescription = "Move up")
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                    Icon(Icons.Default.ArrowDownward, contentDescription = "Move down")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Remove exercise", tint = MaterialTheme.colorScheme.error)
                }
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            SegmentedChoice(
                options = ExerciseKind.entries,
                selected = kind,
                label = { it.label },
                onSelect = { kind = it },
            )
            NumberField("Rest", rest, { rest = it }, "s", decimal = false, modifier = Modifier.fillMaxWidth())

            Text("Sets", style = MaterialTheme.typography.titleSmall)
            sets.forEachIndexed { index, row ->
                SetEditorRow(
                    number = index + 1,
                    row = row,
                    kind = kind,
                    onChange = { updated -> sets = sets.toMutableList().apply { set(index, updated) } },
                    onRemove = { sets = sets.toMutableList().apply { removeAt(index) } },
                )
            }
            TextButton(onClick = {
                sets = sets + (sets.lastOrNull()?.copy() ?: SetRowText(TargetSet()))
            }) {
                Icon(Icons.Default.Add, contentDescription = null)
                Text(" Add set")
            }
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes") },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    onSave(
                        exercise.copy(
                            name = name.trim(),
                            kind = kind,
                            restSeconds = rest.toIntOrNullTrimmed(),
                            notes = notes.trim().ifEmpty { null },
                            sets = sets.map { it.toTarget() },
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
            ) { Text("Save") }
        }
    }
}

/** A set's numbers as the user is typing them. */
private data class SetRowText(
    val type: SetType,
    val repsMin: String,
    val repsMax: String,
    val weightKg: String,
    val seconds: String,
    val distanceM: String,
    val perSide: Boolean,
) {
    constructor(t: TargetSet) : this(
        type = t.type,
        repsMin = t.repsMin.text(),
        repsMax = t.repsMax.text(),
        weightKg = t.weightKg.text(),
        seconds = t.seconds.text(),
        distanceM = t.distanceM.text(),
        perSide = t.perSide,
    )

    fun toTarget(): TargetSet {
        val min = repsMin.toIntOrNullTrimmed()
        val max = repsMax.toIntOrNullTrimmed()
        return TargetSet(
            type = type,
            // A single number typed in either box is a fixed rep count.
            repsMin = min ?: max,
            repsMax = max ?: min,
            weightKg = weightKg.toDoubleOrNullTrimmed(),
            seconds = seconds.toIntOrNullTrimmed(),
            distanceM = distanceM.toDoubleOrNullTrimmed(),
            perSide = perSide,
        )
    }
}

@Composable
private fun SetEditorRow(
    number: Int,
    row: SetRowText,
    kind: ExerciseKind,
    onChange: (SetRowText) -> Unit,
    onRemove: () -> Unit,
) {
    var typeMenu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column {
            TextButton(onClick = { typeMenu = true }, modifier = Modifier.width(76.dp)) {
                Text(if (row.type == SetType.NORMAL) "$number" else row.type.label, maxLines = 1)
            }
            DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }) {
                SetType.entries.forEach { type ->
                    DropdownMenuItem(text = { Text(type.label) }, onClick = {
                        typeMenu = false
                        onChange(row.copy(type = type))
                    })
                }
            }
        }
        when (kind) {
            ExerciseKind.DURATION ->
                NumberField("Time", row.seconds, { onChange(row.copy(seconds = it)) }, "s", false, Modifier.weight(1f))
            ExerciseKind.DISTANCE ->
                NumberField("Distance", row.distanceM, { onChange(row.copy(distanceM = it)) }, "m", true, Modifier.weight(1f))
            else -> {
                NumberField("Reps", row.repsMin, { onChange(row.copy(repsMin = it)) }, "", false, Modifier.weight(1f))
                NumberField("to", row.repsMax, { onChange(row.copy(repsMax = it)) }, "", false, Modifier.weight(1f))
                if (kind == ExerciseKind.WEIGHT_REPS) {
                    NumberField("Weight", row.weightKg, { onChange(row.copy(weightKg = it)) }, "kg", true, Modifier.weight(1.3f))
                }
            }
        }
        IconButton(onClick = onRemove) { Icon(Icons.Default.Close, contentDescription = "Remove set $number") }
    }
}

@Composable
fun NumberField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    suffix: String,
    decimal: Boolean,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { text ->
            onValueChange(text.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) })
        },
        label = { Text(label, maxLines = 1) },
        suffix = if (suffix.isNotEmpty()) ({ Text(suffix) }) else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier,
    )
}
