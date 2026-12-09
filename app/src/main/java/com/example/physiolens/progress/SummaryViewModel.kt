package com.example.physiolens.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.exercise.ExerciseCatalog
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Exercise titles by id, so a shared summary says "Heel slides" and never an id (FR-060). */
@HiltViewModel
class ExerciseNamesViewModel @Inject constructor(private val catalog: ExerciseCatalog) : ViewModel() {

    private val _names = MutableStateFlow<Map<String, String>>(emptyMap())
    val names: StateFlow<Map<String, String>> = _names.asStateFlow()

    init {
        viewModelScope.launch {
            // Offline or unavailable: the summary falls back to "Another exercise" for each one.
            _names.value = runCatching { catalog.exercises().associate { it.id to it.title } }.getOrDefault(emptyMap())
        }
    }
}
