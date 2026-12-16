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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.calcalc.data.model.ActiveWorkout
import com.example.calcalc.data.model.Routine
import com.example.calcalc.domain.WorkoutSession
import com.example.calcalc.ui.components.rememberTickingNow
import com.example.calcalc.ui.components.ScreenScaffold
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

/** The Workouts tab: your routine library, newest at the bottom, archived ones folded away. */
@Composable
fun WorkoutsScreen(
    onBack: () -> Unit,
    onNewRoutine: () -> Unit,
    onOpenRoutine: (String) -> Unit,
    onOpenSession: () -> Unit,
    onOpenJournal: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WorkoutsViewModel = viewModel(factory = WorkoutsViewModel.Factory),
) {
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val active by viewModel.activeWorkout.collectAsStateWithLifecycle()
    val now by rememberTickingNow(1_000L)
    var showArchived by remember { mutableStateOf(false) }

    ScreenScaffold(title = "Workouts", onBack = onBack, modifier = modifier) {
        Column(Modifier.fillMaxSize()) {
        active?.let { session ->
            ResumeCard(session, now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()) { onOpenSession() }
        }
        TextButton(onClick = onOpenJournal, modifier = Modifier.padding(horizontal = 8.dp)) {
            Icon(Icons.Default.History, contentDescription = null)
            Text("  Workout journal")
        }
        Box(Modifier.fillMaxSize()) {
            val list = routines
            when {
                list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))

                list.isEmpty() -> Column(
                    Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("No routines yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Tap New routine and describe a workout in your own words. It becomes a routine you can reuse.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> {
                    val active = list.filterNot { it.archived }
                    val archived = list.filter { it.archived }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            Text(
                                "Routines",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        items(active, key = { it.id }) { routine ->
                            RoutineCard(routine) { onOpenRoutine(routine.id) }
                        }
                        if (archived.isNotEmpty()) {
                            item {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { showArchived = !showArchived }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "Archived (${archived.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        if (showArchived) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (showArchived) {
                                items(archived, key = { it.id }) { routine ->
                                    RoutineCard(routine) { onOpenRoutine(routine.id) }
                                }
                            }
                        }
                    }
                }
            }

            ExtendedFloatingActionButton(
                onClick = onNewRoutine,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("New routine") },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            )
        }
        }
    }
}

@Composable
private fun ResumeCard(session: ActiveWorkout, now: Long, onClick: () -> Unit) {
    val progress = WorkoutSession.progress(session.exercises)
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp)
            .clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Timer, contentDescription = null)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("IN PROGRESS", style = MaterialTheme.typography.labelSmall)
                Text(session.routineName.ifBlank { "Workout" }, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${WorkoutSession.formatDuration(now - session.startedAt)} · ${progress.doneSets}/${progress.totalSets} sets",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("Resume", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun RoutineCard(routine: Routine, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(routine.name.ifBlank { "Untitled routine" }, style = MaterialTheme.typography.titleMedium)
            val count = routine.exercises.size
            Text(
                "$count exercise${if (count == 1) "" else "s"} · ${lastDoneLabel(routine.lastPerformedAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                routine.exercises.joinToString(", ") { it.exerciseName },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

/** "Never done", "Done today", "Done 3 days ago", or a date past a week. */
fun lastDoneLabel(lastPerformedAt: Long?, today: LocalDate = LocalDate.now()): String {
    if (lastPerformedAt == null) return "Never done"
    val day = Instant.ofEpochMilli(lastPerformedAt).atZone(ZoneId.systemDefault()).toLocalDate()
    val days = ChronoUnit.DAYS.between(day, today)
    return when {
        days <= 0 -> "Done today"
        days == 1L -> "Done yesterday"
        days < 7 -> "Done $days days ago"
        else -> "Done ${day.format(SHORT_DATE)}"
    }
}
