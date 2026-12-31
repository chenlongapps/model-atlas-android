package io.github.chenlongapps.modelatlas.ui.modellist

import io.github.chenlongapps.modelatlas.ui.components.AtlasPageTitle

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.components.glass.captureGlassBackdrop
import io.github.chenlongapps.modelatlas.ui.components.glass.glassControl
import io.github.chenlongapps.modelatlas.ui.components.glass.rememberGlassBackdrop
import io.github.chenlongapps.modelatlas.ui.debug.DebugFeature
import io.github.chenlongapps.modelatlas.ui.startup.LocalStartup
import io.github.chenlongapps.modelatlas.ui.startup.StartupMotion
import io.github.chenlongapps.modelatlas.ui.startup.StartupPhase
import io.github.chenlongapps.modelatlas.ui.startup.catalogPhase
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.ui.startup.StartupTransition
import io.github.chenlongapps.modelatlas.ui.startup.startup
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Layout
import io.github.chenlongapps.modelatlas.ui.model.LocalModelSharedTransition
import io.github.chenlongapps.modelatlas.ui.model.ModelIdentitySnapshot
import io.github.chenlongapps.modelatlas.ui.favorites.FavoriteHistoricalIdentity
import io.github.chenlongapps.modelatlas.ui.favorites.FavoritesUiState
import io.github.chenlongapps.modelatlas.ui.favorites.FavoritesViewModel
import io.github.chenlongapps.modelatlas.ui.favorites.LocalFavoriteRemovalTransition
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ModelListRoute(
    modifier: Modifier = Modifier,
    bottomOverlayPadding: Dp = 0.dp,
    viewModel: ModelListViewModel = hiltViewModel(),
    listState: LazyListState = rememberLazyListState(),
    onModelClick: (String) -> Unit = {},
    favoritesViewModel: FavoritesViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val favoritesState by favoritesViewModel.uiState.collectAsStateWithLifecycle()
    ModelListScreen(
        uiState = uiState,
        onRetry = viewModel::retry,
        onRefresh = viewModel::refresh,
        onDismissNotice = viewModel::clearMessage,
        onQueryChange = viewModel::setQuery,
        modifier = modifier,
        bottomOverlayPadding = bottomOverlayPadding,
        listState = listState,
        onModelClick = onModelClick,
        favoritesState = favoritesState,
        onRetryFavorites = favoritesViewModel::retry,
    )
}

@Composable
internal fun ModelListScreen(
    uiState: ModelListUiState,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = {},
    windowInsets: WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    onRefresh: () -> Unit = {},
    onDismissNotice: () -> Unit = {},
    bottomOverlayPadding: Dp = 0.dp,
    listState: LazyListState = rememberLazyListState(),
    onQueryChange: (ModelListQuery) -> Unit = {},
    onModelClick: (String) -> Unit = {},
    favoritesState: FavoritesUiState = FavoritesUiState(isLoading = false),
    onRetryFavorites: () -> Unit = {},
    motionEnabled: Boolean = true,
) {
    val removal = LocalFavoriteRemovalTransition.current
    // 保留交接时实际绘制的输入。详情和数据库继续收集最新状态，返回完成后一次提交。
    var source by remember(listState) { mutableStateOf<Pair<ModelListUiState, FavoritesUiState>?>(null) }
    val pinned = removal?.pinnedId != null
    SideEffect { if (!pinned) source = null }
    val liveState = uiState
    val uiState = source?.first ?: uiState
    val favoritesState = source?.second ?: favoritesState
    val layoutDirection = LocalLayoutDirection.current
    val backgroundColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val showDatabaseError = uiState.error == ModelListError.STORAGE && uiState.hasDatabaseError &&
        favoritesState.hasError && favoritesState.hasDatabaseError
    val startup = LocalStartup.current
    val showSkeletons = uiState.isLoading && uiState.showSkeleton && uiState.models.isEmpty()
    // 只固定入场中的目录，查询、收藏和操作始终取最新状态。
    var enteringModels by remember(listState) { mutableStateOf<List<ModelSummary>?>(null) }
    val models = enteringModels ?: uiState.models
    val display = if (models === uiState.models) uiState else uiState.copy(models = models)
    val scope = rememberCoroutineScope()
    val animationsEnabled = motionEnabled && scope.coroutineContext[MotionDurationScale]?.scaleFactor != 0f
    val shimmerProgress = rememberModelSkeletonShimmer(showSkeletons && animationsEnabled)
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val isVisible = LocalModelListVisible.current
    if (startup != null && (!isVisible || listState.isScrollInProgress)) {
        SideEffect { startup.finish() }
    }
    val sharedTransition = LocalModelSharedTransition.current
    val favoriteSnapshot = remember(models) { CatalogFavoriteSnapshot(models) }
    val favorites = remember(favoriteSnapshot, favoritesState.favorites, favoritesState.hasError) {
        if (favoritesState.hasError) emptyList() else favoriteSnapshot.project(favoritesState.favorites)
    }
    val entries = remember(models, favorites, uiState.query, uiState.error) {
        val entries = catalogEntries(models, favorites, uiState.query)
        // 目录读取失败不展示过期目录，但仍允许访问已独立保存的下架收藏。
        if (uiState.error != null) entries.filter { it.model == null } else entries
    }
    val frame = remember(favoriteSnapshot, favorites, uiState.query, entries) {
        CatalogFrame(favoriteSnapshot, favorites.mapTo(hashSetOf()) { it.identity.id }, uiState.query, entries)
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = isVisible && !pinned && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    if (active && entries.isNotEmpty()) CatalogLogoPrefetch(entries, listState)
    val reveal = rememberCatalogReveal(listState, showSkeletons, active && animationsEnabled, entries, startup)
    // 交接只淡化内容。LazyColumn 默认的新增淡入会把整张卡片（包括底色）先隐藏一帧。
    val phase = catalogPhase(uiState.isLoading, startup != null || reveal != null)
    val ready = phase == StartupPhase.ContentReady
    var previouslyReady by remember(listState) { mutableStateOf(ready) }
    SideEffect {
        previouslyReady = ready
        enteringModels = if (isVisible && phase == StartupPhase.ContentEntrance) models else null
    }
    val settled = ready && enteringModels == null
    val allowUpdates = animationsEnabled && ready && active && uiState.error == null
    val animateItems = allowUpdates && previouslyReady
    val update = rememberCatalogUpdate(frame, listState, allowUpdates)
    val automatic = uiState.refreshMode == RefreshMode.AUTOMATIC
    val preview = LocalInspectionMode.current
    var slowSync by remember(automatic) { mutableStateOf(automatic && preview) }
    if (automatic) LaunchedEffect(Unit) {
        delay(500L)
        slowSync = true
    }
    val sync = when {
        !settled || !active -> null
        uiState.automaticUpdate -> CatalogSync.Updated
        slowSync -> CatalogSync.Syncing
        else -> null
    }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(isVisible) {
        if (!isVisible) {
            focusManager.clearFocus()
            showFilters = false
        }
    }
    // 条件变化时离开旧结果位置；已可见的搜索框不回滚，避免将焦点推到键盘后。
    // 目录刷新、提醒到达和状态恢复不触发回顶。
    var previousQuery by remember { mutableStateOf(uiState.query) }
    LaunchedEffect(uiState.query) {
        if (previousQuery != uiState.query) {
            previousQuery = uiState.query
            if (listState.firstVisibleItemIndex > 1) listState.scrollToItem(0)
        }
    }
    val pullState = rememberPullToRefreshState()
    val refreshLabel = stringResource(R.string.model_list_refresh)
    val accessibilityManager = LocalAccessibilityManager.current
    val dismissNotice by rememberUpdatedState(onDismissNotice)
    val transientMessage = liveState.message.takeIf {
        liveState.hasCatalogNotice() && liveState.refreshError == null
    }
    // 不放在 LazyColumn 条目内，避免滚动回收／重建提醒时重置计时。
    val updated = liveState.automaticUpdate && settled
    LaunchedEffect(transientMessage, updated, accessibilityManager) {
        if (transientMessage != null || updated) {
            val timeout = accessibilityManager?.calculateRecommendedTimeoutMillis(
                originalTimeoutMillis = 3_000L,
                containsIcons = true,
                containsText = true,
                containsControls = false,
            ) ?: 3_000L
            delay(timeout)
            dismissNotice()
        }
    }

    Scaffold(
        modifier = modifier
            .imePadding()
            .drawWithContent {
                drawContent()
                // 最后绘制半透明保护层，不占布局空间，也不拦截触摸。
                val protectionHeight = windowInsets.getTop(this) * 1.2f
                if (protectionHeight > 0f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                backgroundColor.copy(alpha = 0.9f),
                                backgroundColor.copy(alpha = 0.6f),
                                Color.Transparent,
                            ),
                            endY = protectionHeight,
                        ),
                        size = Size(size.width, protectionHeight),
                    )
                }
            },
        containerColor = backgroundColor,
        contentWindowInsets = windowInsets,
    ) { innerPadding ->
        if (showDatabaseError) {
            Column(
                modifier = Modifier.fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .padding(start = Spacing.PageGutter, top = Spacing.PageTop, end = Spacing.PageGutter,
                        bottom = bottomOverlayPadding + Spacing.PageBottom),
            ) {
                CatalogHeader(uiState, skeletonProgress = null)
                CatalogDatabaseError(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onRetry = {
                        onRetry()
                        onRetryFavorites()
                    },
                )
            }
            return@Scaffold
        }
        val backdrop = rememberGlassBackdrop(backgroundColor)
        val pastFirstScreen by remember(listState) {
            derivedStateOf {
                val indicator = listState.scrollIndicatorState
                indicator != null && indicator.viewportSize > 0 && indicator.scrollOffset >= indicator.viewportSize
            }
        }
        PullToRefreshBox(
            isRefreshing = uiState.isManualRefreshing,
            onRefresh = { if (!uiState.isLoading) onRefresh() },
            state = pullState,
            modifier = Modifier.fillMaxSize(),
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = uiState.isManualRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter)
                        .startup(startup, StartupMotion.title)
                        .padding(top = innerPadding.calculateTopPadding()),
                )
            },
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .captureGlassBackdrop(backdrop)
                    .testTag("model-list")
                    .semantics {
                        customActions = listOf(CustomAccessibilityAction(refreshLabel) {
                            if (uiState.isLoading || uiState.isManualRefreshing) false else {
                                onRefresh()
                                true
                            }
                        })
                    }
                    .consumeWindowInsets(innerPadding),
                contentPadding = PaddingValues(
                    start = innerPadding.calculateStartPadding(layoutDirection) + Spacing.PageGutter,
                    top = innerPadding.calculateTopPadding() + Spacing.PageTop,
                    end = innerPadding.calculateEndPadding(layoutDirection) + Spacing.PageGutter,
                    bottom = innerPadding.calculateBottomPadding() + bottomOverlayPadding + Spacing.PageBottom,
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.CardGap),
            ) {
                item(key = "catalog-header", contentType = "catalog-header") {
                    Column(Modifier.startup(startup, StartupMotion.title)) {
                        CatalogHeader(display, shimmerProgress.takeIf { showSkeletons }, sync)
                        AnimatedCatalogStatusNotice(
                            notice = uiState.catalogNotice(),
                            onRefresh = onRefresh,
                            onDismiss = onDismissNotice,
                        )
                    }
                }
                if (showSkeletons || (!uiState.isLoading && (uiState.error == null || favorites.isNotEmpty()))) {
                    item(key = "catalog-query", contentType = "catalog-query") {
                        ModelCatalogControls(
                            modifier = Modifier.startup(startup, StartupMotion.controls),
                            query = uiState.query,
                            models = models,
                            onQueryChange = onQueryChange,
                            onShowFilters = { showFilters = true },
                            skeletonProgress = shimmerProgress.takeIf { showSkeletons },
                        )
                    }
                }
                if (favoritesState.hasError && !uiState.isLoading) {
                    item(key = "favorites-error", contentType = "state") {
                        CatalogStateCard(title = stringResource(R.string.nav_favorites),
                            message = stringResource(R.string.favorites_read_error), onRetry = onRetryFavorites)
                    }
                }
                when {
                    showSkeletons -> items(
                        count = StartupTransition.InitialCardSlots,
                        key = { "skeleton:$it" },
                        contentType = { StartupTransition.CatalogCard },
                    ) { index ->
                        ModelCardSkeleton(
                            shimmerProgress = shimmerProgress,
                            index = index,
                            modifier = Modifier.startup(startup, StartupMotion.card, index),
                        )
                    }
                    uiState.isLoading -> Unit
                    uiState.error != null -> item(key = "error", contentType = "state") {
                        val message = uiState.error.messageResource()
                        CatalogStateCard(
                            title = stringResource(R.string.model_list_error_title),
                            message = stringResource(message),
                            onRetry = onRetry,
                        )
                    }
                    models.isEmpty() && entries.isEmpty() -> item(key = "empty", contentType = "state") {
                        CatalogStateCard(
                            title = stringResource(R.string.model_list_empty_title),
                            message = stringResource(R.string.model_list_empty),
                        )
                    }
                    entries.isEmpty() -> item(key = "no-results", contentType = "state") {
                        CatalogStateCard(
                            title = stringResource(R.string.model_query_empty_title),
                            message = stringResource(R.string.model_query_empty),
                            onClearQuery = { onQueryChange(ModelListQuery()) },
                        )
                    }
                }
                if (!uiState.isLoading) itemsIndexed(
                    items = entries,
                    key = { _, entry -> "model:${entry.id}" },
                    contentType = { _, _ -> StartupTransition.CatalogCard },
                ) { index, entry ->
                    val model = entry.model
                    val events = remember(update, entry.id) { update?.events(entry.id).orEmpty() }
                    val availability = CatalogEvent.AvailabilityChanged in events
                    val added = CatalogEvent.ModelAdded in events && !availability
                    // 位移仅由 LazyColumn 持有。新 ID 没有旧位置，单独使用入场图层。
                    val motion = if (!animateItems) Modifier else Modifier.animateItem(
                        fadeInSpec = null,
                        placementSpec = CatalogMotion.placement,
                        fadeOutSpec = CatalogMotion.exit,
                    )
                    // 共享转场读取前一帧的坐标。切换动画所有权时保留同一个布局节点。
                    val resize = if (ready && animationsEnabled)
                        Modifier.animateContentSize(CatalogMotion.resize) else Modifier
                    val contentFade = if (availability && update != null)
                        Modifier.graphicsLayer { alpha = update.progress } else Modifier
                    Box(Modifier.startup(startup, StartupMotion.card, index)
                        .then(motion)
                        .then(resize)
                        .then(if (added && update != null) update.entrance(entry.id) else Modifier)) {
                        fun open() {
                            if (removal != null) {
                                source = display to favoritesState
                                removal.pin(entry.id, index)
                            }
                            onModelClick(entry.id)
                        }
                        if (model != null) ModelCard(
                            model = model,
                            update = update?.takeIf { CatalogEvent.ModelUpdated in events },
                            animateFavorite = animateItems,
                            contentModifier = contentFade,
                            reveal = reveal?.takeIf { it.includes(model.id) },
                            onOpenDetail = {
                                sharedTransition?.captureIdentity(ModelIdentitySnapshot(
                                    model.id, model.name, model.labLabel, model.openWeights, model.license,
                                ))
                                open()
                            },
                            isFavorite = entry.favorite != null,
                        )
                        else entry.favorite?.let { favorite ->
                            Surface(Modifier.fillMaxWidth().testTag("favorite-unavailable:${entry.id}")
                                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.detail_open)) {
                                    open()
                                }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                                Column(contentFade.padding(Layout.CatalogCardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.CardSectionGap)) {
                                    FavoriteHistoricalIdentity(favorite.identity)
                                    Text(stringResource(R.string.favorite_unavailable), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = entries.isNotEmpty() && pastFirstScreen,
                modifier = Modifier.align(Alignment.BottomEnd).padding(innerPadding)
                    .padding(end = Spacing.PageGutter, bottom = bottomOverlayPadding),
                enter = if (animationsEnabled) fadeIn() else EnterTransition.None,
                exit = if (animationsEnabled) fadeOut() else ExitTransition.None,
            ) {
                IconButton(
                    onClick = {
                        scope.launch {
                            if (animationsEnabled) listState.animateScrollToItem(0)
                            else listState.scrollToItem(0)
                        }
                    },
                    modifier = Modifier.size(Dimensions.MinTouchTarget).glassControl(backdrop),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_down),
                        stringResource(R.string.model_list_scroll_to_top),
                        modifier = Modifier.rotate(180f),
                    )
                }
            }
        }
    }
    if (showFilters && isVisible && !uiState.isLoading && (uiState.error == null || favorites.isNotEmpty())) {
        ModelFilterSheet(
            models = models,
            query = uiState.query,
            onQueryChange = onQueryChange,
            onDismiss = { showFilters = false },
        )
    }
}

internal fun ModelListError.messageResource() = when (this) {
    ModelListError.NETWORK -> R.string.model_list_network_error
    ModelListError.SERVER -> R.string.model_list_server_error
    ModelListError.INVALID_DATA -> R.string.model_list_invalid_data
    ModelListError.RATE_LIMITED -> R.string.model_list_rate_limited
    ModelListError.STORAGE -> R.string.model_list_storage_error
}

private enum class CatalogSync { Syncing, Updated }

@Composable
private fun syncRotation(): Modifier {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (!lifecycle.isAtLeast(Lifecycle.State.RESUMED) || LocalInspectionMode.current ||
        rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    ) return Modifier

    val angle = rememberInfiniteTransition(label = "Catalog sync").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1_600, easing = LinearEasing)),
        label = "Sync rotation",
    )
    return Modifier.graphicsLayer { rotationZ = angle.value }
}

@Composable
private fun CatalogHeader(uiState: ModelListUiState, skeletonProgress: State<Float>?, sync: CatalogSync? = null) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("catalog-header")
            .padding(horizontal = Spacing.PageHeadingInset),
        verticalArrangement = Arrangement.spacedBy(Spacing.TextGap),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
        ) {
            AtlasPageTitle(
                text = stringResource(R.string.app_title),
                modifier = Modifier.weight(1f, fill = false),
            )
            DebugFeature.TitleBadge()
            Crossfade(
                targetState = sync,
                modifier = Modifier.size(Dimensions.CompactIcon),
                animationSpec = tween(CatalogMotion.Standard),
                label = "Catalog sync",
            ) { status ->
                if (status != null) {
                    val syncing = status == CatalogSync.Syncing
                    Icon(
                        painterResource(if (syncing) R.drawable.ic_catalog_sync else R.drawable.ic_check_circle),
                        contentDescription = if (status == sync) stringResource(
                            if (syncing) R.string.model_list_syncing else R.string.model_list_updated,
                        ) else null,
                        modifier = if (syncing) syncRotation() else Modifier,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    )
                }
            }
        }
        if (uiState.error == null && uiState.query.isActive && (!uiState.isLoading || skeletonProgress != null)) {
            val visibleCount = remember(uiState.models, uiState.query) { uiState.visibleModels.size }
            Text(
                text = pluralStringResource(R.plurals.model_query_count, uiState.models.size, visibleCount, uiState.models.size),
                modifier = Modifier.modelSkeletonPlaceholder(skeletonProgress, RoundedCornerShape(4.dp)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CatalogDatabaseError(modifier: Modifier, onRetry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.Small, vertical = Spacing.Large),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_database_error),
                contentDescription = null,
                tint = colors.error,
                modifier = Modifier.size(Dimensions.StatusIcon),
            )
            Text(
                text = stringResource(R.string.model_list_database_error_title),
                style = typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.model_list_database_error_message),
                style = typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.model_list_database_error_data_loss),
                style = typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant,
            )
            Button(onClick = onRetry) { Text(stringResource(R.string.model_list_database_error_retry)) }
        }
    }
}

@Composable
private fun CatalogStateCard(
    title: String,
    message: String,
    onRetry: (() -> Unit)? = null,
    onClearQuery: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(Spacing.DoubleExtraLarge),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_catalog), contentDescription = null, modifier = Modifier.size(Dimensions.IllustrationIcon))
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (onRetry != null) {
                Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
            if (onClearQuery != null) {
                Button(onClick = onClearQuery) { Text(stringResource(R.string.model_query_reset)) }
            }
        }
    }
}
