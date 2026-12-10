package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.repository.CatalogRateLimitException
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import io.github.chenlongapps.modelatlas.ui.model.isCatalogDatabaseFailure
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

data class ModelListUiState(
    val models: List<ModelSummary> = emptyList(),
    val isLoading: Boolean = true,
    val error: ModelListError? = null,
    val isRefreshing: Boolean = false,
    val message: ModelListMessage? = null,
    val refreshError: ModelListError? = null,
    val query: ModelListQuery = ModelListQuery(),
    val hasDatabaseError: Boolean = false,
) {
    val visibleModels: List<ModelSummary> get() = filterModels(models, query)
}

enum class ModelListError { NETWORK, SERVER, INVALID_DATA, RATE_LIMITED, STORAGE }
enum class ModelListMessage { UPDATED, UP_TO_DATE }

@HiltViewModel
class ModelListViewModel @Inject constructor(
    private val modelRepository: ModelRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ModelListUiState(query = restoreQuery()))
    val uiState: StateFlow<ModelListUiState> = _uiState.asStateFlow()
    private val _canReadCatalog = MutableStateFlow(false)
    internal val canReadCatalog: StateFlow<Boolean> = _canReadCatalog.asStateFlow()
    private var loadJob: Job? = null
    private var hasDisplaySnapshot = false

    init { loadInitial() }

    fun setQuery(query: ModelListQuery) {
        val normalized = query.withModalityCategories()
        if (_uiState.value.query == normalized) return
        // 仅保存小型查询条件，不保存目录或结果；展示快照由本次 ViewModel 持有。
        savedStateHandle[QUERY_KEY] = ModelListQueryJson.encodeToString(normalized)
        _uiState.update { it.copy(query = normalized) }
    }

    private fun restoreQuery(): ModelListQuery = savedStateHandle.get<String>(QUERY_KEY)
        ?.let(::restoreModelListQuery) ?: ModelListQuery()

    fun retry() = refresh()

    fun refresh() {
        if (!hasDisplaySnapshot) {
            loadInitial()
            return
        }
        launchLoad {
            _uiState.update { it.copy(isRefreshing = true, error = null, message = null, refreshError = null) }
            refreshCatalog(automatic = false)
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null, refreshError = null) }
    }

    /** Debug 用户主动刷新后只发布本地快照，不再次联网。 */
    fun onCatalogRefreshedExternally() = reloadLocalSnapshot()

    /** Debug 用户主动修改记录后只发布本地快照，不恢复持续目录观察。 */
    fun onCatalogMutatedExternally() = reloadLocalSnapshot()

    private fun reloadLocalSnapshot() {
        viewModelScope.launch {
            loadJob?.join()
            try {
                val models = modelRepository.observeModels().first()
                hasDisplaySnapshot = true
                _uiState.update {
                    it.copy(models = models, isLoading = false, error = null, message = null, refreshError = null,
                        hasDatabaseError = false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    if (hasDisplaySnapshot) it.copy(refreshError = ModelListError.STORAGE)
                    else it.copy(isLoading = false, error = ModelListError.STORAGE,
                        hasDatabaseError = error.isCatalogDatabaseFailure())
                }
            }
        }
    }

    private fun loadInitial() = launchLoad {
        _uiState.update {
            it.copy(isLoading = true, error = null, message = null, refreshError = null, hasDatabaseError = false)
        }
        try {
            val hasLocalCatalog = modelRepository.hasLocalCatalog()
            if (!hasLocalCatalog) modelRepository.refresh()
            // 其他页可先读取已就绪的缓存，列表独立等待自己的投影。
            _canReadCatalog.value = true
            val models = modelRepository.observeModels().first()
            hasDisplaySnapshot = true
            _uiState.update { it.copy(models = models, isLoading = false, isRefreshing = hasLocalCatalog) }
            if (hasLocalCatalog) refreshCatalog(automatic = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // 首次尝试失败后允许其他页读取本地空结果或显示自己的重试。
            _canReadCatalog.value = true
            _uiState.update {
                it.copy(isLoading = false, error = error.toListError(), hasDatabaseError = error.isCatalogDatabaseFailure())
            }
        }
    }

    private fun launchLoad(block: suspend () -> Unit) {
        if (loadJob?.isCompleted == false) return
        // 先登记任务，再发布状态。请求与随后读取快照共用同一个任务。
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) { block() }
        loadJob = job
        job.start()
    }

    private suspend fun refreshCatalog(automatic: Boolean) {
        try {
            publishRefreshed(modelRepository.refresh(), automatic)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (!automatic) _uiState.update { it.copy(refreshError = error.toListError()) }
        } finally {
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }

    private suspend fun publishRefreshed(changed: Boolean, automatic: Boolean) {
        val models = modelRepository.observeModels().first()
        _uiState.update {
            // 即使本轮未写库，其他入口提交的快照也可能比当前列表新。
            val displayChanged = models != it.models
            it.copy(
                models = if (displayChanged) models else it.models,
                message = when {
                    changed || displayChanged -> ModelListMessage.UPDATED
                    automatic -> null
                    else -> ModelListMessage.UP_TO_DATE
                },
            )
        }
    }

    private companion object {
        const val QUERY_KEY = "model-list-query"
    }
}

internal fun Exception.toListError() = when (this) {
    is CatalogRateLimitException -> ModelListError.RATE_LIMITED
    is SerializationException -> ModelListError.INVALID_DATA
    is HttpException -> ModelListError.SERVER
    is IOException -> ModelListError.NETWORK
    else -> ModelListError.STORAGE
}
