package com.example.calcalc.ui.workouts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.example.calcalc.data.model.ExerciseKind
import com.example.calcalc.data.model.SetType
import com.example.calcalc.domain.ExerciseHistory
import com.example.calcalc.domain.ExerciseHistory.Metric
import com.example.calcalc.domain.RoutineDrafts
import com.example.calcalc.domain.WorkoutSession
import com.example.calcalc.ui.components.DayValue
import com.example.calcalc.ui.components.ScreenScaffold
import com.example.calcalc.ui.components.WeightLineChart
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val HISTORY_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy")

/** One exercise over time: bests, a top-weight or e1RM chart, and every logged set. */
@Composable
fun ExerciseHistoryScreen(
    exerciseId: String,
    onBack: () -> Unit,
    onOpenWorkout: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WorkoutsViewModel = viewModel(factory = WorkoutsViewModel.Factory),
) {
    val workouts by viewModel.workouts.collectAsStateWithLifecycle()
    val exercisesById by viewModel.exercisesById.collectAsStateWithLifecycle()
    val exercise = exercisesById[exerciseId]
    var metric by rememberSaveable { mutableStateOf(Metric.TOP_WEIGHT) }
    var showGif by remember { mutableStateOf(false) }

    ScreenScaffold(title = exercise?.name ?: "Exercise", onBack = onBack, modifier = modifier) {
        val list = workouts
        if (list == null) {
            CircularProgressIndicator(Modifier.padding(24.dp).align(Alignment.CenterHorizontally))
            return@ScreenScaffold
        }
        val entries = remember(list, exerciseId) { ExerciseHistory.entries(list, exerciseId) }
        val weighted = exercise?.kind == ExerciseKind.WEIGHT_REPS || entries.any { it.topWeightKg != null }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (exercise != null) {
                        ExerciseGifThumb(
                            gifId = exercise.gifId,
                            name = exercise.name,
                            size = 64.dp,
                            modifier = Modifier.clickable { showGif = true },
                        )
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(
                            "${entries.size} workout${if (entries.size == 1) "" else "s"}" +
                                (exercise?.let { " · ${it.kind.label}" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        exercise?.best?.let { best ->
                            best.maxWeightKg?.let {
                                Text(
                                    "Heaviest: ${RoutineDrafts.trimNum(it)} kg × ${best.maxWeightReps ?: "–"} · ${shortDate(best.maxWeightDateLocal)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            best.e1rmKg?.let {
                                Text(
                                    "Best e1RM: ${RoutineDrafts.trimNum(it)} kg · ${shortDate(best.e1rmDateLocal)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            if (weighted) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = metric == Metric.TOP_WEIGHT, onClick = { metric = Metric.TOP_WEIGHT }, label = { Text("Top weight") })
                        FilterChip(selected = metric == Metric.E1RM, onClick = { metric = Metric.E1RM }, label = { Text("Estimated 1RM") })
                    }
                }
                item {
                    val points = ExerciseHistory.series(entries, metric).mapNotNull { (day, v) ->
                        runCatching { DayValue(LocalDate.parse(day), v.toFloat()) }.getOrNull()
                    }
                    WeightLineChart(points = points, emptyText = "Log this exercise on two days to see a trend.")
                    points.lastOrNull()?.let { last ->
                        Text(
                            "Latest: ${RoutineDrafts.trimNum(last.value.toDouble())} kg",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (entries.isEmpty()) {
                item {
                    Text(
                        "No finished workouts with this exercise yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(entries, key = { it.workoutId }) { entry ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenWorkout(entry.workoutId) },
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(longDate(entry.dateLocal), style = MaterialTheme.typography.titleSmall)
                        Text(
                            entry.routineName.ifBlank { "Workout" } +
                                if (entry.volumeKg > 0) " · ${WorkoutSession.formatVolume(entry.volumeKg)}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val kind = exercise?.kind ?: ExerciseKind.WEIGHT_REPS
                        Text(
                            entry.sets.joinToString(" · ") { s ->
                                (if (s.type == SetType.WARMUP) "W " else "") + WorkoutSession.formatLoggedSet(s, kind)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }

    if (showGif && exercise != null) {
        ExerciseGifSheet(exercise, onDismiss = { showGif = false })
    }
}

private fun shortDate(dateLocal: String?): String =
    dateLocal?.let { runCatching { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("d MMM yyyy")) }.getOrNull() } ?: "–"

private fun longDate(dateLocal: String): String =
    runCatching { LocalDate.parse(dateLocal).format(HISTORY_DATE) }.getOrDefault(dateLocal)
