package io.github.chenlongapps.modelatlas.ui.modelcompare

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.ui.components.AtlasPageTitle
import io.github.chenlongapps.modelatlas.ui.components.glass.captureGlassBackdrop
import io.github.chenlongapps.modelatlas.ui.components.glass.rememberGlassBackdrop
import io.github.chenlongapps.modelatlas.ui.components.rememberDelayedLoading
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

private enum class CompareInfo { Prices, Benchmarks }

private const val SelectionKey = "selection"
private val PinnedBottomPadding = Spacing.ExtraSmall

private fun LazyListLayoutInfo.selectionCollapseFraction(travelPx: Float): Float {
    // 吸顶条目也出现在 visibleItemsInfo 中，吸顶时 offset 等于视口顶边。
    val selection = visibleItemsInfo.firstOrNull { it.key == SelectionKey } ?: return 0f
    return (1f - (selection.offset - viewportStartOffset) / travelPx).coerceIn(0f, 1f)
}

@Composable
internal fun ModelCompareRoute(
    bottomOverlayPadding: Dp,
    isVisible: Boolean,
    viewModel: ModelCompareViewModel = hiltViewModel(),
    canReadCatalog: Boolean = true,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val benchmarks by viewModel.preparedBenchmarks.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(viewModel, lifecycle, isVisible, canReadCatalog) {
        val observer = LifecycleEventObserver { _, _ ->
            viewModel.setActive(isVisible && canReadCatalog && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        }
        lifecycle.addObserver(observer)
        viewModel.setActive(isVisible && canReadCatalog && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        onDispose {
            lifecycle.removeObserver(observer)
            viewModel.setActive(false)
        }
    }
    ModelCompareScreen(state, bottomOverlayPadding = bottomOverlayPadding, isVisible = isVisible,
        onSelect = viewModel::select, onRemove = viewModel::remove,
        onRetry = viewModel::retry, onRetryCatalog = viewModel::retryCatalog,
        onRetrySelectionLoad = viewModel::retrySelectionLoad, onRetrySelectionSave = viewModel::retrySelectionSave,
        onPickerOpenChange = viewModel::setPickerOpen,
        // 后台同步时保留同组模型的评测，直到新一轮配对完成。
        benchmarkGroups = benchmarks?.takeIf {
            it.inputs.firstId == state.first.detail?.id && it.inputs.secondId == state.second.detail?.id
        }?.groups)
}

@Composable
internal fun ModelCompareScreen(
    uiState: ModelCompareUiState,
    modifier: Modifier = Modifier,
    bottomOverlayPadding: Dp = 0.dp,
    isVisible: Boolean = true,
    onSelect: (Int, String) -> Unit = { _, _ -> },
    onRemove: (Int) -> Unit = {},
    onRetry: (Int) -> Unit = {},
    onRetryCatalog: () -> Unit = {},
    onRetrySelectionLoad: () -> Unit = {},
    onRetrySelectionSave: () -> Unit = {},
    onPickerOpenChange: (Boolean) -> Unit = {},
    benchmarkGroups: List<CompareBenchmarkGroup>? = remember(uiState.benchmarkInputs) {
        uiState.benchmarkInputs?.let { compareBenchmarkGroups(it.firstScores, it.secondScores) }
    },
) {
    var pickerSlot by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectionPresented by remember { mutableStateOf(false) }
    val restoringSelection = uiState.selectionStatus == CompareReadStatus.LOADING ||
        (!selectionPresented && uiState.selectionStatus == CompareReadStatus.CONTENT &&
            (0..1).any { index -> uiState.slot(index).let { it.modelId != null && it.status == CompareReadStatus.LOADING } })
    val canEditSelection = uiState.selectionStatus == CompareReadStatus.CONTENT && !restoringSelection
    if (canEditSelection && !selectionPresented) SideEffect { selectionPresented = true }
    val pickerOpen = isVisible && pickerSlot != null && canEditSelection
    LaunchedEffect(pickerOpen) { onPickerOpenChange(pickerOpen) }
    // 保留独立滚动状态，直到整组正文可以恢复。
    val isReady = uiState.isReady && benchmarkGroups != null
    val showSelectionLoading = rememberDelayedLoading(isVisible && restoringSelection)
    var openInfo by remember(uiState.first.modelId, uiState.second.modelId) { mutableStateOf<CompareInfo?>(null) }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(isVisible, isReady) {
        if (!isVisible) {
            pickerSlot = null
            focusManager.clearFocus()
        }
        if (!isVisible || !isReady) openInfo = null
    }
    // 异步恢复期间使用另一份列表状态，避免短的加载内容夹回已保存的正文位置。
    val contentState = rememberLazyListState()
    val placeholderState = rememberLazyListState()
    val selectionSlots = compareSelectionSlots(uiState)
    var onlyDifferences by rememberSaveable { mutableStateOf(false) }
    val first = uiState.first.detail
    val second = uiState.second.detail
    val benchmarks = benchmarkGroups.orEmpty()
    val models = remember(first, second) { if (first != null && second != null) listOf(first, second) else emptyList() }
    val modelNames = remember(models) { models.map(ModelDetail::name) }
    val specs = remember(first?.metadata, second?.metadata) {
        if (first != null && second != null) CompareSpecs(first.metadata, second.metadata) else null
    }
    val prices = remember(first?.defaultPrice, second?.defaultPrice) {
        listOf(first?.defaultPrice, second?.defaultPrice)
    }
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val collapseTravelPx = with(density) { 56.dp.toPx() }
    val selectionCollapse = remember(contentState, collapseTravelPx) {
        derivedStateOf { contentState.layoutInfo.selectionCollapseFraction(collapseTravelPx) }
    }
    val windowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val background = MaterialTheme.colorScheme.surfaceContainerLowest
    Scaffold(
        modifier = modifier.testTag("compare-screen").drawWithContent {
            drawContent()
            // 非正文状态仍可滚入状态栏，由渐变保护系统图标。
            val height = if (isReady) 0f else windowInsets.getTop(this) * 1.2f
            if (height > 0f) drawRect(
                Brush.verticalGradient(listOf(background.copy(alpha = 0.9f), background.copy(alpha = 0.6f), Color.Transparent), endY = height),
                size = Size(size.width, height),
            )
        },
        containerColor = background,
        contentWindowInsets = windowInsets,
    ) { padding ->
        val start = padding.calculateStartPadding(direction) + Spacing.PageGutter
        val end = padding.calculateEndPadding(direction) + Spacing.PageGutter
        val topInset = padding.calculateTopPadding()
        val bottomPadding = padding.calculateBottomPadding() + bottomOverlayPadding + Spacing.PageBottom
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val cardWidth = with(density) {
                (maxWidth.roundToPx() - start.roundToPx() - end.roundToPx()).coerceAtLeast(0).toDp()
            }
            val selectionLayout = if (canEditSelection) compareSelectionLayout(selectionSlots, cardWidth) else null
            // 同一组选模卡片切换为吸顶条目时，继续使用当前的选择过渡。
            val selectionAnimation = selectionLayout?.let { rememberCompareSelectionAnimation(selectionSlots, it) }
            val layout = when {
                selectionLayout?.stacked == true -> CompareLayout.Stacked
                cardWidth >= 600.dp * fontScale.coerceAtLeast(1f) -> CompareLayout.Table
                else -> CompareLayout.Pair
            }
            // 用紧凑态的文字和布局尺寸判断，不让展开或过渡高度改变同一个列表项是否吸顶。
            val readableHeight = maxHeight - topInset - bottomPadding
            val pinHeightLimit = minOf(readableHeight / 2, readableHeight - 144.dp)
            val pinSelection = isReady && selectionLayout != null &&
                selectionLayout.slotCompactHeight < selectionLayout.slotExpandedHeight &&
                with(density) { selectionLayout.compactHeight.toDp() } + PinnedBottomPadding <= pinHeightLimit
            // stickyHeader 贴到列表视口的顶边，不会避开 contentPadding 中的系统栏。
            val viewportTop = if (isReady) topInset else 0.dp
            val pinned by remember(pinSelection, selectionCollapse) {
                derivedStateOf { pinSelection && selectionCollapse.value >= 1f }
            }
            // 保留 stickyHeader 的测量、手势和读屏顺序。吸顶后把它单独绘制在采样层之外，
            // 避免同一列表中的玻璃再次采集自身。
            val backdrop = if (pinned && isVisible) rememberGlassBackdrop(background) else null
            val overlay = if (backdrop != null) rememberGraphicsLayer() else null
            val listGlass = if (overlay == null) Modifier else Modifier.drawWithContent {
                drawContent()
                // 压低玻璃边缘和两槽间隙中露出的文字，采样仍取原始正文。
                val edge = overlay.size.height.toFloat()
                if (edge > 0f) drawRect(
                    Brush.verticalGradient(listOf(background, background.copy(alpha = .8f), Color.Transparent), endY = edge),
                    size = Size(size.width, edge),
                )
                translate((padding.calculateLeftPadding(direction) + Spacing.PageGutter).roundToPx().toFloat()) {
                    drawLayer(overlay)
                }
            }.captureGlassBackdrop(backdrop)
            LazyColumn(
                state = if (isReady) contentState else placeholderState,
                modifier = Modifier.fillMaxSize().padding(top = viewportTop)
                    .then(listGlass).consumeWindowInsets(padding).testTag("compare-list"),
                contentPadding = PaddingValues(
                    start = start,
                    end = end,
                    top = topInset - viewportTop + Spacing.PageTop,
                    bottom = bottomPadding,
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
            ) {
                item("title", contentType = "title") {
                    AtlasPageTitle(stringResource(R.string.compare_title), Modifier.padding(horizontal = Spacing.PageHeadingInset))
                }
                if (selectionLayout == null || selectionAnimation == null) {
                    if (uiState.selectionStatus == CompareReadStatus.ERROR || showSelectionLoading) item("selection-restore", contentType = "message") {
                        if (uiState.selectionStatus == CompareReadStatus.ERROR) {
                            CompareMessage(stringResource(R.string.compare_selection_read_error), onRetrySelectionLoad)
                        } else {
                            CompareMessage(stringResource(R.string.compare_selection_loading), loading = true)
                        }
                    }
                    return@LazyColumn
                }
                val selection: @Composable () -> Unit = {
                    val plate = if (overlay == null) Modifier.background(background) else Modifier.drawWithContent {
                        overlay.record { this@drawWithContent.drawContent() }
                    }
                    Box(
                        Modifier.fillMaxWidth().then(plate)
                            .padding(bottom = if (pinSelection) PinnedBottomPadding else 0.dp),
                    ) {
                        CompareSelection(selectionSlots, selectionLayout, selectionAnimation,
                            fraction = { if (pinSelection) selectionCollapse.value else 0f },
                            isScrolling = pinSelection && contentState.isScrollInProgress,
                            onChoose = { pickerSlot = it }, onRetry = onRetry, isVisible = isVisible,
                            backdrop = backdrop)
                    }
                }
                if (pinSelection) {
                    stickyHeader(SelectionKey, contentType = SelectionKey) { _ -> selection() }
                } else {
                    item(SelectionKey, contentType = SelectionKey) { selection() }
                }
                if (uiState.selectionSaveFailed) {
                    item("selection-save-error", contentType = "message") {
                        CompareMessage(stringResource(R.string.compare_selection_save_error), onRetrySelectionSave)
                    }
                }
                if (isReady && specs != null) {
                    item("specs", contentType = "section") {
                        CompareKeySpecs(specs, modelNames, layout, onlyDifferences) { onlyDifferences = it }
                    }
                    item("prices", contentType = "section") {
                        ComparePrices(prices, modelNames, layout) { openInfo = CompareInfo.Prices }
                    }
                    compareModelInfoItems(models, modelNames, layout, onlyDifferences)
                    compareBenchmarkItems(benchmarks, modelNames, models.map(ModelDetail::lab)) { openInfo = CompareInfo.Benchmarks }
                }
            }
        }
    }
    pickerSlot?.takeIf { pickerOpen }?.let { index ->
        val slot = selectionSlots[index]
        ModelComparePicker(
            uiState, excludedId = uiState.slot(1 - index).modelId,
            selectedName = slot.name,
            onSelect = {
                if (slot.state.modelId == null && uiState.slot(1 - index).modelId != null) {
                    // 主动补齐一组对比时沿用当前选模位置，不跳回上一组的正文。
                    contentState.requestScrollToItem(
                        placeholderState.firstVisibleItemIndex, placeholderState.firstVisibleItemScrollOffset,
                    )
                }
                onSelect(index, it)
                pickerSlot = null
            },
            onRemove = { onRemove(index); pickerSlot = null },
            onDismiss = { pickerSlot = null }, onRetry = onRetryCatalog,
        )
    }
    if (isVisible && isReady && uiState.selectionStatus == CompareReadStatus.CONTENT) {
        when (openInfo) {
            CompareInfo.Prices -> if (prices.any { it != null }) {
                CompareInfoDialog(R.string.compare_price_info, onDismiss = { openInfo = null }) {
                    Text(stringResource(R.string.compare_price_conditions))
                }
            }
            CompareInfo.Benchmarks -> if (benchmarks.any { it.referenceOnly }) {
                CompareBenchmarkInfo(benchmarks, modelNames) { openInfo = null }
            }
            null -> Unit
        }
    }
}

@Composable
internal fun CompareMessage(text: String, onRetry: (() -> Unit)? = null, loading: Boolean = false) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.RoomyCardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap)) {
            if (loading) CircularProgressIndicator(Modifier.size(Dimensions.ProgressIndicator))
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (onRetry != null) TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}
