package com.example.calcalc.ui.workouts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.calcalc.ai.RoutineQuestion
import com.example.calcalc.nav.RoutineBuilderKey

/**
 * Builds one routine from free text. First a big text area for the description; after the first
 * answer it becomes a chat with the routine pinned above it, like the meal log. Rows in the
 * preview open the hand editor; clarifying questions show as tap chips.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutineBuilderScreen(
    args: RoutineBuilderKey,
    onClose: () -> Unit,
    onSaved: (String) -> Unit,
    onOpenProfile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: RoutineBuilderViewModel = viewModel(
        key = "routine-builder-${args.routineId}",
        factory = RoutineBuilderViewModel.factory(args),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    var description by rememberSaveable { mutableStateOf("") }
    var input by rememberSaveable { mutableStateOf("") }
    var previewExpanded by remember { mutableStateOf(true) }
    var editing by remember { mutableStateOf<Int?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(state.savedId) { state.savedId?.let(onSaved) }
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(if (args.routineId == null) "New routine" else "Edit routine") },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (!state.composing) {
                        TextButton(enabled = state.canSave, onClick = viewModel::save) {
                            Text(if (state.saving) "Saving…" else "Save")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            if (state.loading) {
                CircularProgressIndicator(Modifier.padding(24.dp).align(Alignment.CenterHorizontally))
                return@Column
            }
            if (state.composing) {
                ComposeStep(
                    text = description,
                    onTextChange = { description = it },
                    onSubmit = { viewModel.start(description) },
                )
                return@Column
            }

            state.draft?.let { draft ->
                Column(Modifier.padding(horizontal = 12.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { previewExpanded = !previewExpanded }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            draft.name.ifBlank { "Untitled routine" } +
                                " · ${draft.exercises.size} exercise${if (draft.exercises.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            if (previewExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (previewExpanded) "Collapse routine" else "Expand routine",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AnimatedVisibility(visible = previewExpanded) {
                        Column(
                            Modifier
                                .heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = draft.name,
                                onValueChange = viewModel::rename,
                                label = { Text("Routine name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            RoutineExerciseList(draft = draft, onEdit = { editing = it })
                        }
                    }
                }
            }

            SelectionContainer(Modifier.weight(1f)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.messages, key = { it.id }) { message ->
                        BuilderBubble(
                            message = message,
                            needsApiKey = state.needsApiKey,
                            onOpenProfile = onOpenProfile,
                            onRetry = { viewModel.retry(message.id) },
                            retryEnabled = !state.sending,
                        )
                    }
                    if (state.questions.isNotEmpty() && !state.sending) {
                        items(state.questions, key = { "q-${it.id}" }) { question ->
                            QuestionCard(question = question, onAnswer = { answer ->
                                viewModel.send("${question.text} $answer")
                            })
                        }
                    }
                    if (state.sending) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(
                                    "  Reading your routine…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val enabled = !state.sending && !state.saving
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    enabled = enabled,
                    placeholder = { Text("Answer or change something") },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    enabled = enabled && input.isNotBlank(),
                    onClick = {
                        previewExpanded = false
                        viewModel.send(input)
                        input = ""
                    },
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                }
            }
        }
    }

    val draft = state.draft
    val index = editing
    if (draft != null && index != null && index in draft.exercises.indices) {
        ExerciseEditSheet(
            exercise = draft.exercises[index],
            canMoveUp = index > 0,
            canMoveDown = index < draft.exercises.lastIndex,
            onDismiss = { editing = null },
            onSave = {
                viewModel.updateExercise(index, it)
                editing = null
            },
            onDelete = {
                viewModel.removeExercise(index)
                editing = null
            },
            onMoveUp = {
                viewModel.moveExercise(index, index - 1)
                editing = index - 1
            },
            onMoveDown = {
                viewModel.moveExercise(index, index + 1)
                editing = index + 1
            },
        )
    }
}

@Composable
private fun ComposeStep(text: String, onTextChange: (String) -> Unit, onSubmit: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Describe one routine: the exercises, sets, reps, weights and rest. Paste it as you'd write it.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            placeholder = {
                Text("Push day\nBench press 4x8-10 @ 80kg, rest 2 min\nIncline DB press 3x10\nDips 3 to failure")
            },
            minLines = 8,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = onSubmit, enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("Build routine")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionCard(question: RoutineQuestion, onAnswer: (String) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(question.text, color = MaterialTheme.colorScheme.onSecondaryContainer)
        if (question.options.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                question.options.forEach { option ->
                    SuggestionChip(onClick = { onAnswer(option) }, label = { Text(option) })
                }
            }
        } else {
            Text(
                "Type your answer below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun BuilderBubble(
    message: BuilderMessage,
    needsApiKey: Boolean,
    onOpenProfile: () -> Unit,
    onRetry: () -> Unit,
    retryEnabled: Boolean,
) {
    val isUser = message.role == BuilderRole.USER
    val isSystem = message.role == BuilderRole.SYSTEM
    val background = when {
        isSystem -> MaterialTheme.colorScheme.errorContainer
        isUser -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val foreground = when {
        isSystem -> MaterialTheme.colorScheme.onErrorContainer
        isUser -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(background)
                .padding(12.dp),
        ) {
            if (message.text.isNotBlank()) {
                Text(message.text, color = foreground, style = MaterialTheme.typography.bodyMedium)
            }
            if (isSystem && needsApiKey) {
                TextButton(onClick = onOpenProfile) { Text("Open Profile") }
            }
        }
        if (message.failed) {
            IconButton(onClick = onRetry, enabled = retryEnabled) {
                Icon(Icons.Default.Refresh, contentDescription = "Send again", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}
