package com.example.calcalc.ui.workouts

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.calcalc.ServiceLocator
import com.example.calcalc.data.FinishResult
import com.example.calcalc.data.WorkoutRepository
import com.example.calcalc.data.model.ActiveWorkout
import com.example.calcalc.data.model.Exercise
import com.example.calcalc.data.model.LoggedSet
import com.example.calcalc.data.model.Routine
import com.example.calcalc.domain.WorkoutSession
import com.example.calcalc.notify.RestTimerAlerts
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The running rest countdown. Device-local and never synced, like on web. */
data class RestTimer(val endsAt: Long, val totalSeconds: Int, val exerciseName: String?)

/** Process-wide so the countdown survives leaving and reopening the session screen. */
object RestTimerStore {
    val timer = MutableStateFlow<RestTimer?>(null)
}

/**
 * The live session. Local state follows the `training/active` snapshot; an edit is applied
 * locally at once and saved with an update. If a snapshot shows the session gone (finished or
 * discarded elsewhere) or restarted with a different start time, the local copy follows it and
 * any pending edit is dropped.
 */
class ActiveWorkoutViewModel(
    private val repo: WorkoutRepository,
    private val appContext: Context,
) : ViewModel() {

    private val _active = MutableStateFlow<ActiveWorkout?>(null)
    val active: StateFlow<ActiveWorkout?> = _active.asStateFlow()

    /** False until the first snapshot, so "no session" isn't shown while loading. */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    val exercisesById: StateFlow<Map<String, Exercise>> = repo.exercisesFlow()
        .map { list -> list.associateBy { it.id } }
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val restTimer: StateFlow<RestTimer?> = RestTimerStore.timer.asStateFlow()

    /** Set after Finish; the screen shows the summary instead of the session. */
    private val _finished = MutableStateFlow<FinishResult?>(null)
    val finished: StateFlow<FinishResult?> = _finished.asStateFlow()

    private val _finishing = MutableStateFlow(false)
    val finishing: StateFlow<Boolean> = _finishing.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        viewModelScope.launch {
            repo.activeWorkoutFlow()
                .catch { _loaded.value = true }
                .collect { remote ->
                    _loaded.value = true
                    _active.value = remote
                }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    private fun edit(transform: (ActiveWorkout) -> ActiveWorkout) {
        val current = _active.value ?: return
        val updated = transform(current)
        if (updated == current) return
        _active.value = updated
        repo.updateActiveWorkout(updated)
    }

    fun toggleSet(exIndex: Int, setIndex: Int) {
        val current = _active.value ?: return
        val exercise = current.exercises.getOrNull(exIndex) ?: return
        val set = exercise.sets.getOrNull(setIndex) ?: return
        val done = !set.done
        val now = System.currentTimeMillis()
        edit { WorkoutSession.setSetDone(it, exIndex, setIndex, done, now) }
        if (done) startRest(exercise.restSeconds ?: WorkoutSession.DEFAULT_REST_SECONDS, exercise.exerciseName)
    }

    fun patchSet(exIndex: Int, setIndex: Int, change: (LoggedSet) -> LoggedSet) =
        edit { WorkoutSession.patchSet(it, exIndex, setIndex, change) }

    fun addSet(exIndex: Int) = edit { WorkoutSession.addSet(it, exIndex) }

    fun removeSet(exIndex: Int, setIndex: Int) =
        edit { WorkoutSession.removeSet(it, exIndex, setIndex, System.currentTimeMillis()) }

    fun removeExercise(exIndex: Int) = edit { WorkoutSession.removeExercise(it, exIndex) }

    fun setNotes(exIndex: Int, notes: String?) = edit { WorkoutSession.setExerciseNotes(it, exIndex, notes) }

    fun addExercise(exercise: Exercise) = edit { WorkoutSession.addExerciseToSession(it, exercise) }

    // --- Rest timer ---

    private fun startRest(seconds: Int, exerciseName: String?) {
        if (seconds <= 0) return
        val timer = RestTimer(System.currentTimeMillis() + seconds * 1000L, seconds, exerciseName)
        RestTimerStore.timer.value = timer
        RestTimerAlerts.schedule(appContext, timer.endsAt, exerciseName)
    }

    fun adjustRest(deltaSeconds: Int) {
        val timer = RestTimerStore.timer.value ?: return
        val endsAt = maxOf(System.currentTimeMillis(), timer.endsAt + deltaSeconds * 1000L)
        val updated = timer.copy(endsAt = endsAt, totalSeconds = maxOf(1, timer.totalSeconds + deltaSeconds))
        RestTimerStore.timer.value = updated
        RestTimerAlerts.schedule(appContext, endsAt, timer.exerciseName)
    }

    fun skipRest() {
        RestTimerStore.timer.value = null
        RestTimerAlerts.cancel(appContext)
    }

    /** Called by the open screen when the countdown reaches zero: alert here, not by notification. */
    fun restEnded() {
        if (RestTimerStore.timer.value == null) return
        RestTimerStore.timer.value = null
        RestTimerAlerts.cancel(appContext)
        RestTimerAlerts.alertNow(appContext)
    }

    // --- Finish / discard ---

    fun finish() {
        val current = _active.value ?: return
        if (_finishing.value) return
        _finishing.value = true
        viewModelScope.launch {
            runCatching { repo.finishWorkout(current, exercisesById.value) }
                .onSuccess { result ->
                    skipRest()
                    _finished.value = result
                }
                .onFailure { _message.value = it.message ?: "Couldn't finish the workout." }
            _finishing.value = false
        }
    }

    fun discard(onDone: () -> Unit) {
        viewModelScope.launch {
            runCatching { repo.cancelActiveWorkout() }
                .onSuccess {
                    skipRest()
                    onDone()
                }
                .onFailure { _message.value = it.message ?: "Couldn't discard the workout." }
        }
    }

    /** "Update routine targets" on the summary: copies today's weights, times and distances. */
    fun updateRoutineTargets(routine: Routine, onDone: (Boolean) -> Unit) {
        val workout = _finished.value?.workout ?: return
        val exercises = WorkoutSession.routineTargetsFromWorkout(routine, workout)
        if (exercises == null) {
            onDone(false)
            return
        }
        viewModelScope.launch {
            runCatching { repo.updateRoutineExercises(routine.id, exercises) }
                .onSuccess { onDone(true) }
                .onFailure { _message.value = it.message ?: "Couldn't update the routine." }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                ActiveWorkoutViewModel(ServiceLocator.workoutRepository(), ServiceLocator.applicationContext)
            }
        }
    }
}
