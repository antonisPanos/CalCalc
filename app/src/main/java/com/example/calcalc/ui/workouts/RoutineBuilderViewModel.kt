package com.example.calcalc.ui.workouts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.calcalc.ServiceLocator
import com.example.calcalc.ai.GeminiClient
import com.example.calcalc.ai.GeminiError
import com.example.calcalc.ai.GeminiRepository
import com.example.calcalc.ai.RoutineParse
import com.example.calcalc.ai.RoutineQuestion
import com.example.calcalc.ai.TurnInput
import com.example.calcalc.ai.WorkoutPrompt
import com.example.calcalc.data.WorkoutRepository
import com.example.calcalc.data.model.Exercise
import com.example.calcalc.domain.DraftExercise
import com.example.calcalc.domain.RoutineDraft
import com.example.calcalc.domain.RoutineDrafts
import com.example.calcalc.nav.RoutineBuilderKey
import com.squareup.moshi.Moshi
import com.squareup.moshi.adapter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class BuilderRole { USER, ASSISTANT, SYSTEM }

data class BuilderMessage(
    val id: Long,
    val role: BuilderRole,
    val text: String,
    /** Set on a user message that failed to send, even after the automatic retry. */
    val failed: Boolean = false,
    /** On a system message, the id of the user message whose failure it reports. */
    val errorFor: Long? = null,
)

data class RoutineBuilderUiState(
    val routineId: String? = null,
    /** The routine's saved source text when editing; this conversation's messages are added on save. */
    val sourceText: String = "",
    /** Every message the user sent in this conversation, chip answers included, in order. */
    val userTexts: List<String> = emptyList(),
    val draft: RoutineDraft? = null,
    val questions: List<RoutineQuestion> = emptyList(),
    val ready: Boolean = false,
    val messages: List<BuilderMessage> = emptyList(),
    val loading: Boolean = false,
    val sending: Boolean = false,
    val saving: Boolean = false,
    /** Set once the routine is saved, so the screen can navigate away. */
    val savedId: String? = null,
    /** True when the failure was "no API key", which the UI turns into a link to Profile. */
    val needsApiKey: Boolean = false,
) {
    /** Before the first answer: the screen shows the big text area instead of the chat. */
    val composing: Boolean get() = draft == null && messages.isEmpty()

    /** Saving needs one exercise; an open question does not block it, the user may fix by hand. */
    val canSave: Boolean
        get() = draft != null && draft.exercises.isNotEmpty() && !sending && !saving && !loading
}

/**
 * Drives one routine's conversation, the same way the meal chat does: the model returns the
 * complete routine every turn, so the preview is simply replaced. Hand edits are recorded as a
 * model turn so the next message starts from the edited routine.
 */
class RoutineBuilderViewModel(
    private val args: RoutineBuilderKey,
    private val repo: WorkoutRepository,
    private val gemini: GeminiRepository,
    private val promptProvider: () -> WorkoutPrompt,
    private val moshi: Moshi,
) : ViewModel() {

    private val _state = MutableStateFlow(
        RoutineBuilderUiState(routineId = args.routineId, loading = !args.routineId.isNullOrEmpty())
    )
    val state: StateFlow<RoutineBuilderUiState> = _state.asStateFlow()

    private val history = mutableListOf<Pair<String, TurnInput>>()
    private val pendingTurns = mutableMapOf<Long, TurnInput>()
    private var nextMessageId = 0L
    private var existingOrder: Long? = null
    private var existingArchived = false

    init {
        args.routineId?.takeIf { it.isNotEmpty() }?.let(::loadRoutine)
    }

    private suspend fun exercises(): List<Exercise> =
        runCatching { repo.exercisesFlow().first() }.getOrDefault(emptyList())

    private fun loadRoutine(id: String) {
        viewModelScope.launch {
            val routine = runCatching { repo.routine(id) }.getOrNull()
            if (routine == null) {
                _state.update {
                    it.copy(loading = false, messages = it.messages + systemMessage("Couldn't load that routine."))
                }
                return@launch
            }
            existingOrder = routine.order
            existingArchived = routine.archived
            val draft = RoutineDrafts.fromRoutine(routine, exercises().associateBy { it.id })
            // Seed the model with the saved routine, so "make squats 5x5" is understood at once.
            history += GeminiRepository.ROLE_MODEL to TurnInput(text = encode(RoutineDrafts.asHistoryParse(draft)))
            _state.update {
                it.copy(
                    loading = false,
                    sourceText = routine.sourceText,
                    draft = draft,
                    ready = true,
                    messages = listOf(
                        systemMessage("Editing \"${routine.name}\". Tap an exercise to change it, or describe a change."),
                    ),
                )
            }
        }
    }

    /** The first description of the routine, from the big text area. */
    fun start(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || !_state.value.composing) return
        viewModelScope.launch {
            val names = exercises().map { it.name }
            send(display = trimmed, modelText = WorkoutPrompt.firstTurnText(names, trimmed))
        }
    }

    /** A follow-up message, or a tapped answer chip. */
    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        send(display = trimmed, modelText = trimmed)
    }

    private fun send(display: String, modelText: String) {
        val turn = TurnInput(text = modelText)
        val messageId = nextMessageId++
        pendingTurns[messageId] = turn
        _state.update {
            it.copy(
                messages = it.messages + BuilderMessage(id = messageId, role = BuilderRole.USER, text = display),
                userTexts = it.userTexts + display,
            )
        }
        dispatch(messageId, turn)
    }

    fun retry(messageId: Long) {
        val turn = pendingTurns[messageId] ?: return
        _state.update { current ->
            current.copy(
                messages = current.messages
                    .filterNot { it.errorFor == messageId }
                    .map { if (it.id == messageId) it.copy(failed = false) else it },
            )
        }
        dispatch(messageId, turn)
    }

    /** One turn, retried once without telling the user, as in the meal chat. */
    private fun dispatch(messageId: Long, turn: TurnInput) {
        _state.update { it.copy(sending = true, needsApiKey = false) }
        viewModelScope.launch {
            val prompt = runCatching(promptProvider).getOrElse { error ->
                fail(messageId, GeminiError.Unexpected(error.message ?: "Couldn't load the routine prompt."))
                return@launch
            }
            var result = gemini.sendRoutineTurn(prompt, history.toList(), turn)
            val firstError = result.exceptionOrNull()
            if (firstError is GeminiError && firstError.isRetryable) {
                delay(SILENT_RETRY_DELAY_MS)
                result = gemini.sendRoutineTurn(prompt, history.toList(), turn)
            }
            result.fold(
                onSuccess = { parse ->
                    pendingTurns.remove(messageId)
                    history += GeminiRepository.ROLE_USER to turn
                    history += GeminiRepository.ROLE_MODEL to TurnInput(text = encode(parse))
                    _state.update {
                        it.copy(
                            sending = false,
                            draft = RoutineDrafts.fromParse(parse.routine),
                            questions = RoutineDrafts.questions(parse),
                            ready = parse.ready,
                            messages = it.messages + BuilderMessage(
                                id = nextMessageId++,
                                role = BuilderRole.ASSISTANT,
                                text = parse.reply,
                            ),
                        )
                    }
                },
                onFailure = { fail(messageId, it) },
            )
        }
    }

    private fun fail(messageId: Long, error: Throwable) {
        val missingKey = error is GeminiError.MissingKey
        _state.update { current ->
            current.copy(
                sending = false,
                needsApiKey = missingKey,
                messages = current.messages
                    .map { if (it.id == messageId) it.copy(failed = !missingKey) else it } +
                    systemMessage(error.message ?: "Something went wrong.", errorFor = messageId),
            )
        }
    }

    // --- Hand edits ---

    private fun editDraft(transform: (RoutineDraft) -> RoutineDraft) {
        _state.update { current ->
            val draft = current.draft ?: return@update current
            val updated = transform(draft)
            history += GeminiRepository.ROLE_MODEL to TurnInput(text = encode(RoutineDrafts.asHistoryParse(updated)))
            current.copy(draft = updated)
        }
    }

    fun rename(name: String) = editDraft { it.copy(name = name) }

    fun updateExercise(index: Int, exercise: DraftExercise) = editDraft { draft ->
        draft.copy(exercises = draft.exercises.toMutableList().apply { if (index in indices) set(index, exercise) })
    }

    fun removeExercise(index: Int) = editDraft { draft ->
        draft.copy(exercises = draft.exercises.toMutableList().apply { if (index in indices) removeAt(index) })
    }

    fun moveExercise(from: Int, to: Int) = editDraft { draft ->
        val list = draft.exercises.toMutableList()
        if (from !in list.indices || to !in list.indices) return@editDraft draft
        list.add(to, list.removeAt(from))
        draft.copy(exercises = list)
    }

    // --- Save ---

    fun save() {
        val current = _state.value
        val draft = current.draft
        if (!current.canSave || draft == null) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            runCatching {
                val existing = exercises()
                val ids = repo.ensureExercises(RoutineDrafts.exerciseInputs(draft), existing)
                val order = existingOrder ?: nextOrder()
                repo.saveRoutine(
                    current.routineId,
                    RoutineDrafts.toRoutineInput(
                        d = draft,
                        idsByKey = ids,
                        sourceText = RoutineDrafts.sourceText(current.sourceText, current.userTexts),
                        order = order,
                        archived = existingArchived,
                    ),
                )
            }.onSuccess { id ->
                _state.update { it.copy(saving = false, savedId = id) }
            }.onFailure { error ->
                _state.update {
                    it.copy(saving = false, messages = it.messages + systemMessage(error.message ?: "Couldn't save the routine."))
                }
            }
        }
    }

    /** New routines go to the end of the library. */
    private suspend fun nextOrder(): Long {
        val routines = runCatching { repo.routinesFlow().first() }.getOrDefault(emptyList())
        return (routines.maxOfOrNull { it.order } ?: -1L) + 1L
    }

    private fun systemMessage(text: String, errorFor: Long? = null) =
        BuilderMessage(id = nextMessageId++, role = BuilderRole.SYSTEM, text = text, errorFor = errorFor)

    @OptIn(ExperimentalStdlibApi::class)
    private fun encode(parse: RoutineParse): String = moshi.adapter<RoutineParse>().toJson(parse)

    companion object {
        private const val SILENT_RETRY_DELAY_MS = 1_200L

        fun factory(args: RoutineBuilderKey) = viewModelFactory {
            initializer {
                RoutineBuilderViewModel(
                    args = args,
                    repo = ServiceLocator.workoutRepository(),
                    gemini = ServiceLocator.geminiRepository,
                    promptProvider = { ServiceLocator.workoutPrompt },
                    moshi = GeminiClient.moshi,
                )
            }
        }
    }
}
