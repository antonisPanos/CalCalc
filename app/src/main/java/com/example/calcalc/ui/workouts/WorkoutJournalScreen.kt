package com.example.calcalc.ui.workouts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.calcalc.data.model.SetType
import com.example.calcalc.data.model.Workout
import com.example.calcalc.domain.WorkoutSession
import com.example.calcalc.ui.components.ScreenScaffold
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM")
private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val RANGES = listOf(7 to "7 days", 30 to "30 days", 90 to "90 days", 0 to "All")

/** Finished workouts grouped by day, like the food journal. */
@Composable
fun WorkoutJournalScreen(
    onBack: () -> Unit,
    onOpenWorkout: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WorkoutsViewModel = viewModel(factory = WorkoutsViewModel.Factory),
) {
    val workouts by viewModel.workouts.collectAsStateWithLifecycle()
    var range by rememberSaveable { mutableIntStateOf(30) }

    ScreenScaffold(title = "Workout journal", onBack = onBack, modifier = modifier) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RANGES.forEach { (days, label) ->
                    FilterChip(selected = range == days, onClick = { range = days }, label = { Text(label) })
                }
            }
            val list = workouts
            when {
                list == null -> Box(Modifier.fillMaxSize()) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
                else -> {
                    val shown = WorkoutSession.inRange(list, range, LocalDate.now())
                    if (shown.isEmpty()) {
                        Text(
                            if (list.isEmpty()) "No workouts yet. Start one from a routine and it shows up here when you finish."
                            else "No workouts in this period.",
                            modifier = Modifier.padding(24.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val totalVolume = shown.sumOf { it.totalVolumeKg }
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item {
                                Text(
                                    "${shown.size} workout${if (shown.size == 1) "" else "s"} · ${WorkoutSession.formatVolume(totalVolume)} lifted",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            WorkoutSession.groupByDay(shown).forEach { (day, dayWorkouts) ->
                                item(key = "day-$day") {
                                    Text(
                                        dayLabel(day),
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.padding(top = 8.dp),
                                    )
                                }
                                items(dayWorkouts, key = { it.id }) { w ->
                                    WorkoutCard(w) { onOpenWorkout(w.id) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun dayLabel(dateLocal: String): String {
    val date = runCatching { LocalDate.parse(dateLocal) }.getOrNull() ?: return dateLocal
    val today = LocalDate.now()
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DAY_FORMAT)
    }
}

private fun timeOf(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime().format(TIME_FORMAT)

@Composable
private fun WorkoutCard(workout: Workout, onClick: () -> Unit) {
    val stats = WorkoutSession.stats(workout)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(workout.routineName.ifBlank { "Workout" }, style = MaterialTheme.typography.titleMedium)
            Text(
                "${timeOf(workout.startedAt)} · ${WorkoutSession.formatDurationShort(workout.endedAt - workout.startedAt)} · " +
                    "${stats.doneSets} sets · ${WorkoutSession.formatVolume(stats.volumeKg)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                workout.exercises.joinToString(", ") { it.exerciseName },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

/** One finished workout: every exercise with its sets, and delete. */
@Composable
fun WorkoutDetailScreen(
    workoutId: String,
    onBack: () -> Unit,
    onOpenExercise: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WorkoutsViewModel = viewModel(factory = WorkoutsViewModel.Factory),
) {
    val workouts by viewModel.workouts.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    val workout = workouts?.firstOrNull { it.id == workoutId }

    ScreenScaffold(title = workout?.routineName?.ifBlank { "Workout" } ?: "Workout", onBack = onBack, modifier = modifier) {
        when {
            workouts == null -> CircularProgressIndicator(Modifier.padding(24.dp).align(Alignment.CenterHorizontally))
            workout == null -> Text(
                "This workout no longer exists.",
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
                val stats = WorkoutSession.stats(workout)
                Text(
                    "${dayLabel(workout.dateLocal)} · ${timeOf(workout.startedAt)}–${timeOf(workout.endedAt)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "${WorkoutSession.formatDurationShort(workout.endedAt - workout.startedAt)} · ${stats.doneSets} sets · " +
                        WorkoutSession.formatVolume(stats.volumeKg),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                workout.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                workout.exercises.forEach { ex ->
                    HorizontalDivider()
                    Text(
                        ex.exerciseName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { onOpenExercise(ex.exerciseId) },
                    )
                    ex.sets.forEachIndexed { i, s ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(
                                if (s.type == SetType.NORMAL) "${i + 1}" else s.type.label.take(1),
                                modifier = Modifier.padding(end = 12.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                WorkoutSession.formatLoggedSet(s, ex.kind) + if (s.done) "" else " (skipped)",
                                color = if (s.done) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    ex.notes?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                TextButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text("  Delete workout", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirmDelete && workout != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this workout?") },
            text = { Text("It is removed from the journal. Your exercises keep their last and best values.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.deleteWorkout(workout.id, onDone = onBack)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
