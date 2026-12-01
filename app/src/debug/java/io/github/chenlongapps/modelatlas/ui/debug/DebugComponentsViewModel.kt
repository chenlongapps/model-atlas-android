package io.github.chenlongapps.modelatlas.ui.debug

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.data.repository.BenchmarkRepository
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface DebugComponentsUiState {
    data object Loading : DebugComponentsUiState
    data object ReadFailed : DebugComponentsUiState
    data class Loaded(val samples: Map<DebugComponentSection, AssistantDataComponent>) : DebugComponentsUiState
}

@HiltViewModel
internal class DebugComponentsViewModel @Inject constructor(
    private val models: ModelRepository,
    private val benchmarks: BenchmarkRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {
    private val _state = MutableStateFlow<DebugComponentsUiState>(DebugComponentsUiState.Loading)
    val state = _state.asStateFlow()
    private var readJob: Job? = null

    fun load() {
        if (readJob?.isActive == true) return
        _state.value = DebugComponentsUiState.Loading
        readJob = viewModelScope.launch {
            _state.value = try {
                DebugComponentsUiState.Loaded(withContext(ioDispatcher) {
                    readDebugComponentSamples(models, benchmarks)
                })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                DebugComponentsUiState.ReadFailed
            }
        }
    }
}
