package io.github.chenlongapps.modelatlas.ui.debug

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import io.github.chenlongapps.modelatlas.data.model.*
import io.github.chenlongapps.modelatlas.ui.ModelAtlasScaffold
import io.github.chenlongapps.modelatlas.ui.startup.LocalStartup
import io.github.chenlongapps.modelatlas.ui.startup.StartupTransition
import io.github.chenlongapps.modelatlas.ui.favorites.FavoriteActionState
import io.github.chenlongapps.modelatlas.ui.favorites.FavoritesUiState
import io.github.chenlongapps.modelatlas.ui.modeldetail.*
import io.github.chenlongapps.modelatlas.ui.modellist.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 只在内存中模拟发布和写入时序，列表和详情沿用应用的共享转场。 */
@Composable
internal fun CatalogMotionPreview(close: () -> Unit) {
    fun sample(i: Int) = ModelSummary("lab/$i", "Atlas $i", contextLimitTokens = 32000,
        openWeights = i % 2 == 0, price = ModelPriceSummary("demo", "Demo", false, 1.0, 2.0))
    val seed = remember { List(40, ::sample) }
    var state by remember { mutableStateOf(ModelListUiState(seed, isLoading = false)) }
    var saved by remember { mutableStateOf<FavoriteModel?>(null) }
    var enabled by remember { mutableStateOf(true) }
    var next by remember { mutableIntStateOf(seed.size) }
    val scope = rememberCoroutineScope()
    var startup by remember { mutableStateOf<StartupTransition?>(null) }
    var task by remember { mutableStateOf<Job?>(null) }
    fun save(model: ModelSummary?) {
        saved = model?.let { FavoriteModel(FavoriteIdentity(it.id, it.name, it.lab), 1, it) }
    }
    fun insert(count: Int) {
        state = state.copy(models = List(count) { sample(next++) } + state.models)
    }
    fun refresh(result: String) {
        task?.cancel()
        task = scope.launch {
            if (result == "冷启动") {
                if (enabled) startup = StartupTransition()
                state = ModelListUiState(showSkeleton = true)
                delay(450)
                state = ModelListUiState(seed, isLoading = false)
            }
            state = state.copy(refreshMode = RefreshMode.AUTOMATIC, message = null, refreshError = null)
            delay(if (result == "冷启动") 80 else 1800)
            state = state.copy(refreshMode = RefreshMode.IDLE)
            when (result) {
                "失败" -> state = state.copy(refreshError = ModelListError.NETWORK)
                "无变化" -> state = state.copy(message = ModelListMessage.UP_TO_DATE)
                else -> insert(1)
            }
        }
    }
    Column(Modifier.statusBarsPadding()) {
        LazyRow {
            item { TextButton(onClick = close) { Text("返回") } }
            item { TextButton(onClick = { insert(1) }) { Text("新增") } }
            item { TextButton(onClick = { insert(3) }) { Text("批量新增") } }
            item { TextButton(onClick = { state = state.copy(models = state.models.drop(1)) }) { Text("下架") } }
            item { TextButton(onClick = {
                val first = state.models.firstOrNull() ?: return@TextButton
                state = state.copy(models = listOf(first.copy(
                    price = first.price?.copy(input = (first.price.input ?: 0.0) + .5),
                    contextLimitTokens = first.contextLimitTokens?.plus(16000),
                )) + state.models.drop(1))
            }) { Text("更新") } }
            item { TextButton(onClick = {
                state = state.copy(models = state.models.take(2).reversed() + state.models.drop(2))
            }) { Text("交换") } }
            item { TextButton(onClick = {
                save(if (saved == null) state.models.getOrNull(1) else null)
            }) { Text(if (saved == null) "收藏" else "取消收藏") } }
            item { TextButton(onClick = {
                scope.launch {
                    repeat(8) {
                        save(if (saved == null) state.models.getOrNull(1) else null)
                        delay(85)
                    }
                }
            }) { Text("快速切换") } }
            for (result in listOf("刷新", "冷启动", "无变化", "失败")) {
                item { TextButton(onClick = { refresh(result) }) { Text(result) } }
            }
            item { TextButton(onClick = {
                state = state.copy(query = if (state.query.isActive) ModelListQuery()
                    else ModelListQuery(weights = WeightFilter.OPEN))
            }) { Text("筛选") } }
            item { TextButton(onClick = { enabled = !enabled }) { Text(if (enabled) "关闭目录动画" else "开启目录动画") } }
        }
        ModelAtlasScaffold(detailContent = { id, back ->
            val model = state.models.find { it.id == id }
            val identity = saved?.identity?.takeIf { it.id == id }
            ModelDetailScreen(ModelDetailUiState(id,
                if (model == null) ModelDetailStatus.NOT_FOUND else ModelDetailStatus.CONTENT,
                model?.let { ModelDetail(id, it.name, fetchedAtEpochMillis = 0L) }),
                onBack = back, favoriteState = FavoriteActionState(id, true, identity),
                onToggleFavorite = {
                    save(if (identity == null) model else null)
                    back()
                })
        }) { padding, list, open ->
            val entrance = startup?.takeIf { it.active && enabled }
            CompositionLocalProvider(LocalStartup provides entrance) {
                entrance?.Play(list)
                ModelListScreen(state, windowInsets = WindowInsets(0), listState = list, bottomOverlayPadding = padding,
                    onQueryChange = { state = state.copy(query = it) }, onRefresh = { refresh("刷新") },
                    onDismissNotice = { state = state.copy(message = null, refreshError = null) },
                    favoritesState = FavoritesUiState(false, listOfNotNull(saved)), onModelClick = open,
                    motionEnabled = enabled)
            }
        }
    }
}
