package io.github.chenlongapps.modelatlas.ui.modeldetail

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.Backdrop
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.ui.components.glass.captureGlassBackdrop
import io.github.chenlongapps.modelatlas.ui.components.glass.glassControl
import io.github.chenlongapps.modelatlas.ui.components.glass.rememberGlassBackdrop
import io.github.chenlongapps.modelatlas.ui.modellist.CatalogMotion
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.model.LocalModelSharedTransition
import io.github.chenlongapps.modelatlas.ui.model.ModelIdentitySnapshot
import io.github.chenlongapps.modelatlas.ui.favorites.FavoriteActionState
import io.github.chenlongapps.modelatlas.ui.favorites.FavoriteDetailViewModel
import io.github.chenlongapps.modelatlas.ui.favorites.FavoriteHistoricalIdentity
import io.github.chenlongapps.modelatlas.ui.favorites.LocalFavoriteRemovalTransition
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import kotlinx.coroutines.launch

@Composable
internal fun ModelDetailRoute(modelId: String, onBack: () -> Unit, viewModel: ModelDetailViewModel = hiltViewModel(),
    favoriteViewModel: FavoriteDetailViewModel = hiltViewModel()) {
    DisposableEffect(viewModel, modelId) {
        viewModel.open(modelId)
        onDispose { viewModel.close(modelId) }
    }
    DisposableEffect(favoriteViewModel, modelId) {
        favoriteViewModel.open(modelId)
        onDispose { favoriteViewModel.close(modelId) }
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val favoriteState by favoriteViewModel.uiState.collectAsStateWithLifecycle()
    val favoriteRemoval = LocalFavoriteRemovalTransition.current
    ModelDetailScreen(
        state.takeIf { it.modelId == modelId } ?: ModelDetailUiState(modelId),
        onBack = onBack, onRetry = viewModel::retry,
        favoriteState = favoriteState.takeIf { it.modelId == modelId } ?: FavoriteActionState(modelId),
        onToggleFavorite = {
            favoriteViewModel.toggle(
                canAdd = state.status == ModelDetailStatus.CONTENT,
                onRemovalStarted = { favoriteRemoval?.begin(modelId) },
                onRemovalAborted = { favoriteRemoval?.clear(modelId) },
                onRemoved = onBack,
            )
        },
        onRetryFavorite = favoriteViewModel::retry,
    )
}

@Composable
internal fun ModelDetailScreen(
    uiState: ModelDetailUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = {},
    windowInsets: WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    initialIdentity: ModelIdentitySnapshot? = LocalModelSharedTransition.current?.initialIdentity,
    favoriteState: FavoriteActionState = FavoriteActionState(),
    onToggleFavorite: () -> Unit = {},
    onRetryFavorite: () -> Unit = {},
) {
    key(uiState.modelId) {
        ModelDetailBody(uiState, onBack, modifier, onRetry, windowInsets, initialIdentity?.takeIf { it.id == uiState.modelId },
            favoriteState, onToggleFavorite, onRetryFavorite)
    }
}

private enum class DetailTab(val label: Int) {
    OVERVIEW(R.string.detail_tab_overview),
    PROVIDERS(R.string.detail_tab_prices),
    BENCHMARKS(R.string.detail_tab_benchmarks),
}

@Composable
private fun ModelDetailBody(
    uiState: ModelDetailUiState,
    onBack: () -> Unit,
    modifier: Modifier,
    onRetry: () -> Unit,
    windowInsets: WindowInsets,
    initialIdentity: ModelIdentitySnapshot?,
    favoriteState: FavoriteActionState,
    onToggleFavorite: () -> Unit,
    onRetryFavorite: () -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { DetailTab.entries.size })
    val scope = rememberCoroutineScope()
    val activeTab = DetailTab.entries[pagerState.currentPage]
    val sharedListState = rememberLazyListState()
    // 只在公共头部未滚动时匹配身份；已滚动返回仍收缩外层容器，不强行恢复头部。
    val sharedElementsVisible by remember {
        derivedStateOf { sharedListState.firstVisibleItemIndex == 0 && sharedListState.firstVisibleItemScrollOffset == 0 }
    }
    // 列表状态留在标签内容外，避免切换／恢复时惰性布局的首次测量重置锚点。
    val overviewListState = rememberLazyListState()
    val providersListState = rememberLazyListState()
    val benchmarksListState = rememberLazyListState()
    val listStates = listOf(overviewListState, providersListState, benchmarksListState)
    val statusListState = rememberLazyListState()
    val stateHolder = rememberSaveableStateHolder()
    val layoutDirection = LocalLayoutDirection.current
    val background = MaterialTheme.colorScheme.surfaceContainerLowest
    val headerBackdrop = rememberGlassBackdrop(background)
    val sectionBackdrop = rememberGlassBackdrop(background)
    val density = LocalDensity.current
    var tabHeight by remember { mutableStateOf(Dimensions.MinTouchTarget + Spacing.ExtraSmall * 2) }
    val savedShape by animateIntAsState(
        if (favoriteState.isFavorite) 32 else 50,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(), label = "Favorite corners",
    )
    val containerColor = if (LocalModelSharedTransition.current != null) Color.Transparent else background
    val hasContent = uiState.status == ModelDetailStatus.CONTENT
    val model = uiState.detail.takeIf { hasContent }
    val favoriteDescription = stringResource(when {
        favoriteState.isSaving -> R.string.favorite_saving
        favoriteState.isFavorite -> R.string.favorite_saved
        else -> R.string.favorite_not_saved
    })
    var nameBounds by remember { mutableStateOf<Rect?>(null) }
    val collapseProgress by rememberDetailCollapseProgress(sharedListState, nameBounds)
    val sectionScrollConnection = remember(sharedListState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // 上滑先滚走公共头部，再滚正文；下滑由正文先消费，到顶后交还外层列表。
                if (available.y >= 0f) return Offset.Zero
                val consumed = sharedListState.dispatchRawDelta(-available.y)
                return Offset(0f, -consumed)
            }
        }
    }
    Scaffold(
        modifier = modifier.testTag("model-detail-screen"),
        containerColor = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        contentWindowInsets = windowInsets,
    ) { padding ->
        Column(Modifier.fillMaxSize().consumeWindowInsets(padding)) {
            val showSummary by remember { derivedStateOf { sharedListState.firstVisibleItemIndex == 0 } }
            val barBackdrop = when {
                !hasContent -> null
                showSummary -> headerBackdrop
                else -> sectionBackdrop
            }
            DetailHeaderBar(onBack, padding.calculateTopPadding(), model?.name, { if (hasContent) collapseProgress else 0f },
                barBackdrop,
                Modifier.zIndex(1f).padding(start = padding.calculateStartPadding(layoutDirection),
                    end = padding.calculateEndPadding(layoutDirection))) {
                IconToggleButton(
                    checked = favoriteState.isFavorite,
                    onCheckedChange = { onToggleFavorite() },
                    enabled = favoriteState.isLoaded && !favoriteState.isSaving && (hasContent || favoriteState.isFavorite),
                    modifier = Modifier.size(Dimensions.MinTouchTarget)
                        .glassControl(barBackdrop, RoundedCornerShape(savedShape.coerceIn(0, 50)))
                        .testTag("detail-favorite").semantics {
                        stateDescription = favoriteDescription
                    },
                ) {
                    val saved = favoriteState.isFavorite
                    val scale = animateFloatAsState(if (saved) 1.08f else 1f,
                        CatalogMotion.favorite, label = "Favorite size")
                    Crossfade(saved, Modifier.graphicsLayer {
                        scaleX = scale.value
                        scaleY = scaleX
                    }, tween(CatalogMotion.FadeIn), label = "Favorite icon") { filled ->
                        Icon(painterResource(if (filled) R.drawable.ic_favorite_filled else R.drawable.ic_favorite),
                            if (filled != saved) null else stringResource(
                                if (filled) R.string.favorite_remove else R.string.favorite_add))
                    }
                }
            }
            if (favoriteState.hasReadError || favoriteState.hasWriteError) {
                Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.PageGutter).semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(stringResource(if (favoriteState.hasReadError) R.string.favorite_read_error else R.string.favorite_write_error),
                        color = MaterialTheme.colorScheme.error)
                    if (favoriteState.hasReadError) TextButton(onClick = onRetryFavorite) { Text(stringResource(R.string.retry)) }
                }
            }
            if (model != null) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val viewportHeight = maxHeight
                    LazyColumn(
                        state = sharedListState,
                        modifier = Modifier.fillMaxSize().testTag("model-detail-scroll"),
                        contentPadding = PaddingValues(
                            start = padding.calculateStartPadding(layoutDirection),
                            end = padding.calculateEndPadding(layoutDirection),
                        ),
                    ) {
                        item(key = "header") {
                            Box(Modifier.captureGlassBackdrop(headerBackdrop)) {
                                ModelDetailHeader(model, { collapseProgress }, onNameBoundsChanged = { nameBounds = it },
                                    sharedElementsEnabled = sharedElementsVisible)
                            }
                        }
                        item(key = "tabs") {
                            DetailTabs(pagerState, sectionBackdrop, Modifier.zIndex(1f).onSizeChanged {
                                tabHeight = with(density) { it.height.toDp() }
                            }, onSelect = { selected ->
                                scope.launch { pagerState.animateScrollToPage(selected.ordinal) }
                            })
                        }
                        item(key = "sections") {
                            // 只有标签正文参与横向分页；有界视口让正文继续使用惰性列表。
                            HorizontalPager(
                                state = pagerState,
                                // 正文延伸到标签背后，外层按扣除重叠后的高度计算滚动终点。
                                modifier = Modifier.fillMaxWidth().layout { measurable, constraints ->
                                    val page = measurable.measure(constraints)
                                    val overlap = tabHeight.roundToPx().coerceAtMost(page.height)
                                    layout(page.width, page.height - overlap) { page.place(0, -overlap) }
                                }.height(viewportHeight).captureGlassBackdrop(sectionBackdrop)
                                    .testTag("model-detail-pager").nestedScroll(sectionScrollConnection),
                                key = { DetailTab.entries[it].name },
                            ) { page ->
                                val tab = DetailTab.entries[page]
                                stateHolder.SaveableStateProvider(tab.name) {
                                    LazyColumn(
                                        state = listStates[page],
                                        modifier = Modifier.fillMaxSize().then(
                                            if (tab == activeTab) Modifier.testTag("model-detail-content")
                                            else Modifier.clearAndSetSemantics {},
                                        ),
                                        contentPadding = PaddingValues(top = tabHeight + Spacing.SectionGap,
                                            bottom = padding.calculateBottomPadding() + Spacing.SubpageBottom),
                                        verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
                                    ) {
                                        when (tab) {
                                            DetailTab.OVERVIEW -> overviewItems(model)
                                            DetailTab.PROVIDERS -> providerItems(model)
                                            DetailTab.BENCHMARKS -> benchmarkItems(model)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                stateHolder.SaveableStateProvider("status") {
                    LazyColumn(
                        state = statusListState,
                        modifier = Modifier.weight(1f).fillMaxWidth().testTag("model-detail-content"),
                        // 返回栏独立占据顶部安全区，列表视口从其下方开始，滚动定位不会被固定栏遮挡。
                        contentPadding = PaddingValues(
                            start = padding.calculateStartPadding(layoutDirection),
                            end = padding.calculateEndPadding(layoutDirection),
                            top = if (uiState.status == ModelDetailStatus.LOADING && initialIdentity != null) 0.dp else Spacing.SectionGap,
                            bottom = padding.calculateBottomPadding() + Spacing.SubpageBottom,
                        ),
                        verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
                    ) {
                        if (uiState.status == ModelDetailStatus.LOADING && initialIdentity != null) {
                            item(key = "header") {
                                ModelDetailHeader(null, { 0f }, onNameBoundsChanged = {}, initialIdentity = initialIdentity)
                            }
                        }
                        when (uiState.status) {
                            ModelDetailStatus.LOADING -> item(key = "loading") {
                                DetailSection(stringResource(R.string.detail_loading)) { CircularProgressIndicator() }
                            }
                            ModelDetailStatus.ERROR -> item(key = "error") {
                                DetailSection(stringResource(R.string.model_list_error_title)) {
                                    Text(stringResource(R.string.detail_read_error))
                                    Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                                }
                            }
                            ModelDetailStatus.NOT_FOUND -> item(key = "missing") {
                                DetailSection(stringResource(if (favoriteState.isFavorite) R.string.favorite_unavailable else R.string.detail_missing_title)) {
                                    favoriteState.identity?.let { FavoriteHistoricalIdentity(it, showModelId = false) }
                                    Text(stringResource(R.string.detail_missing))
                                    Button(onClick = onBack) { Text(stringResource(R.string.navigate_back)) }
                                }
                            }
                            ModelDetailStatus.CONTENT -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberDetailCollapseProgress(listState: LazyListState, nameBounds: Rect?): State<Float> {
    val approachDistance = with(LocalDensity.current) { 24.dp.toPx() }
    return remember(listState, nameBounds, approachDistance) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f else nameBounds?.let { bounds ->
                // 标题接近列表顶边时开始交接，完全滚出后收起；不受描述／参数卡高度影响。
                val progress = ((listState.firstVisibleItemScrollOffset - bounds.top + approachDistance) /
                    (bounds.height + approachDistance)).coerceIn(0f, 1f)
                FastOutSlowInEasing.transform(progress)
            } ?: 0f
        }
    }
}

@Composable
private fun DetailTabs(pager: PagerState, backdrop: Backdrop?, modifier: Modifier, onSelect: (DetailTab) -> Unit) {
    val minimumTabWidth = 88.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = Spacing.PageGutter).testTag("model-detail-tabs")
        .glassControl(backdrop).padding(Spacing.ExtraSmall)) {
        val count = DetailTab.entries.size
        val tabWidth = maxOf(maxWidth / count, minimumTabWidth)
        val density = LocalDensity.current
        LaunchedEffect(pager.currentPage, tabWidth, maxWidth, density) {
            val target = with(density) { (tabWidth * (pager.currentPage + 0.5f) - maxWidth / 2).roundToPx() }
            scroll.animateScrollTo(target.coerceIn(0, scroll.maxValue))
        }
        Row(Modifier.horizontalScroll(scroll).selectableGroup().drawBehind {
            val position = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, count - 1f)
            val index = if (layoutDirection == LayoutDirection.Rtl) count - 1 - position else position
            val width = size.width / count
            drawRoundRect(colors.primaryContainer, Offset(width * index, 0f), Size(width, size.height),
                CornerRadius(size.height / 2))
        }) {
            DetailTab.entries.forEach { tab ->
                val selected = pager.currentPage == tab.ordinal
                val interactions = remember { MutableInteractionSource() }
                val pressed by interactions.collectIsPressedAsState()
                val focused by interactions.collectIsFocusedAsState()
                val hovered by interactions.collectIsHoveredAsState()
                Box(
                    Modifier.width(tabWidth).heightIn(min = Dimensions.MinTouchTarget).testTag("detail-tab:${tab.name}")
                        .clip(CircleShape).drawBehind {
                            if (pressed || focused || hovered) {
                                drawRect(colors.onSurface, alpha = if (pressed || focused) .12f else .08f)
                            }
                        }.selectable(selected, interactions, indication = null, role = Role.Tab, onClick = { onSelect(tab) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(tab.label),
                        Modifier.fillMaxWidth().padding(horizontal = Spacing.ExtraSmall, vertical = Spacing.Small),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

private fun LazyListScope.providerItems(model: ModelDetail) {
    if (model.providers.all { it.offerings.isEmpty() }) item(key = "providers") {
        DetailSection(stringResource(R.string.detail_providers)) {
            Text(stringResource(R.string.detail_no_providers))
        }
    }
    if (model.providers.any { it.offerings.isNotEmpty() }) item(key = "price-unit") {
        Text(stringResource(R.string.model_list_price_unit), Modifier.padding(horizontal = Spacing.ExtraLarge),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    model.providers.forEach { provider ->
        provider.offerings.forEach { offering ->
            item(key = "offering:${provider.id.length}:${provider.id}${offering.id}") {
                ModelServiceCard(offering, provider.id, provider.name,
                    Modifier.testTag("model-service:${provider.id.length}:${provider.id}${offering.id}"))
            }
        }
    }
}

@Composable
private fun DetailSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = Spacing.PageGutter), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(Spacing.RoomyCardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
