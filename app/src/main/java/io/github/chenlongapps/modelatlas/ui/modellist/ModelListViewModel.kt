package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.repository.CatalogRateLimitException
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import io.github.chenlongapps.modelatlas.ui.model.isCatalogDatabaseFailure
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

data class ModelListUiState(
    val models: List<ModelSummary> = emptyList(),
    val isLoading: Boolean = true,
    val error: ModelListError? = null,
    val refreshMode: RefreshMode = RefreshMode.IDLE,
    val showSkeleton: Boolean = false,
    val automaticUpdate: Boolean = false,
    val message: ModelListMessage? = null,
    val refreshError: ModelListError? = null,
    val query: ModelListQuery = ModelListQuery(),
    val hasDatabaseError: Boolean = false,
) {
    val isManualRefreshing get() = refreshMode == RefreshMode.MANUAL
    val visibleModels: List<ModelSummary> get() = filterModels(models, query)
}

enum class RefreshMode { IDLE, AUTOMATIC, MANUAL }
enum class ModelListError { NETWORK, SERVER, INVALID_DATA, RATE_LIMITED, STORAGE }
enum class ModelListMessage { UPDATED, UP_TO_DATE }

@HiltViewModel
class ModelListViewModel @Inject constructor(
    private val modelRepository: ModelRepository,
    private val savedStateHandle: SavedStateHandle,
    @IoDispatcher private val worker: CoroutineDispatcher,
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
        // 下拉接管在途请求，包括提交后重读快照的窗口。
        if (_uiState.value.refreshMode == RefreshMode.AUTOMATIC) {
            _uiState.update { it.copy(refreshMode = RefreshMode.MANUAL) }
            return
        }
        launchLoad {
            _uiState.update {
                it.copy(refreshMode = RefreshMode.MANUAL, error = null, message = null,
                    automaticUpdate = false, refreshError = null)
            }
            refreshCatalog()
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null, refreshError = null, automaticUpdate = false) }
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
                    it.copy(models = models, isLoading = false, error = null, automaticUpdate = false, message = null, refreshError = null,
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
        val skeleton = viewModelScope.launch {
            delay(SKELETON_DELAY_MS)
            _uiState.update { if (it.isLoading) it.copy(showSkeleton = true) else it }
        }
        try {
            // 从检查缓存到读取投影连续在后台执行，不排队等待主线程完成首帧组合。
            val (hasLocalCatalog, models) = withContext(worker) {
                val local = modelRepository.hasLocalCatalog()
                if (!local) modelRepository.refresh()
                // 其他页可先读取已就绪的缓存，列表独立等待自己的投影。
                _canReadCatalog.value = true
                local to modelRepository.observeModels().first()
            }
            hasDisplaySnapshot = true
            _uiState.update {
                it.copy(models = models, isLoading = false, showSkeleton = false,
                    refreshMode = if (hasLocalCatalog) RefreshMode.AUTOMATIC else RefreshMode.IDLE)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // 首次尝试失败后允许其他页读取本地空结果或显示自己的重试。
            _canReadCatalog.value = true
            _uiState.update {
                it.copy(isLoading = false, showSkeleton = false, error = error.toListError(), hasDatabaseError = error.isCatalogDatabaseFailure())
            }
        } finally {
            skeleton.cancel()
        }
        if (_uiState.value.refreshMode != RefreshMode.IDLE) refreshCatalog()
    }

    private fun launchLoad(block: suspend () -> Unit) {
        if (loadJob?.isCompleted == false) return
        // 先登记任务，再发布状态。请求与随后读取快照共用同一个任务。
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) { block() }
        loadJob = job
        job.start()
    }

    private suspend fun refreshCatalog() {
        try {
            val changed = modelRepository.refresh()
            // 即使本轮未写库，其他入口提交的快照也可能比当前列表新。
            val models = modelRepository.observeModels().first()
            _uiState.update {
                val displayChanged = models != it.models
                val updated = changed || displayChanged
                it.copy(
                    models = if (displayChanged) models else it.models,
                    refreshMode = RefreshMode.IDLE,
                    automaticUpdate = it.refreshMode == RefreshMode.AUTOMATIC && updated,
                    message = when {
                        !it.isManualRefreshing -> null
                        updated -> ModelListMessage.UPDATED
                        else -> ModelListMessage.UP_TO_DATE
                    },
                )
            }
        } catch (cancelled: CancellationException) {
            _uiState.update { it.copy(refreshMode = RefreshMode.IDLE) }
            throw cancelled
        } catch (error: Exception) {
            _uiState.update {
                it.copy(refreshMode = RefreshMode.IDLE, refreshError = if (it.isManualRefreshing) error.toListError() else null)
            }
        }
    }

    private companion object {
        const val SKELETON_DELAY_MS = 240L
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
