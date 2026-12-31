package io.github.chenlongapps.modelatlas.ui

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.chenlongapps.modelatlas.ui.modellist.LocalModelListVisible
import io.github.chenlongapps.modelatlas.ui.modellist.ModelListRoute
import io.github.chenlongapps.modelatlas.ui.modellist.ModelListViewModel
import io.github.chenlongapps.modelatlas.ui.navigation.AssistantNavigation
import io.github.chenlongapps.modelatlas.ui.navigation.AssistantRevealAnchor
import io.github.chenlongapps.modelatlas.ui.navigation.BottomBarMode
import io.github.chenlongapps.modelatlas.ui.navigation.GlassNavigationItem
import io.github.chenlongapps.modelatlas.ui.navigation.NavigationScrollConnection
import io.github.chenlongapps.modelatlas.ui.navigation.MorphingBottomBar
import io.github.chenlongapps.modelatlas.ui.navigation.NavigationScrollState
import io.github.chenlongapps.modelatlas.ui.navigation.rememberTouchExplorationEnabled
import io.github.chenlongapps.modelatlas.ui.settings.AboutRoute
import io.github.chenlongapps.modelatlas.ui.settings.DataSourceRoute
import io.github.chenlongapps.modelatlas.ui.settings.DataSourceScreen
import io.github.chenlongapps.modelatlas.ui.settings.SettingsScreen
import io.github.chenlongapps.modelatlas.ui.update.UpdateHost
import io.github.chenlongapps.modelatlas.ui.update.LocalUpdate
import io.github.chenlongapps.modelatlas.ui.settings.LanguageScreen
import io.github.chenlongapps.modelatlas.ui.settings.rememberAppLanguagePreference
import io.github.chenlongapps.modelatlas.ui.settings.AppearanceScreen
import io.github.chenlongapps.modelatlas.data.model.ThemeMode
import io.github.chenlongapps.modelatlas.ui.settings.AppearanceUiState
import io.github.chenlongapps.modelatlas.ui.modeldetail.ModelDetailRoute
import io.github.chenlongapps.modelatlas.ui.model.LocalModelSharedTransition
import io.github.chenlongapps.modelatlas.ui.model.ModelIdentitySnapshot
import io.github.chenlongapps.modelatlas.ui.model.ModelDetailContainer
import io.github.chenlongapps.modelatlas.ui.model.ModelDetailTransitionController
import io.github.chenlongapps.modelatlas.ui.model.ModelSharedTransition
import io.github.chenlongapps.modelatlas.ui.model.ModelTransitionDurationMillis
import io.github.chenlongapps.modelatlas.ui.startup.LocalStartup
import io.github.chenlongapps.modelatlas.ui.startup.StartupMotion
import io.github.chenlongapps.modelatlas.ui.startup.startup
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import io.github.chenlongapps.modelatlas.ui.transition.rememberRetainedPageVisibility
import io.github.chenlongapps.modelatlas.ui.transition.RetainedPageTransitionController
import io.github.chenlongapps.modelatlas.ui.transition.SharedPageTransitionDurationMillis
import io.github.chenlongapps.modelatlas.ui.benchmark.LocalBenchmarkSharedTransition
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkSharedTransition
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkLeaderboardContainer
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkViewModel
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkRoute
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkScreen
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkLeaderboardRoute
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkLeaderboardScreen
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkUiState
import io.github.chenlongapps.modelatlas.ui.debug.DebugFeature
import io.github.chenlongapps.modelatlas.ui.chat.AssistantModelSelection
import io.github.chenlongapps.modelatlas.ui.chat.ChatRoute
import io.github.chenlongapps.modelatlas.ui.chat.ChatScreen
import io.github.chenlongapps.modelatlas.ui.chat.ChatUiState
import io.github.chenlongapps.modelatlas.ui.chat.ChatViewModel
import io.github.chenlongapps.modelatlas.ui.modelcompare.ModelCompareViewModel
import io.github.chenlongapps.modelatlas.ui.modelcompare.ModelCompareRoute
import io.github.chenlongapps.modelatlas.ui.modelcompare.ModelCompareScreen
import io.github.chenlongapps.modelatlas.ui.modelcompare.ModelCompareUiState
import io.github.chenlongapps.modelatlas.ui.favorites.FavoritesScreen
import io.github.chenlongapps.modelatlas.ui.favorites.FavoritesUiState
import io.github.chenlongapps.modelatlas.ui.favorites.FavoriteRemovalTransition
import io.github.chenlongapps.modelatlas.ui.favorites.LocalFavoriteRemovalTransition
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun ModelAtlasApp(
    modelListViewModel: ModelListViewModel,
    modifier: Modifier = Modifier,
    navigationAutoHideEnabled: Boolean = false,
    onNavigationAutoHideChange: (Boolean) -> Unit = {},
    settingsEditable: Boolean = true,
    themeMode: ThemeMode = ThemeMode.System,
    settingsReadError: Boolean = false,
    onRetrySettings: () -> Unit = {},
    appearanceContent: @Composable (onBack: () -> Unit) -> Unit = { onBack ->
        AppearanceScreen(AppearanceUiState(isLoading = false, startupComplete = true), onBack)
    },
) {
    // Activity 作用域：弹出独立路由不丢对话／草稿，配置重建不取消请求。
    val chatViewModel: ChatViewModel = hiltViewModel()
    // 只读取 State 对象，不在此处订阅值；输入变化只重组共享底栏。
    val chatState = chatViewModel.uiState.collectAsStateWithLifecycle()
    val owner = checkNotNull(LocalViewModelStoreOwner.current)
    val pageViewModels = remember(owner) { ViewModelProvider.create(owner) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val firstDraw = remember { mutableStateOf(false) }
    val canReadCatalog = modelListViewModel.canReadCatalog.collectAsStateWithLifecycle()
    LaunchedEffect(lifecycle, modelListViewModel, pageViewModels) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow { firstDraw.value }.first { it }
            if (modelListViewModel.uiState.first { !it.isLoading }.error != null) return@repeatOnLifecycle
            // 比本地首读至少晚一帧，让模型列表先完成显示。
            withFrameNanos { }
            withFrameNanos { }
            val benchmarks = pageViewModels[BenchmarkViewModel::class]
            val compare = pageViewModels[ModelCompareViewModel::class]
            benchmarks.preload()
            compare.preload()
            try {
                awaitCancellation()
            } finally {
                benchmarks.stopPreload()
                compare.stopPreload()
            }
        }
    }
    UpdateHost(firstDraw) {
        ModelAtlasScaffold(
            modifier = modifier.drawWithContent {
                drawContent()
                if (!firstDraw.value) firstDraw.value = true
            },
            navigationAutoHideEnabled = navigationAutoHideEnabled,
            onNavigationAutoHideChange = onNavigationAutoHideChange,
            settingsEditable = settingsEditable,
            themeMode = themeMode,
            settingsReadError = settingsReadError,
            onRetrySettings = onRetrySettings,
            appearanceContent = appearanceContent,
            dataSourceContent = { onBack -> DataSourceRoute(modelListViewModel, onBack) },
            chatUiState = chatState,
            onChatInput = chatViewModel::setInput,
            onChatSend = chatViewModel::send,
            onChatStop = chatViewModel::stop,
            chatContent = { padding, visible, onBack, onOpenModel ->
                ChatRoute(bottomOverlayPadding = padding, isVisible = visible, onBack = onBack,
                    onOpenModel = onOpenModel, viewModel = chatViewModel)
            },
            assistantDetailContent = { id, onBack ->
                ModelDetailRoute(id, onBack,
                    viewModel = hiltViewModel(key = "assistant-model-detail"),
                    favoriteViewModel = hiltViewModel(key = "assistant-model-favorite"),
                )
            },
            onChatClosed = chatViewModel::leaveAssistant,
            debugContent = { isVisible, onBack, onOpenDatabase, onOpenComponents ->
                DebugFeature.Content(isVisible, onBack, onOpenDatabase, onOpenComponents)
            },
            databaseContent = { onClose -> DebugFeature.DatabaseContent(onClose) },
            componentsContent = { onClose -> DebugFeature.ComponentsContent(onClose) },
            compareContent = { bottomPadding, isVisible ->
                ModelCompareRoute(bottomPadding, isVisible, pageViewModels[ModelCompareViewModel::class],
                    canReadCatalog = canReadCatalog.value)
            },
            benchmarkContent = { bottomPadding, isVisible, onOpen ->
                BenchmarkRoute(bottomPadding, isVisible, onOpen, pageViewModels[BenchmarkViewModel::class],
                    canReadCatalog = canReadCatalog.value)
            },
            leaderboardContent = { id, onBack, openModel ->
                BenchmarkLeaderboardRoute(id, onBack, pageViewModels[BenchmarkViewModel::class], openModel)
            },
        ) { bottomOverlayPadding, listState, onModelClick ->
            ModelListRoute(
                bottomOverlayPadding = bottomOverlayPadding,
                viewModel = modelListViewModel,
                listState = listState,
                onModelClick = onModelClick,
            )
        }
    }
}

/** 页面自行处理系统安全区；外壳共享列表滚动状态以响应导航置顶操作。 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ModelAtlasScaffold(
    modifier: Modifier = Modifier,
    detailContent: @Composable (modelId: String, onBack: () -> Unit) -> Unit = { id, onBack -> ModelDetailRoute(id, onBack) },
    debugContent: @Composable (
        isVisible: Boolean, onBack: () -> Unit, onOpenDatabase: () -> Unit, onOpenComponents: () -> Unit,
    ) -> Unit = { _, _, _, _ -> },
    databaseContent: @Composable (onClose: () -> Unit) -> Unit = {},
    componentsContent: @Composable (onClose: () -> Unit) -> Unit = {},
    benchmarkContent: @Composable (bottomOverlayPadding: Dp, isVisible: Boolean, onOpen: (String) -> Unit) -> Unit = { padding, _, onOpen ->
        BenchmarkScreen(BenchmarkUiState(isLoading = false), onOpen, bottomOverlayPadding = padding)
    },
    leaderboardContent: @Composable (boardId: String, onBack: () -> Unit, openModel: (String) -> Unit) -> Unit = { id, onBack, openModel ->
        BenchmarkLeaderboardScreen(BenchmarkUiState(isLoading = false), id, onBack, onModelClick = openModel)
    },
    compareContent: @Composable (bottomOverlayPadding: Dp, isVisible: Boolean) -> Unit = { padding, visible ->
        ModelCompareScreen(ModelCompareUiState(), bottomOverlayPadding = padding, isVisible = visible)
    },
    favoritesContent: @Composable (bottomOverlayPadding: Dp, onModelClick: (String) -> Unit) -> Unit = { padding, onClick ->
        FavoritesScreen(FavoritesUiState(isLoading = false), onClick, bottomOverlayPadding = padding)
    },
    appearanceContent: @Composable (onBack: () -> Unit) -> Unit = { onBack ->
        AppearanceScreen(AppearanceUiState(isLoading = false, startupComplete = true), onBack)
    },
    chatContent: @Composable (Dp, Boolean, () -> Unit, (AssistantModelSelection) -> Unit) -> Unit = { padding, visible, onBack, onOpenModel ->
        ChatScreen(ChatUiState(), bottomOverlayPadding = padding, isVisible = visible, onBack = onBack, onOpenModel = onOpenModel)
    },
    assistantDetailContent: @Composable (modelId: String, onBack: () -> Unit) -> Unit = detailContent,
    chatUiState: State<ChatUiState> = remember { mutableStateOf(ChatUiState()) },
    onChatInput: (String) -> Unit = {},
    onChatSend: () -> Unit = {},
    onChatStop: () -> Unit = {},
    onChatClosed: () -> Unit = {},
    touchExplorationEnabled: Boolean = rememberTouchExplorationEnabled(),
    navigationAutoHideEnabled: Boolean = false,
    onNavigationAutoHideChange: (Boolean) -> Unit = {},
    settingsEditable: Boolean = true,
    themeMode: ThemeMode = ThemeMode.System,
    settingsReadError: Boolean = false,
    onRetrySettings: () -> Unit = {},
    dataSourceContent: @Composable (onBack: () -> Unit) -> Unit = { onBack -> DataSourceScreen(onBack) },
    modelContent: @Composable (bottomOverlayPadding: Dp, listState: LazyListState, onModelClick: (String) -> Unit) -> Unit,
) {
    val navigationItems = remember {
        listOf(GlassNavigationItem.Models, GlassNavigationItem.Benchmarks, GlassNavigationItem.Compare, GlassNavigationItem.Settings)
    }
    val pagerState = rememberPagerState(pageCount = { navigationItems.size })
    val modelListState = rememberLazyListState()
    val startup = LocalStartup.current
    startup?.Play(modelListState)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    // 恢复首帧沿用已测得的高度，避免默认底部留白把接近列表末尾的保存位置夹回。
    var navigationHeight by rememberSaveable { mutableStateOf(64f) }
    var chatBarHeight by rememberSaveable { mutableStateOf(64f) }
    var navigationHiddenByMain by remember { mutableStateOf(false) }
    val hideProgress = animateFloatAsState(
        if (navigationHiddenByMain) 1f else 0f, tween(200), label = "Navigation scroll visibility",
    )
    val sampleNavigationBackdrop by remember(hideProgress) { derivedStateOf { hideProgress.value < 1f } }
    var actionAnchor by remember { mutableStateOf<AssistantRevealAnchor?>(null) }
    val ime = WindowInsets.ime
    val direction = LocalLayoutDirection.current
    val hasImeInsets = { ime.getBottom(density) > 0 || ime.getLeft(density, direction) > 0 || ime.getRight(density, direction) > 0 }
    var retainClosingImeInsets by remember { mutableStateOf(false) }
    LaunchedEffect(retainClosingImeInsets, ime, density, direction) {
        if (retainClosingImeInsets) {
            snapshotFlow { hasImeInsets() }.first { !it }
            retainClosingImeInsets = false
        }
    }
    AssistantNavigation(
        modifier = modifier.fillMaxSize(),
        onChatClosed = {
            retainClosingImeInsets = hasImeInsets()
            onChatClosed()
        },
        canReturnFromComposer = { chatUiState.value.canReturnFromComposer },
        sampleNavigationBackdrop = { sampleNavigationBackdrop },
        revealAnchor = { actionAnchor },
        chatContent = { visible, onBack, onOpenModel ->
            chatContent(chatBarHeight.dp + Spacing.FloatingBarClearance, visible, onBack, onOpenModel)
        },
        modelDetailContent = assistantDetailContent,
        mainContent = { isActive ->
            MainAtlasScaffold(
                isActive = isActive,
                pagerState = pagerState,
                navigationItems = navigationItems,
                modelListState = modelListState,
                bottomOverlayPadding = navigationHeight.dp + Spacing.FloatingBarClearance,
                onNavigationHiddenChange = { navigationHiddenByMain = it },
                detailContent = detailContent,
                debugContent = debugContent,
                databaseContent = databaseContent,
                componentsContent = componentsContent,
                benchmarkContent = benchmarkContent,
                leaderboardContent = leaderboardContent,
                compareContent = compareContent,
                appearanceContent = appearanceContent,
                touchExplorationEnabled = touchExplorationEnabled,
                navigationAutoHideEnabled = navigationAutoHideEnabled,
                onNavigationAutoHideChange = onNavigationAutoHideChange,
                settingsEditable = settingsEditable,
                themeMode = themeMode,
                settingsReadError = settingsReadError,
                onRetrySettings = onRetrySettings,
                dataSourceContent = dataSourceContent,
                modelContent = modelContent,
            )
        },
        bottomBar = { isChatOpen, chatOnStack, onToggleChat, backdrop, revealProgress ->
            val mode = if (isChatOpen) BottomBarMode.Chat else BottomBarMode.Navigation
            val hidden = !chatOnStack && navigationHiddenByMain
            val baseInsets = WindowInsets.navigationBars.union(WindowInsets.displayCutout)
                .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .startup(startup, StartupMotion.navigation)
                    // 整个外壳（含底部安全区）滑出，列表留白与测量高度保持不变。
                    .graphicsLayer {
                        val progress = if (chatOnStack) 0f else hideProgress.value
                        translationY = size.height * progress
                        alpha = if (progress < 1f) 1f else 0f
                    }
                    .testTag("glass-navigation-motion")
                    .then(if (hidden) Modifier.focusProperties { canFocus = false }.clearAndSetSemantics {} else Modifier)
                    .windowInsetsPadding(baseInsets),
            ) {
                // 退场时继续跟随正在收起的 IME，圆形裁剪也追踪圆钮的实际位置。
                Box(
                    Modifier.then(
                        if (chatOnStack || retainClosingImeInsets) Modifier.windowInsetsPadding(
                            ime.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                        ) else Modifier,
                    ).padding(Spacing.PageGutter)
                        .widthIn(max = 400.dp)
                        .fillMaxWidth(),
                ) {
                    MorphingBottomBar(
                        mode = mode,
                        pagerState = pagerState,
                        items = navigationItems,
                        backdrop = backdrop,
                        chatState = chatUiState,
                        onNavigate = { page -> pagerState.animateScrollToPage(page) },
                        onModelsDoubleClick = {
                            // 底栏已开始切页；同时回顶，避免模型页出现后才跳到页头。
                            scope.launch { modelListState.animateScrollToItem(0, 0) }
                        },
                        onToggleChat = onToggleChat,
                        onChatInput = onChatInput,
                        onSend = onChatSend,
                        onStop = onChatStop,
                        enabled = !hidden,
                        navigationEnabled = !chatOnStack,
                        revealProgress = revealProgress,
                        onActionAnchor = { actionAnchor = it },
                        onNavigationHeight = { navigationHeight = it.value },
                        modifier = Modifier.fillMaxWidth().onSizeChanged {
                            if (isChatOpen) chatBarHeight = with(density) { it.height.toDp().value }
                        },
                    )
                }
            }
        },
    )
}

@Composable
private fun MainAtlasScaffold(
    isActive: Boolean,
    pagerState: PagerState,
    navigationItems: List<GlassNavigationItem>,
    modelListState: LazyListState,
    bottomOverlayPadding: Dp,
    onNavigationHiddenChange: (Boolean) -> Unit,
    detailContent: @Composable (String, () -> Unit) -> Unit,
    debugContent: @Composable (Boolean, () -> Unit, () -> Unit, () -> Unit) -> Unit,
    databaseContent: @Composable (() -> Unit) -> Unit,
    componentsContent: @Composable (() -> Unit) -> Unit,
    benchmarkContent: @Composable (Dp, Boolean, (String) -> Unit) -> Unit,
    leaderboardContent: @Composable (String, () -> Unit, (String) -> Unit) -> Unit,
    compareContent: @Composable (Dp, Boolean) -> Unit,
    appearanceContent: @Composable (() -> Unit) -> Unit,
    touchExplorationEnabled: Boolean,
    navigationAutoHideEnabled: Boolean,
    onNavigationAutoHideChange: (Boolean) -> Unit,
    settingsEditable: Boolean,
    themeMode: ThemeMode,
    settingsReadError: Boolean,
    onRetrySettings: () -> Unit,
    dataSourceContent: @Composable (() -> Unit) -> Unit,
    modelContent: @Composable (Dp, LazyListState, (String) -> Unit) -> Unit,
) {
    val background = MaterialTheme.colorScheme.surfaceContainerLowest
    val density = LocalDensity.current
    val scrollThreshold = with(density) { 12.dp.toPx() }
    val navigationScroll = remember(scrollThreshold) { NavigationScrollState(scrollThreshold) }
    val autoHideEnabled = navigationAutoHideEnabled && !touchExplorationEnabled
    LaunchedEffect(pagerState, navigationScroll, autoHideEnabled) {
        snapshotFlow { pagerState.currentPage to (pagerState.currentPageOffsetFraction != 0f) }.collect {
            // 只响应真实横移：纵向列表松手也可能让 Pager 短暂进入零位移 fling。
            navigationScroll.show()
        }
    }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showDataSource by rememberSaveable { mutableStateOf(false) }
    val closeAboutPage = { if (showDataSource) showDataSource = false else showAbout = false }
    var showAppearance by rememberSaveable { mutableStateOf(false) }
    var showLanguage by rememberSaveable { mutableStateOf(false) }
    val language = rememberAppLanguagePreference()
    var showDatabase by rememberSaveable { mutableStateOf(false) }
    var showComponents by rememberSaveable { mutableStateOf(false) }
    // 旧版本可能只保存了数据库子页；返回时仍应显示调试页。
    var showDebug by rememberSaveable { mutableStateOf(showDatabase || showComponents) }
    var selectedBenchmarkId by rememberSaveable { mutableStateOf<String?>(null) }
    var retainedBenchmarkId by remember { mutableStateOf(selectedBenchmarkId) }
    val benchmarkTransition = remember { RetainedPageTransitionController(selectedBenchmarkId != null) }
    val benchmarkMainVisibility = rememberRetainedPageVisibility(benchmarkTransition.main, benchmarkTransition::onMainTargetComposed)
    val leaderboardVisibility = rememberRetainedPageVisibility(benchmarkTransition.detail, benchmarkTransition::onDetailTargetComposed)
    LaunchedEffect(benchmarkTransition) { benchmarkTransition.run { selectedBenchmarkId = null } }
    val benchmarkExpansionProgress by leaderboardVisibility.transition.animateFloat(
        transitionSpec = { tween(SharedPageTransitionDurationMillis) }, label = "benchmark-container-expansion",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    val benchmarkExpansion = remember { { benchmarkExpansionProgress } }
    val leaderboardStates = rememberSaveableStateHolder()
    var selectedModelId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailSourceTag by rememberSaveable { mutableStateOf(GlassNavigationItem.Models.tag) }
    // ID 是可保存的导航状态；身份快照仅在当前进程的页面交接期间使用。
    var retainedModelId by remember { mutableStateOf(selectedModelId) }
    var initialIdentity by remember { mutableStateOf<ModelIdentitySnapshot?>(null) }
    val favoriteRemoval = remember { FavoriteRemovalTransition() }
    val detailTransition = remember { ModelDetailTransitionController(selectedModelId != null) }
    val mainVisibility = rememberRetainedPageVisibility(detailTransition.main, detailTransition::onMainTargetComposed)
    val detailVisibility = rememberRetainedPageVisibility(detailTransition.detail, detailTransition::onDetailTargetComposed)
    LaunchedEffect(detailTransition) {
        detailTransition.run { selectedModelId = null }
    }
    val expansionProgress by detailVisibility.transition.animateFloat(
        transitionSpec = { tween(ModelTransitionDurationMillis) }, label = "model-container-expansion",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    val expansion = remember { { expansionProgress } }
    val subpageVisible = showAbout || showAppearance || showLanguage || showDebug || retainedBenchmarkId != null || retainedModelId != null
    // 共享底栏不再位于主页面树内，需要显式上报主界面的隐藏条件（子页与向下滚动）。
    val barHiddenByMain = subpageVisible || (autoHideEnabled && navigationScroll.isHidden)
    SideEffect { onNavigationHiddenChange(barHiddenByMain) }
    LaunchedEffect(subpageVisible, navigationScroll) { navigationScroll.resetTracking() }
    val backState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
    LaunchedEffect(backState, detailTransition, benchmarkTransition) {
        snapshotFlow { backState.transitionState }.collect { state ->
            if (state is NavigationEventTransitionState.InProgress && selectedModelId != null) {
                detailTransition.seekBack(state.latestEvent.progress)
            } else if (state is NavigationEventTransitionState.InProgress && selectedBenchmarkId != null) {
                benchmarkTransition.seekBack(state.latestEvent.progress)
            }
            // Idle 不重置动画；取消／确认回调明确决定结算方向。
        }
    }
    // 设计预览没有 Activity 提供的返回事件 dispatcher。
    if (!LocalInspectionMode.current) {
        NavigationBackHandler(
            state = backState,
            isBackEnabled = isActive && subpageVisible && !showDatabase && !showComponents,
            onBackCancelled = {
                if (retainedModelId != null) detailTransition.cancelBack() else if (retainedBenchmarkId != null) benchmarkTransition.cancelBack()
            },
            onBackCompleted = {
                if (retainedModelId != null) detailTransition.exit()
                else if (retainedBenchmarkId != null) benchmarkTransition.exit()
                else if (showAppearance) showAppearance = false
                else if (showLanguage) showLanguage = false
                else if (showDebug) showDebug = false
                else closeAboutPage()
            },
        )
    }

    SharedTransitionLayout(Modifier.fillMaxSize().background(background)) {
        val sharedScope = this
        val transitioning = detailTransition.active || mainVisibility.transition.currentState != mainVisibility.transition.targetState ||
            detailVisibility.transition.currentState != detailVisibility.transition.targetState ||
            mainVisibility.transition.isRunning || detailVisibility.transition.isRunning || isTransitionActive
        val benchmarkTransitioning = benchmarkTransition.active ||
            benchmarkMainVisibility.transition.currentState != benchmarkMainVisibility.transition.targetState ||
            leaderboardVisibility.transition.currentState != leaderboardVisibility.transition.targetState ||
            benchmarkMainVisibility.transition.isRunning || leaderboardVisibility.transition.isRunning || isTransitionActive
        val placeMain = !showAbout && !showAppearance && !showLanguage && !showDebug &&
            (selectedBenchmarkId == null || benchmarkTransitioning) && (selectedModelId == null || transitioning)
        LaunchedEffect(selectedBenchmarkId, benchmarkTransitioning, leaderboardVisibility.transition.currentState) {
            if (selectedBenchmarkId == null && !benchmarkTransitioning &&
                leaderboardVisibility.transition.currentState == EnterExitState.PostExit) {
                // 交接后丢弃本次阅读状态；不在退出中回顶，重建／返回取消仍保留位置。
                retainedBenchmarkId?.let(leaderboardStates::removeState)
                retainedBenchmarkId = null
            }
        }
        LaunchedEffect(selectedModelId, transitioning, detailVisibility.transition.currentState) {
            if (selectedModelId == null && !transitioning && detailVisibility.transition.currentState == EnterExitState.PostExit) {
                // 共享覆盖层也完成交接后，才允许收藏来源卡片开始自己的退出动画。
                favoriteRemoval.finishReturn()
                retainedModelId = null
                initialIdentity = null
            }
        }
        RetainedPage(placeMain, interactive = isActive && !subpageVisible) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize().testTag("main-pager"),
                // 保留全部顶层页，切换时不重建列表或重启刷新提示的协程。
                beyondViewportPageCount = navigationItems.size - 1,
                key = { navigationItems[it].tag },
            ) { page ->
                val sourceTag = navigationItems[page].tag
                val scrollConnection = remember(page, navigationScroll, autoHideEnabled, subpageVisible, isActive) {
                    NavigationScrollConnection(navigationScroll) {
                        isActive && autoHideEnabled && !subpageVisible && !pagerState.isScrollInProgress && pagerState.settledPage == page
                    }
                }
                Box(Modifier.fillMaxSize().nestedScroll(scrollConnection)) {
                    // 离屏页仍保留组合，但只有真实来源注册共享元素，避免同 ID 的两张卡竞争匹配。
                    CompositionLocalProvider(LocalModelSharedTransition provides ModelSharedTransition(
                        sharedScope, mainVisibility,
                        enabled = placeMain && if (retainedModelId != null) sourceTag == detailSourceTag else page == pagerState.currentPage,
                        expansionProgress = expansion,
                        captureIdentity = { if (retainedModelId == null) initialIdentity = it },
                    )) {
                        val openModel: (String) -> Unit = { id ->
                            // 同一帧挂载详情目标，源页面一直保留到共享过渡完成。
                            if (retainedModelId == null) {
                                detailSourceTag = sourceTag
                                retainedModelId = id
                                selectedModelId = id
                                detailTransition.enter()
                            }
                        }
                        when (navigationItems[page]) {
                            GlassNavigationItem.Models -> CompositionLocalProvider(
                                LocalModelListVisible provides (isActive && !subpageVisible && pagerState.currentPage == page),
                                LocalFavoriteRemovalTransition provides favoriteRemoval,
                            ) {
                                modelContent(bottomOverlayPadding, modelListState, openModel)
                            }
                            GlassNavigationItem.Compare -> ComposeVisitedPage(pagerState, page) {
                                compareContent(bottomOverlayPadding, isActive && !subpageVisible && pagerState.isEnteringPage(page))
                            }
                            GlassNavigationItem.Benchmarks -> ComposeVisitedPage(pagerState, page) {
                                CompositionLocalProvider(
                                    LocalBenchmarkSharedTransition provides BenchmarkSharedTransition(
                                        sharedScope, benchmarkMainVisibility, enabled = placeMain,
                                        expansionProgress = benchmarkExpansion,
                                    ),
                                ) {
                                    benchmarkContent(
                                        bottomOverlayPadding,
                                        isActive && pagerState.isEnteringPage(page) && (!subpageVisible || retainedBenchmarkId != null),
                                    ) { id ->
                                        if (!subpageVisible && retainedBenchmarkId == null) {
                                            retainedBenchmarkId = id
                                            selectedBenchmarkId = id
                                            benchmarkTransition.enter()
                                        }
                                    }
                                }
                            }
                            GlassNavigationItem.Settings -> SettingsScreen(
                                update = LocalUpdate.current?.state?.value,
                                onShowUpdate = LocalUpdate.current?.open ?: {},
                                bottomOverlayPadding = bottomOverlayPadding,
                                onShowAbout = { showAbout = true },
                                onShowAppearance = { showAppearance = true },
                                language = language.selected,
                                onShowLanguage = { showLanguage = true },
                                debugEntry = DebugFeature.settingsEntry,
                                onShowDebug = { showDebug = true },
                                navigationAutoHideEnabled = navigationAutoHideEnabled,
                                onNavigationAutoHideChange = onNavigationAutoHideChange,
                                canEdit = settingsEditable,
                                themeMode = themeMode,
                                hasReadError = settingsReadError,
                                onRetry = onRetrySettings,
                            )
                        }
                    }
                }
            }
        }
        if (showAbout) {
            val aboutState = rememberLazyListState()
            if (showDataSource) dataSourceContent(closeAboutPage)
            else AboutRoute(aboutState, closeAboutPage, onShowDataSource = { showDataSource = true })
        }
        if (showAppearance) {
            appearanceContent { showAppearance = false }
        }
        if (showLanguage) {
            LanguageScreen(language.selected, language::select, onBack = { showLanguage = false })
        }
        if (showDebug) {
            val debugVisible = !showDatabase && !showComponents
            RetainedPage(placed = debugVisible, interactive = isActive && debugVisible) {
                debugContent(
                    isActive && debugVisible, { showDebug = false }, { showDatabase = true }, { showComponents = true },
                )
            }
            if (showDatabase) {
                databaseContent { showDatabase = false }
            }
            if (showComponents) {
                componentsContent { showComponents = false }
            }
        }
        retainedBenchmarkId?.let { id ->
            RetainedPage(placed = retainedModelId == null || transitioning,
                interactive = retainedModelId == null && selectedBenchmarkId != null && benchmarkTransition.interactive) {
                CompositionLocalProvider(LocalBenchmarkSharedTransition provides BenchmarkSharedTransition(
                    sharedScope, leaderboardVisibility, enabled = true, expansionProgress = benchmarkExpansion,
                )) {
                    leaderboardStates.SaveableStateProvider(id) {
                        BenchmarkLeaderboardContainer(id) {
                            leaderboardContent(id, benchmarkTransition::exit) { modelId ->
                                if (retainedModelId == null && selectedBenchmarkId == id) {
                                    detailSourceTag = GlassNavigationItem.Benchmarks.tag
                                    retainedModelId = modelId
                                    selectedModelId = modelId
                                    detailTransition.enter()
                                }
                            }
                        }
                    }
                }
            }
        }
        retainedModelId?.let { id ->
            RetainedPage(placed = true, interactive = selectedModelId != null && detailTransition.interactive) {
                CompositionLocalProvider(LocalModelSharedTransition provides ModelSharedTransition(
                    sharedScope, detailVisibility, enabled = true,
                    expansionProgress = expansion,
                    initialIdentity = initialIdentity?.takeIf { it.id == id },
                ), LocalFavoriteRemovalTransition provides favoriteRemoval) {
                    key(id) {
                        ModelDetailContainer(id) { detailContent(id, detailTransition::exit) }
                    }
                }
            }
        }
    }
}

private fun PagerState.isEnteringPage(page: Int): Boolean = currentPage == page && targetPage == page

/** Pager 保留已访问页的阅读状态；数据预加载不触发首次组合。 */
@Composable
private fun ComposeVisitedPage(pagerState: PagerState, page: Int, content: @Composable () -> Unit) {
    var visited by remember { mutableStateOf(false) }
    val inViewport by remember(pagerState, page) {
        derivedStateOf {
            pagerState.currentPage == page || pagerState.layoutInfo.visiblePagesInfo.any { it.index == page }
        }
    }
    if (visited || inViewport) {
        if (!visited) SideEffect { visited = true }
        content()
    }
}

/** 退出时保留布局供容器边界匹配，但立即屏蔽旧页面的触摸与无障碍操作。 */
@Composable
private fun RetainedPage(
    placed: Boolean,
    interactive: Boolean,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        Modifier.fillMaxSize()
            .then(if (!interactive) Modifier.focusProperties { canFocus = false }.clearAndSetSemantics {} else Modifier)
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    if (placed) placeable.placeRelative(0, 0)
                }
            },
    ) {
        content()
        if (!interactive) Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        })
    }
}
