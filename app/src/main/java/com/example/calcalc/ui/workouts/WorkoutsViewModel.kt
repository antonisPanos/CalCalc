package com.example.calcalc.ui.workouts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.calcalc.ServiceLocator
import com.example.calcalc.data.WorkoutRepository
import com.example.calcalc.data.model.Exercise
import com.example.calcalc.data.model.Routine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The routine library and exercise list, shared by the Workouts tab and the routine screen. */
class WorkoutsViewModel(private val repo: WorkoutRepository) : ViewModel() {

    /** Null until the first snapshot, so the screen can tell "loading" from "no routines". */
    val routines: StateFlow<List<Routine>?> = repo.routinesFlow()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val exercisesById: StateFlow<Map<String, Exercise>> = repo.exercisesFlow()
        .map { list -> list.associateBy { it.id } }
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** One-shot failure text, shown as a snackbar. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun consumeMessage() {
        _message.value = null
    }

    fun setArchived(id: String, archived: Boolean) {
        viewModelScope.launch {
            runCatching { repo.setRoutineArchived(id, archived) }
                .onFailure { _message.value = it.message ?: "Couldn't update the routine." }
        }
    }

    fun delete(id: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            runCatching { repo.deleteRoutine(id) }
                .onSuccess { onDone() }
                .onFailure { _message.value = it.message ?: "Couldn't delete the routine." }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { WorkoutsViewModel(ServiceLocator.workoutRepository()) }
        }
    }
}
