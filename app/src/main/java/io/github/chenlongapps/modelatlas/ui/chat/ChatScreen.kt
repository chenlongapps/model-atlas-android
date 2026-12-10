package io.github.chenlongapps.modelatlas.ui.chat

import android.content.ClipData
import android.content.ClipDescription
import android.content.res.Configuration
import android.os.PersistableBundle
import android.view.WindowInsets as PlatformWindowInsets
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutBoundsHolder
import androidx.compose.ui.layout.layoutBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventState
import com.kyant.backdrop.Backdrop
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmReasoningEffort
import io.github.chenlongapps.modelatlas.ai.ChatContentBlock
import io.github.chenlongapps.modelatlas.ai.ChatError
import io.github.chenlongapps.modelatlas.ai.ChatReply
import io.github.chenlongapps.modelatlas.ai.ChatReplyStatus
import io.github.chenlongapps.modelatlas.ai.ChatToolActivity
import io.github.chenlongapps.modelatlas.ai.history.ChatScrollPosition
import io.github.chenlongapps.modelatlas.ui.components.glass.GlassStyle
import io.github.chenlongapps.modelatlas.ui.components.glass.captureGlassBackdrop
import io.github.chenlongapps.modelatlas.ui.components.glass.glassSurface
import io.github.chenlongapps.modelatlas.ui.components.glass.rememberGlassBackdrop
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import kotlinx.coroutines.launch

private val catalogChatSuggestions = listOf(
    R.string.chat_suggestion_catalog_search,
    R.string.chat_suggestion_catalog_detail,
    R.string.chat_suggestion_catalog_ranking,
    R.string.chat_suggestion_catalog_prices,
)
private val plainChatSuggestions = listOf(
    R.string.chat_suggestion_context,
    R.string.chat_suggestion_price,
    R.string.chat_suggestion_weights,
)
private val chatTopFadeTail = 24.dp
private val chatLatestActionVisual = 40.dp
private val chatTurnSpacing = 10.dp

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ChatScreen(
    uiState: ChatUiState,
    modifier: Modifier = Modifier,
    bottomOverlayPadding: Dp = 0.dp,
    isVisible: Boolean = true,
    onBack: (() -> Unit)? = null,
    onSendSuggestion: (String) -> Unit = {},
    onRetry: () -> Unit = {},
    onOpenConfig: () -> Unit = {},
    onEditConfig: (String, String, String) -> Unit = { _, _, _ -> },
    onEditProtocol: (LlmProtocol) -> Unit = {},
    onEditReasoningEffort: (LlmReasoningEffort?) -> Unit = {},
    onApplyConfig: () -> Unit = {},
    onDismissConfig: () -> Unit = {},
    onReloadConfig: () -> Unit = {},
    onRequestClearConfig: () -> Unit = {},
    onCancelClearConfig: () -> Unit = {},
    onClearConfig: () -> Unit = {},
    listState: LazyListState? = null,
    onEditCatalogTools: (Boolean) -> Unit = {},
    onUsePlainChat: () -> Unit = {},
    onOpenModel: ((AssistantModelSelection) -> Unit)? = null,
    onStartNewChat: () -> Unit = {},
    onSelectConversation: (String) -> Unit = {},
    onRenameConversation: (String, String) -> Unit = { _, _ -> },
    onPinConversation: (String, Boolean) -> Unit = { _, _ -> },
    onDeleteConversation: (String) -> Unit = {},
    onRetryHistory: () -> Unit = {},
    onSaveScroll: (Long, ChatScrollPosition) -> Unit = { _, _ -> },
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    // 在列表项外抽样，避免滚动、配置面板开合或输入引发的重组换题。
    val catalogSuggestions = remember { catalogChatSuggestions.shuffled().take(3) }
    val suggestions = if (uiState.catalogToolsEnabled) catalogSuggestions else plainChatSuggestions
    val conversationKey = uiState.conversationKey
    val messages = listState ?: key(conversationKey) {
        rememberLazyListState(uiState.scroll.index, uiState.scroll.offset)
    }
    var followLatest by rememberSaveable(conversationKey) { mutableStateOf(uiState.scroll.followLatest) }
    var modelReturnAnchor by rememberSaveable(conversationKey) { mutableStateOf<IntArray?>(null) }
    val messageViewport = remember { LayoutBoundsHolder() }
    var newChatNotice by rememberSaveable(isVisible) { mutableIntStateOf(0) }
    var historyVisible by rememberSaveable(isVisible) { mutableStateOf(false) }
    val latestSaveScroll by rememberUpdatedState(onSaveScroll)
    val checkpoint = {
        latestSaveScroll(conversationKey, ChatScrollPosition(
            messages.firstVisibleItemIndex, messages.firstVisibleItemScrollOffset, followLatest,
        ))
    }
    val scrollConnection = remember(messages, conversationKey) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && consumed.y > 0f) followLatest = false
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(messages, isVisible) {
        if (!isVisible) return@LaunchedEffect
        snapshotFlow { messages.isScrollInProgress && !messages.canScrollForward }.collect { reachedBottom ->
            if (reachedBottom && modelReturnAnchor == null) followLatest = true
        }
    }
    if (isVisible && !uiState.historyLoading) {
        LaunchedEffect(messages, conversationKey) {
            snapshotFlow {
                ChatScrollPosition(messages.firstVisibleItemIndex, messages.firstVisibleItemScrollOffset, followLatest)
                    .takeIf { messages.layoutInfo.visibleItemsInfo.isNotEmpty() }
            }.collect { position -> if (position != null) latestSaveScroll(conversationKey, position) }
        }
        val latestTurn = uiState.turns.lastOrNull()
        val shouldFollow by rememberUpdatedState(followLatest)
        LaunchedEffect(messages, conversationKey, latestTurn) {
            val anchor = modelReturnAnchor
            if (anchor != null) {
                val (index, offset) = anchor
                if (index != messages.firstVisibleItemIndex || offset != messages.firstVisibleItemScrollOffset) {
                    messages.scrollToItem(index, offset)
                }
                modelReturnAnchor = null
            }
            messages.followChatLatest(latestTurn) { shouldFollow }
        }
    }
    // 发送动作位于共享底栏；出现新轮次时恢复跟随并滚到末尾。
    var knownTurnCount by rememberSaveable(conversationKey) { mutableIntStateOf(uiState.turns.size) }
    LaunchedEffect(conversationKey, uiState.turns.size, isVisible) {
        if (!isVisible) return@LaunchedEffect
        val previousTurnCount = knownTurnCount
        knownTurnCount = uiState.turns.size
        if (uiState.turns.size > previousTurnCount) {
            followLatest = true
            withFrameNanos { }
            messages.scrollToChatBottom()
        } else if (uiState.turns.isEmpty() && previousTurnCount > 0) {
            followLatest = true
            messages.requestScrollToItem(0)
        }
    }
    // IME 可见性不能由 bottom > 0 推断：浮动键盘或已处理 inset 的宿主可能高度为零。
    val imeVisible = WindowInsets.isImeVisible
    val view = LocalView.current
    if (!LocalInspectionMode.current) {
        val backOwner = rememberNavigationEventDispatcherOwner(enabled = isVisible)
        CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides backOwner) {
            NavigationBackHandler(
                state = rememberNavigationEventState(currentInfo = NavigationEventInfo.None),
                isBackEnabled = imeVisible && uiState.configDraft == null && !historyVisible,
                onBackCompleted = { keyboard?.hide() },
            )
        }
    }
    val title = stringResource(R.string.chat_title)
    val background = MaterialTheme.colorScheme.surfaceContainerLowest
    val openConfig = { checkpoint(); focus.clearFocus(); keyboard?.hide(); onOpenConfig() }
    val openModel = onOpenModel?.takeIf { isVisible }?.let { open ->
        { model: AssistantModelSelection ->
            modelReturnAnchor = intArrayOf(messages.firstVisibleItemIndex, messages.firstVisibleItemScrollOffset)
            // 与手动离开末尾一样，保留阅读锚点，直到用户回到最新消息。
            followLatest = false
            checkpoint()
            focus.clearFocus(force = true)
            keyboard?.hide()
            open(model)
        }
    }
    val navigateBack: (() -> Unit)? = onBack?.let { back ->
        {
            // 点击可能早于 IME inset 引起的重组，按此时的窗口状态决定是否退页。
            if (view.rootWindowInsets?.isVisible(PlatformWindowInsets.Type.ime()) ?: imeVisible) {
                keyboard?.hide()
            } else {
                checkpoint()
                back()
            }
        }
    }
    val imeBottom = WindowInsets.ime.only(WindowInsetsSides.Bottom)
    val safeDrawing = WindowInsets.safeDrawing
    val safeHorizontal = safeDrawing.only(WindowInsetsSides.Horizontal)
    val safeTop = safeDrawing.asPaddingValues().calculateTopPadding()
    val topFadeHeight = safeTop + Spacing.ComponentGap + Dimensions.MinTouchTarget + chatTopFadeTail
    val bottomFadeHeight = safeDrawing.exclude(imeBottom).asPaddingValues().calculateBottomPadding() + bottomOverlayPadding
    val backdrop = rememberGlassBackdrop(background)
    val canScrollToLatest by remember(messages) { derivedStateOf { messages.canScrollForward } }
    Surface(
        modifier = modifier.fillMaxSize()
            .semantics { paneTitle = title }
            .testTag("chat-screen"),
        color = background,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        // 只有键盘收缩视口。系统栏和浮层的避让放进列表首尾，让消息滚到渐变后面。
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(imeBottom)) {
            val showLatest = uiState.configDraft == null && uiState.turns.isNotEmpty() &&
                !followLatest && canScrollToLatest && maxHeight >= topFadeHeight + bottomFadeHeight + 112.dp
            var latestActionHeight by remember { mutableIntStateOf(0) }
            val latestPadding = if (showLatest) with(LocalDensity.current) { latestActionHeight.toDp() } + 8.dp else 0.dp
            val bottomPadding = bottomFadeHeight + latestPadding
            Box(Modifier.matchParentSize().captureGlassBackdrop(backdrop).chatEdgeFades(background, topFadeHeight, bottomPadding)) {
                LazyColumn(
                    state = messages,
                    modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(safeHorizontal)
                        .widthIn(max = 720.dp).fillMaxSize()
                        .layoutBounds(messageViewport).nestedScroll(scrollConnection).testTag("chat-messages"),
                    contentPadding = PaddingValues(
                        start = Spacing.PageGutter, end = Spacing.PageGutter,
                        top = topFadeHeight + 4.dp, bottom = bottomPadding + 4.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
                ) {
                    items(uiState.turns, key = { it.id }, contentType = { "turn" }) { turn ->
                        key(conversationKey) {
                            ChatTurnContent(
                                turn, canRetry = isVisible && turn === uiState.turns.lastOrNull() && uiState.canStartRequest,
                                onRetry = onRetry, interactive = isVisible, catalogToolsEnabled = uiState.catalogToolsEnabled,
                                onUsePlainChat = onUsePlainChat, onOpenModel = openModel,
                                conversationKey = conversationKey, viewport = messageViewport,
                            )
                        }
                    }
                    if (uiState.configLoading || uiState.configLoadFailed) {
                        item(key = "session-status", contentType = "session-status") {
                            ChatConversationStatus(uiState, isVisible, onReloadConfig)
                        }
                    }
                    if (uiState.turns.isEmpty() && uiState.historyLoading) item(key = "history-loading") {
                        ChatProgressStatus(R.string.chat_history_loading)
                    }
                    if (uiState.historyError && !historyVisible) item(key = "history-error") {
                        Column {
                            Text(
                                stringResource(R.string.chat_history_error),
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(onClick = onRetryHistory, enabled = isVisible) {
                                Text(stringResource(R.string.chat_history_retry))
                            }
                        }
                    }
                    if (uiState.turns.isEmpty() && !uiState.historyLoading) item(key = "welcome") {
                        ChatWelcome(
                            suggestions,
                            suggestionsEnabled = isVisible && uiState.canSendSuggestion,
                            showSetup = uiState.modelId == null && !uiState.configLoading && !uiState.configLoadFailed,
                            setupEnabled = isVisible && uiState.configDraft == null && !uiState.configSaving,
                            onSetup = openConfig,
                        ) { text ->
                            focus.clearFocus()
                            keyboard?.hide()
                            onSendSuggestion(text)
                        }
                    }
                }
            }
            if (isVisible) {
                val latestScope = rememberCoroutineScope()
                Box(
                    Modifier.align(Alignment.BottomCenter).windowInsetsPadding(safeHorizontal)
                        .widthIn(max = 720.dp).fillMaxWidth()
                        .padding(start = Spacing.PageGutter, end = Spacing.PageGutter, bottom = bottomFadeHeight + Spacing.ExtraSmall),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedVisibility(
                        visible = showLatest,
                        enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.82f),
                        exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.82f),
                        label = "Return to latest",
                    ) {
                        ChatLatestAction(
                            backdrop = backdrop,
                            onClick = {
                                latestScope.launch {
                                    messages.scrollToChatBottom()
                                    followLatest = true
                                }
                            },
                            modifier = Modifier
                                .onSizeChanged { latestActionHeight = it.height }
                                .testTag("chat-return-to-latest"),
                        )
                    }
                }
            }
            ChatFloatingActions(
                uiState, isVisible, navigateBack, backdrop,
                onNewChat = {
                    checkpoint()
                    focus.clearFocus()
                    keyboard?.hide()
                    when {
                        uiState.isGenerating -> newChatNotice = R.string.chat_new_stop_notice
                        uiState.conversationId == null && uiState.input.isNotEmpty() -> newChatNotice = R.string.chat_new_draft_notice
                        else -> onStartNewChat()
                    }
                },
                onOpenHistory = {
                    checkpoint()
                    focus.clearFocus()
                    keyboard?.hide()
                    historyVisible = true
                },
                modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(safeHorizontal)
                    .padding(start = Spacing.PageGutter, end = Spacing.PageGutter, top = safeTop + Spacing.ComponentGap),
            )
        }
    }
    if (isVisible && newChatNotice != 0 && uiState.canStartNewChat) {
        AlertDialog(
            onDismissRequest = { newChatNotice = 0 },
            title = { Text(stringResource(R.string.chat_new)) },
            text = { Text(stringResource(newChatNotice)) },
            dismissButton = {
                TextButton(onClick = { newChatNotice = 0 }) { Text(stringResource(R.string.chat_config_cancel)) }
            },
            confirmButton = {
                TextButton(onClick = {
                    newChatNotice = 0
                    onStartNewChat()
                }) { Text(stringResource(R.string.chat_new_confirm)) }
            },
        )
    }
    if (isVisible && historyVisible && uiState.configDraft == null) {
        ChatHistorySheet(
            uiState,
            onDismiss = { historyVisible = false },
            onSelect = { checkpoint(); onSelectConversation(it) },
            onRename = onRenameConversation,
            onPin = onPinConversation,
            onDelete = { checkpoint(); onDeleteConversation(it) },
            onRetry = onRetryHistory,
            onOpenConfig = openConfig,
        )
    }
    uiState.configDraft?.takeIf { isVisible }?.let { draft ->
        ChatConfigSheet(draft, onEditConfig, onApplyConfig, onDismissConfig,
            loading = uiState.configLoading, saving = uiState.configSaving, loadFailed = uiState.configLoadFailed,
            failure = uiState.configFailure, confirmClear = uiState.confirmClearConfig,
            startsNewConversation = draft.changed && uiState.turns.isNotEmpty(),
            onReload = onReloadConfig, onRequestClear = onRequestClearConfig,
            onCancelClear = onCancelClearConfig, onClear = onClearConfig, onEditCatalogTools = onEditCatalogTools,
            onEditProtocol = onEditProtocol, onEditReasoningEffort = onEditReasoningEffort,
        )
    }
}

private fun Modifier.chatEdgeFades(color: Color, topHeight: Dp, bottomHeight: Dp) = drawWithCache {
    val preferredTop = topHeight.toPx()
    val preferredBottom = bottomHeight.toPx()
    // 横屏或键盘打开时也留一段未遮罩的正文，不让两端渐变叠加。
    val scale = ((size.height - 48.dp.toPx()).coerceAtLeast(0f) / (preferredTop + preferredBottom)).coerceAtMost(1f)
    val top = preferredTop * scale
    val bottom = preferredBottom * scale
    val topFade = if (top > 0f) Brush.verticalGradient(
        0f to color.copy(alpha = 0.96f),
        0.54f to color.copy(alpha = 0.74f),
        1f to color.copy(alpha = 0f),
        endY = top,
    ) else null
    val bottomFade = if (bottom > 0f) Brush.verticalGradient(
        0f to color.copy(alpha = 0f),
        0.46f to color.copy(alpha = 0.74f),
        1f to color.copy(alpha = 0.96f),
        startY = size.height - bottom,
        endY = size.height,
    ) else null
    onDrawWithContent {
        drawContent()
        topFade?.let { drawRect(it, size = Size(size.width, top)) }
        bottomFade?.let {
            drawRect(it, topLeft = Offset(0f, size.height - bottom), size = Size(size.width, bottom))
        }
    }
}

@Composable
private fun ChatWelcome(
    suggestions: List<Int>,
    suggestionsEnabled: Boolean,
    showSetup: Boolean,
    setupEnabled: Boolean,
    onSetup: () -> Unit,
    onSend: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            stringResource(R.string.chat_welcome),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        if (showSetup) {
            Button(onClick = onSetup, enabled = setupEnabled, modifier = Modifier.heightIn(min = Dimensions.MinTouchTarget).testTag("chat-config-setup")) {
                Text(stringResource(R.string.chat_config_setup))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
            for (suggestion in suggestions) ChatSuggestion(suggestion, suggestionsEnabled, onSend)
        }
    }
}

@Composable
private fun ChatSuggestion(@StringRes suggestion: Int, enabled: Boolean, onSend: (String) -> Unit) {
    val text = stringResource(suggestion)
    Surface(
        onClick = { onSend(text) }, enabled = enabled,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().testTag("chat-suggestion"),
    ) {
        Row(
            Modifier.heightIn(min = Dimensions.MinTouchTarget).padding(horizontal = Spacing.CardPadding, vertical = Spacing.CompactCardPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Icon(painterResource(R.drawable.ic_arrow_forward), contentDescription = null, modifier = Modifier.size(Dimensions.MediumIcon))
        }
    }
}

@Composable
private fun ChatConversationStatus(uiState: ChatUiState, enabled: Boolean, onReload: () -> Unit) {
    Column(Modifier.testTag("chat-session-status"), verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
        when {
            uiState.configLoading -> ChatProgressStatus(R.string.chat_config_loading)
            uiState.configLoadFailed -> if (uiState.configDraft == null) {
                uiState.configFailure?.let { ChatConfigFailure(it) }
                TextButton(onClick = onReload, enabled = enabled) { Text(stringResource(R.string.chat_config_reload)) }
            }
        }
    }
}

@Composable
private fun ChatProgressStatus(@StringRes message: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
        CircularProgressIndicator(Modifier.size(Dimensions.SmallProgressIndicator), strokeWidth = 2.dp)
        Text(
            stringResource(message),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ChatFloatingActions(
    uiState: ChatUiState,
    enabled: Boolean,
    onBack: (() -> Unit)?,
    backdrop: Backdrop?,
    onNewChat: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(modifier.fillMaxWidth()) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                enabled = enabled,
                modifier = Modifier.align(Alignment.CenterStart).size(Dimensions.MinTouchTarget)
                    .glassSurface(backdrop, CircleShape, GlassStyle.Subtle, tint = surface, fallbackColor = surface)
                    .testTag("chat-back"),
            ) {
                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_back))
            }
        }
        Row(
            Modifier.align(Alignment.CenterEnd)
                .glassSurface(backdrop, CircleShape, GlassStyle.Subtle, tint = surface, fallbackColor = surface),
        ) {
            IconButton(
                onClick = onNewChat,
                enabled = enabled && uiState.canStartNewChat,
                modifier = Modifier.size(Dimensions.MinTouchTarget).testTag("chat-new"),
            ) {
                Icon(painterResource(R.drawable.ic_new_chat), stringResource(R.string.chat_new))
            }
            IconButton(
                onClick = onOpenHistory,
                enabled = enabled && uiState.configDraft == null,
                modifier = Modifier.size(Dimensions.MinTouchTarget).testTag("chat-history"),
            ) {
                Icon(painterResource(R.drawable.ic_history), stringResource(R.string.chat_history_title))
            }
        }
    }
}

@Composable
private fun ChatLatestAction(
    backdrop: Backdrop?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    val label = stringResource(R.string.chat_return_to_latest)
    IconButton(
        onClick = onClick,
        modifier = modifier.size(Dimensions.MinTouchTarget),
    ) {
        Box(
            Modifier.size(chatLatestActionVisual).glassSurface(
                backdrop, CircleShape, GlassStyle.Subtle, tint = surface, fallbackColor = surface,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_arrow_down), label,
                modifier = Modifier.size(Dimensions.MediumIcon),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ChatTurnContent(
    turn: ChatTurn,
    canRetry: Boolean,
    onRetry: () -> Unit,
    interactive: Boolean,
    catalogToolsEnabled: Boolean,
    onUsePlainChat: () -> Unit,
    onOpenModel: ((AssistantModelSelection) -> Unit)?,
    conversationKey: Long,
    viewport: LayoutBoundsHolder,
) {
    val reply by turn.reply.collectAsStateWithLifecycle()
    val showRetry = canRetry && (reply.status == ChatReplyStatus.FAILED || reply.status == ChatReplyStatus.STOPPED)
    Column(Modifier.fillMaxWidth().testTag("chat-turn-${turn.id}"), verticalArrangement = Arrangement.spacedBy(chatTurnSpacing)) {
        UserMessage(turn)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.CardSectionGap)) {
            key(reply.attempt) {
                ChatReplyBlocks(turn.id, reply, interactive, onOpenModel, conversationKey, viewport)
            }
            val showPlainChat = showRetry && catalogToolsEnabled && reply.error == ChatError.TOOLS_UNSUPPORTED
            if (reply.status != ChatReplyStatus.STREAMING &&
                (reply.status != ChatReplyStatus.COMPLETE || reply.blocks.none { block ->
                    block is ChatContentBlock.Markdown || block is ChatContentBlock.Data ||
                        block is ChatContentBlock.Reasoning && block.text.isNotBlank()
                })
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
                    ChatReplyStatusNotice(reply, catalogToolsEnabled)
                    if (showPlainChat) {
                        TextButton(onClick = onUsePlainChat, modifier = Modifier.testTag("chat-use-plain")) {
                            Text(stringResource(R.string.chat_use_plain))
                        }
                    }
                }
            }
            if (showRetry && !showPlainChat) {
                TextButton(onClick = onRetry, modifier = Modifier.testTag("chat-retry")) {
                    Text(stringResource(R.string.chat_retry))
                }
            }
        }
    }
}

@Composable
private fun ChatReplyBlocks(
    turnId: Long,
    reply: ChatReply,
    interactive: Boolean,
    onOpenModel: ((AssistantModelSelection) -> Unit)?,
    conversationKey: Long,
    viewport: LayoutBoundsHolder,
) {
    val blocks = reply.blocks
    if (blocks.isEmpty()) return
    Column(Modifier.testTag("chat-reply-$turnId"), verticalArrangement = Arrangement.spacedBy(chatTurnSpacing)) {
        var index = 0
        while (index < blocks.size) {
            val start = index++
            key(start) {
                when (val block = blocks[start]) {
                    is ChatContentBlock.Markdown -> AssistantMarkdown(
                        block.text,
                        streaming = start == blocks.lastIndex && reply.status == ChatReplyStatus.STREAMING,
                    )
                    is ChatContentBlock.Data -> AssistantDataRenderer(
                        block.component, onOpenModel, interactive,
                        source = AssistantModelSource(conversationKey, turnId, reply.attempt, start),
                        viewport = viewport,
                    )
                    is ChatContentBlock.Reasoning, is ChatToolActivity -> {
                        while (index < blocks.size && blocks[index].isExecutionStep) index++
                        ChatExecutionProcess(
                            turnId = turnId,
                            start = start,
                            blocks = blocks.subList(start, index),
                            tailStatus = reply.status.takeIf { index == blocks.size },
                            enabled = interactive,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatReplyStatusNotice(reply: ChatReply, catalogToolsEnabled: Boolean) {
    if (reply.status == ChatReplyStatus.WAITING) {
        ChatProgressStatus(R.string.chat_waiting)
        return
    }
    val colors = MaterialTheme.colorScheme
    val message = when (reply.status) {
        ChatReplyStatus.FAILED -> when (reply.error) {
            ChatError.NETWORK -> stringResource(R.string.chat_error_network)
            ChatError.TIMEOUT -> stringResource(R.string.chat_error_timeout)
            ChatError.THINKING_REJECTED -> stringResource(R.string.chat_error_thinking_rejected)
            ChatError.HTTP -> stringResource(R.string.chat_error_http, reply.httpStatus ?: 0)
            ChatError.PROTOCOL -> stringResource(R.string.chat_error_protocol)
            ChatError.REMOTE -> stringResource(R.string.chat_error_remote)
            ChatError.UNSUPPORTED_CONTINUATION -> stringResource(R.string.chat_error_unsupported_continuation)
            ChatError.CONTEXT_EXCEEDED -> stringResource(R.string.chat_error_context_exceeded)
            ChatError.TEXT_LOOP -> stringResource(R.string.chat_error_text_loop)
            ChatError.TOOLS_UNSUPPORTED -> stringResource(
                if (catalogToolsEnabled) R.string.chat_error_tools_unsupported else R.string.chat_tools_plain_enabled,
            )
            else -> stringResource(R.string.chat_error_unknown)
        }
        ChatReplyStatus.STOPPED -> stringResource(R.string.chat_stopped)
        ChatReplyStatus.COMPLETE -> stringResource(R.string.chat_empty_response)
        else -> return
    }
    Text(
        message,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = if (reply.status == ChatReplyStatus.FAILED) colors.error else colors.onSurfaceVariant,
    )
}

@Composable
private fun UserMessage(turn: ChatTurn) {
    val userLabel = stringResource(R.string.chat_user)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val bubbleMaxWidth = maxWidth * 0.85f
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.Bottom) {
            // 权重不填满，让短消息贴合文字，也不抢选择手势。
            Surface(
                modifier = Modifier.weight(1f, fill = false).widthIn(max = bubbleMaxWidth)
                    .testTag("chat-user-${turn.id}").semantics { contentDescription = userLabel },
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium,
            ) {
                SelectionContainer(Modifier.padding(horizontal = 14.dp, vertical = Spacing.Small)) {
                    Text(turn.user, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp))
                }
            }
        }
    }
}

/** 跟随列表实测高度，覆盖异步 Markdown 排版，且不使历史列表或输入区逐 token 重组。
 * 正向列表使阅读同一条长回复的中部也保持原文字锚点（反向整项布局会随增长移动文字）。 */
private suspend fun LazyListState.followChatLatest(turn: ChatTurn?, shouldFollow: () -> Boolean) {
    if (turn == null) return
    snapshotFlow {
        val layout = layoutInfo
        val viewport = layout.viewportSize to layout.afterContentPadding
        Triple(viewport, layout.totalItemsCount, layout.visibleItemsInfo.lastOrNull { it.key == turn.id }?.size)
    }.collect { (_, itemCount, _) ->
        // 异步排版可能暂时把末项移出视口。仍在跟随时重新定位到末尾。
        if (itemCount > 0 && shouldFollow()) scrollToChatBottom()
    }
}

private suspend fun LazyListState.scrollToChatBottom() {
    val last = layoutInfo.totalItemsCount - 1
    if (last < 0) return
    if (layoutInfo.visibleItemsInfo.none { it.index == last }) scrollToItem(last)
    // offset 使用实测整项高度，LazyColumn 会约束在真实内容尾部，不限制长回复的长度。
    val height = layoutInfo.visibleItemsInfo.lastOrNull { it.index == last }?.size ?: 0
    scrollToItem(last, height)
}

@Composable
internal fun CopyCodeButton(text: String, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    IconButton(modifier = modifier.size(Dimensions.MinTouchTarget), onClick = {
        scope.launch {
            val clip = ClipData.newPlainText("", text)
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
            clipboard.setClipEntry(ClipEntry(clip))
        }
    }) {
        Icon(
            painterResource(R.drawable.ic_content_copy), stringResource(R.string.chat_copy_code),
            modifier = Modifier.size(Dimensions.SmallIcon),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview(name = "Chat · Light", showBackground = true)
@Preview(name = "Chat · Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Chat · Large font", widthDp = 320, fontScale = 2f)
@Preview(name = "Chat · Landscape", widthDp = 740, heightDp = 360)
@Composable
private fun ChatPreview() {
    ModelAtlasTheme(dynamicColor = false) { ChatScreen(ChatUiState(), bottomOverlayPadding = 96.dp, onBack = {}) }
}
