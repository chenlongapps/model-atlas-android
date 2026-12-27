package io.github.chenlongapps.modelatlas.ui.debug

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.data.model.*
import io.github.chenlongapps.modelatlas.ui.ModelAtlasScaffold
import io.github.chenlongapps.modelatlas.ui.favorites.FavoriteActionState
import io.github.chenlongapps.modelatlas.ui.favorites.FavoritesUiState
import io.github.chenlongapps.modelatlas.ui.modeldetail.*
import io.github.chenlongapps.modelatlas.ui.modellist.*
import io.github.chenlongapps.modelatlas.ui.startup.LocalStartup
import io.github.chenlongapps.modelatlas.ui.startup.StartupTransition
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 只在内存中模拟发布和写入时序，列表和详情沿用应用的共享转场。 */
@Composable
internal fun CatalogMotionPreview() {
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
    fun refresh(result: Int) {
        task?.cancel()
        task = scope.launch {
            if (result == R.string.debug_cold) {
                if (enabled) startup = StartupTransition()
                state = ModelListUiState(showSkeleton = true)
                delay(450)
                state = ModelListUiState(seed, isLoading = false)
            }
            state = state.copy(refreshMode = RefreshMode.AUTOMATIC, message = null, refreshError = null)
            delay(if (result == R.string.debug_cold) 80 else 1800)
            state = state.copy(refreshMode = RefreshMode.IDLE)
            when (result) {
                R.string.debug_failure -> state = state.copy(refreshError = ModelListError.NETWORK)
                R.string.debug_same -> state = state.copy(message = ModelListMessage.UP_TO_DATE)
                else -> insert(1)
            }
        }
    }
    Column {
        Row(Modifier.padding(horizontal = Spacing.PageGutter)) {
            TextButton(onClick = { insert(1) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.debug_insert)) }
            TextButton(onClick = { state = state.copy(models = state.models.drop(1)) }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.debug_remove))
            }
            Box(Modifier.weight(1f)) {
                var menu by remember { mutableStateOf(false) }
                TextButton(onClick = { menu = true }) { Text(stringResource(R.string.debug_more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    @Composable fun option(label: Int, action: () -> Unit) {
                        DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { menu = false; action() })
                    }
                    option(R.string.debug_batch) { insert(3) }
                    option(R.string.debug_change) {
                        val first = state.models.firstOrNull() ?: return@option
                        state = state.copy(models = listOf(first.copy(
                            price = first.price?.copy(input = (first.price.input ?: 0.0) + .5),
                            contextLimitTokens = first.contextLimitTokens?.plus(16000),
                        )) + state.models.drop(1))
                    }
                    option(R.string.debug_swap) { state = state.copy(models = state.models.take(2).reversed() + state.models.drop(2)) }
                    option(if (state.query.isActive) R.string.debug_clear_filter else R.string.debug_filter) {
                        state = state.copy(query = if (state.query.isActive) ModelListQuery() else ModelListQuery(weights = WeightFilter.OPEN))
                    }
                    HorizontalDivider()
                    option(if (saved == null) R.string.debug_star else R.string.debug_unstar) {
                        save(if (saved == null) state.models.getOrNull(1) else null)
                    }
                    option(R.string.debug_rapid) {
                        scope.launch {
                            repeat(8) {
                                save(if (saved == null) state.models.getOrNull(1) else null)
                                delay(85)
                            }
                        }
                    }
                    HorizontalDivider()
                    Text(stringResource(R.string.debug_simulate), Modifier.padding(Spacing.CardPadding), style = MaterialTheme.typography.labelLarge)
                    for (result in listOf(R.string.debug_new, R.string.debug_cold, R.string.debug_same, R.string.debug_failure)) {
                        option(result) { refresh(result) }
                    }
                    HorizontalDivider()
                    option(if (enabled) R.string.debug_disable else R.string.debug_enable) { enabled = !enabled }
                }
            }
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
                    onQueryChange = { state = state.copy(query = it) }, onRefresh = { refresh(R.string.debug_new) },
                    onDismissNotice = { state = state.copy(message = null, refreshError = null) },
                    favoritesState = FavoritesUiState(false, listOfNotNull(saved)), onModelClick = open,
                    motionEnabled = enabled)
            }
        }
    }
}
