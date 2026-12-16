package com.example.calcalc.ui.workouts

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.calcalc.data.FinishResult
import com.example.calcalc.data.model.ActiveWorkout
import com.example.calcalc.data.model.Exercise
import com.example.calcalc.data.model.ExerciseKind
import com.example.calcalc.data.model.LoggedSet
import com.example.calcalc.data.model.SessionExercise
import com.example.calcalc.data.model.SetType
import com.example.calcalc.domain.RoutineDrafts
import com.example.calcalc.domain.WorkoutMath
import com.example.calcalc.domain.WorkoutSession
import com.example.calcalc.notify.FastingNotifications
import com.example.calcalc.ui.components.rememberTickingNow
import kotlinx.coroutines.delay
import java.time.ZoneId

/**
 * The live workout. Exercises form a checklist you can do in any order: open one, log weight
 * and reps per set (prefilled from last time, with last time shown beside each set), tick a set
 * to start the rest timer. Finished exercises sink to the bottom.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveWorkoutScreen(
    onBack: () -> Unit,
    onClosed: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ActiveWorkoutViewModel = viewModel(factory = ActiveWorkoutViewModel.Factory),
    workoutsViewModel: WorkoutsViewModel = viewModel(factory = WorkoutsViewModel.Factory),
) {
    val active by viewModel.active.collectAsStateWithLifecycle()
    val loaded by viewModel.loaded.collectAsStateWithLifecycle()
    val finished by viewModel.finished.collectAsStateWithLifecycle()
    val finishing by viewModel.finishing.collectAsStateWithLifecycle()
    val exercisesById by viewModel.exercisesById.collectAsStateWithLifecycle()
    val restTimer by viewModel.restTimer.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var menuOpen by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf(false) }
    var addingExercise by remember { mutableStateOf(false) }

    // The end-of-rest alert is a notification when the app is in the background; ask once.
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (!FastingNotifications.hasPermission(context)) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    finished?.let { result ->
        FinishSummary(
            result = result,
            viewModel = viewModel,
            workoutsViewModel = workoutsViewModel,
            onDone = onClosed,
            modifier = modifier,
        )
        return
    }

    val now by rememberTickingNow(periodMillis = 1_000L)
    val nowMs = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val session = active

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(session?.routineName?.ifBlank { "Workout" } ?: "Workout", maxLines = 1)
                        if (session != null) {
                            Text(
                                WorkoutSession.formatDuration(nowMs - session.startedAt),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (session != null) {
                        TextButton(enabled = !finishing, onClick = { confirmFinish = true }) {
                            Text(if (finishing) "Saving…" else "Finish")
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("Discard workout") },
                                    onClick = {
                                        menuOpen = false
                                        confirmDiscard = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            restTimer?.let { timer ->
                RestTimerBar(
                    timer = timer,
                    onAdjust = viewModel::adjustRest,
                    onSkip = viewModel::skipRest,
                    onEnded = viewModel::restEnded,
                )
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when {
                !loaded -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                session == null -> Column(
                    Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("No workout running", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Open a routine and tap Start workout.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onClosed) { Text("Back to Workouts") }
                }
                else -> SessionList(
                    session = session,
                    exercisesById = exercisesById,
                    viewModel = viewModel,
                    onAddExercise = { addingExercise = true },
                )
            }
            message?.let {
                LaunchedEffect(it) {
                    delay(4_000)
                    viewModel.consumeMessage()
                }
                Text(
                    it,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(12.dp),
                )
            }
        }
    }

    if (confirmFinish && session != null) {
        val progress = WorkoutSession.progress(session.exercises)
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish workout?") },
            text = {
                Text(
                    if (progress.doneSets < progress.totalSets) {
                        "${progress.doneSets} of ${progress.totalSets} sets are ticked. Unticked sets are kept in the journal but don't count."
                    } else {
                        "All ${progress.totalSets} sets are done."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmFinish = false
                    viewModel.finish()
                }) { Text("Finish") }
            },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep going") } },
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this workout?") },
            text = { Text("Nothing from this session is saved.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    viewModel.discard(onDone = onClosed)
                }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Cancel") } },
        )
    }

    if (addingExercise) {
        AddExerciseSheet(
            exercises = exercisesById.values.sortedBy { it.name.lowercase() },
            onDismiss = { addingExercise = false },
            onPick = {
                addingExercise = false
                viewModel.addExercise(it)
            },
        )
    }
}

@Composable
private fun SessionList(
    session: ActiveWorkout,
    exercisesById: Map<String, Exercise>,
    viewModel: ActiveWorkoutViewModel,
    onAddExercise: () -> Unit,
) {
    val order = WorkoutSession.checklistOrder(session.exercises)
    val progress = WorkoutSession.progress(session.exercises)
    // Which exercise is open; defaults to the first one still to do.
    var openIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var gifExerciseId by rememberSaveable { mutableStateOf<String?>(null) }
    gifExerciseId?.let { id ->
        exercisesById[id]?.let { ex -> ExerciseGifSheet(ex, onDismiss = { gifExerciseId = null }) }
    }
    val effectiveOpen = openIndex ?: order.firstOrNull { session.exercises[it].completedAt == null }

    LazyColumn(
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                Text(
                    "${progress.doneExercises} of ${progress.totalExercises} exercises · " +
                        "${progress.doneSets}/${progress.totalSets} sets · ${WorkoutSession.formatVolume(progress.volumeKg)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinearProgressIndicator(
                    progress = { if (progress.totalSets == 0) 0f else progress.doneSets / progress.totalSets.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                )
            }
        }
        items(order, key = { "${it}-${session.exercises[it].exerciseId}" }) { index ->
            val exercise = session.exercises[index]
            SessionExerciseCard(
                exercise = exercise,
                library = exercisesById[exercise.exerciseId],
                expanded = effectiveOpen == index,
                onToggle = { openIndex = if (effectiveOpen == index) -1 else index },
                onToggleSet = { setIndex -> viewModel.toggleSet(index, setIndex) },
                onPatchSet = { setIndex, change -> viewModel.patchSet(index, setIndex, change) },
                onAddSet = { viewModel.addSet(index) },
                onRemoveSet = { setIndex -> viewModel.removeSet(index, setIndex) },
                onRemoveExercise = {
                    openIndex = null
                    viewModel.removeExercise(index)
                },
                onNotes = { viewModel.setNotes(index, it) },
                onGif = { gifExerciseId = exercise.exerciseId },
            )
        }
        item {
            OutlinedButton(onClick = onAddExercise, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, contentDescription = null)
                Text("  Add exercise")
            }
        }
    }
}

@Composable
private fun SessionExerciseCard(
    exercise: SessionExercise,
    library: Exercise?,
    expanded: Boolean,
    onToggle: () -> Unit,
    onToggleSet: (Int) -> Unit,
    onPatchSet: (Int, (LoggedSet) -> LoggedSet) -> Unit,
    onAddSet: () -> Unit,
    onRemoveSet: (Int) -> Unit,
    onRemoveExercise: () -> Unit,
    onNotes: (String?) -> Unit,
    onGif: (() -> Unit)?,
) {
    val done = exercise.completedAt != null
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (done) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (done) Icons.Default.CheckCircle else Icons.Outlined.Circle,
                contentDescription = if (done) "Done" else "To do",
                tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (library != null && onGif != null) {
                ExerciseGifThumb(
                    gifId = library.gifId,
                    name = exercise.exerciseName,
                    size = 44.dp,
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .clickable(onClick = onGif),
                )
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
            ) {
                Text(
                    exercise.exerciseName,
                    style = MaterialTheme.typography.titleMedium,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                val ticked = exercise.sets.count { it.done }
                Text(
                    "$ticked/${exercise.sets.size} sets" + (exercise.restSeconds?.let { " · rest ${formatRest(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse" else "Open",
            )
        }
        if (expanded) {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp)) {
                SetHeader(exercise.kind)
                exercise.sets.forEachIndexed { setIndex, set ->
                    val previous = WorkoutMath.previousSetFor(library?.last, exercise.sets, setIndex)
                    SetRow(
                        number = exercise.sets.take(setIndex + 1).count { it.type != SetType.WARMUP },
                        set = set,
                        kind = exercise.kind,
                        previous = previous?.let { WorkoutSession.formatLoggedSet(it, exercise.kind) },
                        onToggle = { onToggleSet(setIndex) },
                        onPatch = { change -> onPatchSet(setIndex, change) },
                        onRemove = { onRemoveSet(setIndex) },
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onAddSet) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text(" Add set")
                    }
                    TextButton(onClick = onRemoveExercise) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text(" Remove", color = MaterialTheme.colorScheme.error)
                    }
                }
                var notes by remember(exercise.exerciseId) { mutableStateOf(exercise.notes.orEmpty()) }
                OutlinedTextField(
                    value = notes,
                    onValueChange = {
                        notes = it
                        onNotes(it)
                    },
                    label = { Text("Notes") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SetHeader(kind: ExerciseKind) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val style = MaterialTheme.typography.labelSmall
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Text("Set", style = style, color = color, modifier = Modifier.width(40.dp))
        Text("Previous", style = style, color = color, modifier = Modifier.weight(1.3f))
        when (kind) {
            ExerciseKind.DURATION -> Text("Seconds", style = style, color = color, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            ExerciseKind.DISTANCE -> Text("Metres", style = style, color = color, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            else -> {
                Text(
                    if (kind == ExerciseKind.BODYWEIGHT_REPS) "+kg" else "kg",
                    style = style, color = color, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                )
                Text("Reps", style = style, color = color, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            }
        }
        Box(Modifier.width(48.dp))
    }
}

@Composable
private fun SetRow(
    number: Int,
    set: LoggedSet,
    kind: ExerciseKind,
    previous: String?,
    onToggle: () -> Unit,
    onPatch: ((LoggedSet) -> LoggedSet) -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val rowColor = if (set.done) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else androidx.compose.ui.graphics.Color.Transparent
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(rowColor)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(40.dp)) {
            Text(
                when (set.type) {
                    SetType.WARMUP -> "W"
                    SetType.DROP -> "D"
                    SetType.FAILURE -> "F"
                    SetType.NORMAL -> "$number"
                },
                style = MaterialTheme.typography.titleSmall,
                color = if (set.type == SetType.NORMAL) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.tertiary,
                modifier = Modifier
                    .clickable { menu = true }
                    .padding(8.dp),
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                SetType.entries.forEach { type ->
                    DropdownMenuItem(text = { Text(type.label) }, onClick = {
                        menu = false
                        onPatch { it.copy(type = type) }
                    })
                }
                DropdownMenuItem(text = { Text("Remove set") }, onClick = {
                    menu = false
                    onRemove()
                })
            }
        }
        Text(
            previous ?: "–",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1.3f),
            maxLines = 1,
        )
        when (kind) {
            ExerciseKind.DURATION -> SetNumberField(
                value = set.seconds?.toDouble(), decimal = false, modifier = Modifier.weight(1f),
                onValue = { v -> onPatch { it.copy(seconds = v?.toInt()) } },
            )
            ExerciseKind.DISTANCE -> SetNumberField(
                value = set.distanceM, decimal = true, modifier = Modifier.weight(1f),
                onValue = { v -> onPatch { it.copy(distanceM = v) } },
            )
            else -> {
                SetNumberField(
                    value = set.weightKg, decimal = true, modifier = Modifier.weight(1f),
                    onValue = { v -> onPatch { it.copy(weightKg = v) } },
                )
                SetNumberField(
                    value = set.reps?.toDouble(), decimal = false, modifier = Modifier.weight(1f),
                    placeholder = set.targetRepsMax?.toString(),
                    onValue = { v -> onPatch { it.copy(reps = v?.toInt()) } },
                )
            }
        }
        IconButton(onClick = onToggle, modifier = Modifier.width(48.dp)) {
            Icon(
                if (set.done) Icons.Default.CheckCircle else Icons.Outlined.Circle,
                contentDescription = if (set.done) "Untick set" else "Tick set",
                tint = if (set.done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * A compact number box that keeps what is being typed ("62.") and only re-syncs from the
 * stored value when that changes from elsewhere (another device, or a prefill).
 */
@Composable
private fun SetNumberField(
    value: Double?,
    decimal: Boolean,
    onValue: (Double?) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
) {
    val external = value?.let { RoutineDrafts.trimNum(it) }.orEmpty()
    var text by remember { mutableStateOf(external) }
    LaunchedEffect(external) {
        if (text.replace(',', '.').toDoubleOrNull() != value) text = external
    }
    Box(
        modifier
            .padding(horizontal = 4.dp)
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (text.isEmpty() && placeholder != null) {
            Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
        }
        BasicTextField(
            value = text,
            onValueChange = { raw ->
                val filtered = raw.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) }
                text = filtered
                onValue(filtered.replace(',', '.').toDoubleOrNull())
            },
            singleLine = true,
            textStyle = TextStyle(
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                fontSize = MaterialTheme.typography.bodyLarge.fontSize,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun RestTimerBar(
    timer: RestTimer,
    onAdjust: (Int) -> Unit,
    onSkip: () -> Unit,
    onEnded: () -> Unit,
) {
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timer) {
        while (true) {
            nowMs = System.currentTimeMillis()
            if (nowMs >= timer.endsAt) {
                onEnded()
                break
            }
            delay(250)
        }
    }
    val remaining = maxOf(0L, timer.endsAt - nowMs)
    val fraction = if (timer.totalSeconds <= 0) 0f else (remaining / (timer.totalSeconds * 1000f)).coerceIn(0f, 1f)
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .navigationBarsPadding()
    ) {
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Rest" + (timer.exerciseName?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Text(WorkoutSession.formatDuration(remaining + 999), style = MaterialTheme.typography.headlineSmall)
            }
            OutlinedButton(onClick = { onAdjust(-15) }) { Text("−15") }
            OutlinedButton(onClick = { onAdjust(15) }) { Text("+15") }
            FilledTonalButton(onClick = onSkip) { Text("Skip") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddExerciseSheet(exercises: List<Exercise>, onDismiss: () -> Unit, onPick: (Exercise) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Add an exercise",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        if (exercises.isEmpty()) {
            Text(
                "Your exercise library is empty. Exercises are added when you save a routine.",
                modifier = Modifier.padding(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn {
            items(exercises, key = { it.id }) { exercise ->
                ListItem(
                    headlineContent = { Text(exercise.name) },
                    supportingContent = { Text(exercise.kind.label) },
                    modifier = Modifier.clickable { onPick(exercise) },
                )
            }
            item { Box(Modifier.navigationBarsPadding().height(16.dp)) }
        }
    }
}

@Composable
private fun FinishSummary(
    result: FinishResult,
    viewModel: ActiveWorkoutViewModel,
    workoutsViewModel: WorkoutsViewModel,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val workout = result.workout
    val stats = WorkoutSession.stats(workout)
    val routines by workoutsViewModel.routines.collectAsStateWithLifecycle()
    val routine = routines?.firstOrNull { it.id == workout.routineId }
    var targetsNote by remember { mutableStateOf<String?>(null) }

    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Workout saved", style = MaterialTheme.typography.headlineSmall)
        Text(workout.routineName.ifBlank { "Workout" }, style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SummaryStat("Duration", WorkoutSession.formatDurationShort(workout.endedAt - workout.startedAt), Modifier.weight(1f))
            SummaryStat("Sets", "${stats.doneSets}", Modifier.weight(1f))
            SummaryStat("Volume", WorkoutSession.formatVolume(stats.volumeKg), Modifier.weight(1f))
        }
        if (result.records.isNotEmpty()) {
            Text("New bests", style = MaterialTheme.typography.titleSmall)
            result.records.forEach { record ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.EmojiEvents, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Text(
                        "  ${record.exerciseName}: " + when (record.kind) {
                            WorkoutMath.RecordKind.MAX_WEIGHT -> "heaviest ${RoutineDrafts.trimNum(record.valueKg)} kg"
                            WorkoutMath.RecordKind.E1RM -> "estimated 1RM ${RoutineDrafts.trimNum(record.valueKg)} kg"
                        },
                    )
                }
            }
        }
        if (routine != null) {
            HorizontalDivider()
            Text(
                "Use today's weights as the targets for \"${routine.name}\" next time?",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(onClick = {
                viewModel.updateRoutineTargets(routine) { changed ->
                    targetsNote = if (changed) "Routine targets updated." else "Targets already match today's workout."
                }
            }) { Text("Update routine targets") }
            targetsNote?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Done") }
    }
}

@Composable
private fun SummaryStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(12.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
