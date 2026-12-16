package com.example.calcalc.ui.workouts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.calcalc.domain.RoutineDrafts
import com.example.calcalc.ui.components.ScreenScaffold

/** One saved routine: its exercises and targets, with edit, archive and delete. */
@Composable
fun RoutineScreen(
    routineId: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpenSession: () -> Unit,
    onOpenExercise: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WorkoutsViewModel = viewModel(factory = WorkoutsViewModel.Factory),
) {
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val exercisesById by viewModel.exercisesById.collectAsStateWithLifecycle()
    val active by viewModel.activeWorkout.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmReplace by remember { mutableStateOf(false) }
    var gifExerciseId by rememberSaveable { mutableStateOf<String?>(null) }
    val routine = routines?.firstOrNull { it.id == routineId }

    ScreenScaffold(title = routine?.name?.ifBlank { "Routine" } ?: "Routine", onBack = onBack, modifier = modifier) {
        when {
            routines == null -> CircularProgressIndicator(Modifier.padding(24.dp).align(Alignment.CenterHorizontally))
            routine == null -> Text(
                "This routine no longer exists.",
                modifier = Modifier.padding(24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    lastDoneLabel(routine.lastPerformedAt) + if (routine.archived) " · Archived" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                routine.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                val activeIsThis = active?.routineId == routine.id
                Button(
                    onClick = {
                        when {
                            activeIsThis -> onOpenSession()
                            active != null -> confirmReplace = true
                            else -> viewModel.start(routine, onStarted = onOpenSession)
                        }
                    },
                    enabled = routine.exercises.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Text(if (activeIsThis) "  Resume workout" else "  Start workout")
                }
                RoutineExerciseList(
                    draft = RoutineDrafts.fromRoutine(routine, exercisesById),
                    onEdit = { index -> onOpenExercise(routine.exercises[index].exerciseId) },
                    trailing = { index ->
                        val ex = exercisesById[routine.exercises[index].exerciseId]
                        if (ex != null) {
                            ExerciseGifThumb(
                                gifId = ex.gifId,
                                name = ex.name,
                                size = 48.dp,
                                modifier = Modifier
                                    .padding(start = 8.dp)
                                    .clickable { gifExerciseId = ex.id },
                            )
                        }
                    },
                )
                Text(
                    "You can do the exercises in any order during a workout.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Edit, contentDescription = null)
                        Text("  Edit")
                    }
                    OutlinedButton(
                        onClick = { viewModel.setArchived(routine.id, !routine.archived) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(if (routine.archived) Icons.Default.Unarchive else Icons.Default.Archive, contentDescription = null)
                        Text(if (routine.archived) "  Restore" else "  Archive")
                    }
                }
                TextButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text("  Delete routine", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    gifExerciseId?.let { id ->
        exercisesById[id]?.let { ex -> ExerciseGifSheet(ex, onDismiss = { gifExerciseId = null }) }
    }

    val running = active
    if (confirmReplace && routine != null && running != null) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text("A workout is in progress") },
            text = { Text("\"${running.routineName.ifBlank { "Workout" }}\" isn't finished yet. Resume it, or discard it and start this one?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReplace = false
                    onOpenSession()
                }) { Text("Resume it") }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirmReplace = false
                    viewModel.start(routine, onStarted = onOpenSession)
                }) { Text("Discard and start", color = MaterialTheme.colorScheme.error) }
            },
        )
    }

    if (confirmDelete && routine != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"${routine.name}\"?") },
            text = { Text("Past workouts and exercise history stay. Archive it instead to hide it but keep it.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete(routine.id, onDone = onBack)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
