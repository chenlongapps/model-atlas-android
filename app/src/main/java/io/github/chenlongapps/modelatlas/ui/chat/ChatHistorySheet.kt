package io.github.chenlongapps.modelatlas.ui.chat

import android.view.WindowInsets as PlatformWindowInsets
import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.history.ChatSessionSummary
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ChatHistorySheet(
    uiState: ChatUiState,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onPin: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onRetry: () -> Unit,
    onOpenConfig: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var editTarget by remember { mutableStateOf<ChatSessionSummary?>(null) }
    var deleteTarget by remember { mutableStateOf<ChatSessionSummary?>(null) }
    val sheet = rememberStandardBottomSheetState(initialValue = SheetValue.Hidden, skipHiddenState = false)
    val scope = rememberCoroutineScope()
    val scrimColor = BottomSheetDefaults.ScrimColor
    val scrimAlpha by animateFloatAsState(
        if (sheet.targetValue == SheetValue.Hidden) 0f else scrimColor.alpha,
        label = "History scrim",
    )
    var closing by remember { mutableStateOf(false) }
    if (sheet.hasPartiallyExpandedState) {
        LaunchedEffect(sheet) { sheet.show() }
    }
    val title = stringResource(R.string.chat_history_title)
    val dismiss = stringResource(R.string.chat_history_dismiss)
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val groups = remember(uiState.history, query, zone, today) {
        val term = query.trim()
        uiState.history.asSequence()
            .filter { it.title.contains(term, ignoreCase = true) }
            .sortedWith(compareByDescending<ChatSessionSummary> { it.updatedAtEpochMillis }.thenBy { it.id })
            .groupBy { it.historyGroup(today, zone) }
    }
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    val beginClosing = { action: (() -> Unit)? ->
        if (!closing) {
            afterClose = action
            closing = true
        }
    }
    Dialog(
        onDismissRequest = { beginClosing(null) },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
            dismissOnBackPress = false,
        ),
    ) {
        val view = LocalView.current
        val lightBars = MaterialTheme.colorScheme.onSurface.luminance() < 0.5f
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.isNavigationBarContrastEnforced = false
                val bars = WindowCompat.getInsetsController(window, view)
                bars.isAppearanceLightNavigationBars = lightBars
                bars.isAppearanceLightStatusBars = lightBars
            }
        }
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val imeVisible = WindowInsets.isImeVisible
        NavigationBackHandler(
            state = rememberNavigationEventState(currentInfo = NavigationEventInfo.None),
            onBackCompleted = {
                if (view.rootWindowInsets?.isVisible(PlatformWindowInsets.Type.ime()) ?: imeVisible) {
                    focus.clearFocus()
                    keyboard?.hide()
                } else {
                    beginClosing(null)
                }
            },
        )
        LaunchedEffect(closing) {
            if (closing) {
                focus.clearFocus()
                keyboard?.hide()
                sheet.hide()
                onDismiss()
                afterClose?.invoke()
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
            val peekHeight = maxHeight * 0.8f
            val safeDrawing = WindowInsets.safeDrawing
            val viewportHeight by rememberUpdatedState(with(LocalDensity.current) { maxHeight.toPx() })
            val dismissSheet by rememberUpdatedState(onDismiss)
            LaunchedEffect(sheet, closing) {
                if (closing) return@LaunchedEffect
                var appeared = false
                // 入场动画可被手势中断。只有面板出现过且实际到达隐藏锚点才移除窗口。
                snapshotFlow {
                    val offset = runCatching { sheet.requireOffset() }.getOrDefault(viewportHeight)
                    val onScreen = offset < viewportHeight - 0.5f
                    val dismissed = sheet.currentValue == SheetValue.Hidden && sheet.targetValue == SheetValue.Hidden
                    onScreen to dismissed
                }.collect { (onScreen, dismissed) ->
                    if (onScreen) appeared = true
                    else if (appeared && dismissed) dismissSheet()
                }
            }
            BottomSheetScaffold(
                scaffoldState = rememberBottomSheetScaffoldState(sheet),
                sheetPeekHeight = peekHeight,
                sheetMaxWidth = Dimensions.PanelMaxWidth,
                sheetDragHandle = null,
                sheetSwipeEnabled = !closing,
                sheetContainerColor = MaterialTheme.colorScheme.surface,
                containerColor = Color.Transparent,
                sheetContent = {
                    Box(
                        Modifier
                            .testTag("chat-history-sheet")
                            .semantics { paneTitle = title }
                            // 保留全高以建立展开锚点，列表视口仅使用当前可见的高度。
                            .layout { measurable, constraints ->
                                val hiddenHeight = runCatching { sheet.requireOffset().roundToInt() }
                                    .getOrDefault(constraints.maxHeight)
                                    .coerceIn(0, constraints.maxHeight)
                                val visibleHeight = constraints.maxHeight - hiddenHeight
                                val topInset = (safeDrawing.getTop(this) - hiddenHeight).coerceIn(0, visibleHeight)
                                val contentHeight = visibleHeight - topInset
                                val content = measurable.measure(constraints.copy(minHeight = contentHeight, maxHeight = contentHeight))
                                layout(content.width, constraints.maxHeight) { content.placeRelative(0, topInset) }
                            }
                            .windowInsetsPadding(safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
                    ) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().testTag("chat-history-list"),
                            contentPadding = PaddingValues(start = Spacing.SheetGutter, end = Spacing.SheetGutter, bottom = Spacing.Medium),
                        ) {
                            item(key = "handle") {
                                val isExpanded = sheet.currentValue == SheetValue.Expanded
                                val label = if (isExpanded) dismiss else stringResource(R.string.chat_history_expand)
                                Box(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.MinTouchTarget)
                                        .clickable(enabled = !closing, role = Role.Button) {
                                            if (isExpanded) beginClosing(null)
                                            else scope.launch { sheet.expand() }
                                        }
                                        .semantics { contentDescription = label }
                                        .testTag("chat-history-handle"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BottomSheetDefaults.DragHandle()
                                }
                            }
                            item(key = "title") {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
                                ) {
                                    Text(
                                        title,
                                        Modifier.weight(1f).semantics { heading() },
                                        style = MaterialTheme.typography.titleLarge,
                                    )
                                    IconButton(
                                        onClick = { beginClosing(onOpenConfig) },
                                        enabled = !closing && !uiState.isGenerating && !uiState.configLoading && !uiState.configSaving,
                                        modifier = Modifier.testTag("chat-config"),
                                    ) {
                                        Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.chat_config_title))
                                    }
                                }
                            }
                            item(key = "search") {
                                OutlinedTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    modifier = Modifier.fillMaxWidth().padding(top = Spacing.ExtraSmall, bottom = Spacing.Medium)
                                        .testTag("chat-history-search"),
                                    label = { Text(stringResource(R.string.chat_history_search)) },
                                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                                    shape = MaterialTheme.shapes.medium,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = {
                                        focus.clearFocus()
                                        keyboard?.hide()
                                    }),
                                )
                            }
                            if (uiState.historyError) item(key = "error") {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                                    Text(
                                        stringResource(R.string.chat_history_error), Modifier.weight(1f),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    TextButton(onClick = onRetry) { Text(stringResource(R.string.chat_history_retry)) }
                                }
                            }
                            when {
                                uiState.historyLoading && groups.isEmpty() -> item(key = "loading") {
                                    Box(Modifier.fillMaxWidth().padding(Spacing.Large), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator()
                                    }
                                }
                                !uiState.historyError && groups.isEmpty() -> item(key = "empty") {
                                    Text(
                                        stringResource(if (query.isBlank()) R.string.chat_history_empty else R.string.chat_history_no_matches),
                                        Modifier.padding(vertical = Spacing.Medium),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            for (group in HistoryGroup.entries) {
                                val sessions = groups[group] ?: continue
                                item(key = group.name, contentType = "history-group") {
                                    Text(
                                        stringResource(group.label),
                                        Modifier.padding(start = Spacing.Medium, top = Spacing.Medium, bottom = Spacing.ExtraSmall).semantics { heading() },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                items(sessions, key = { it.id }, contentType = { "history-session" }) { session ->
                                    ChatHistoryRow(
                                        session = session,
                                        selected = session.id == uiState.conversationId,
                                        enabled = !closing && !uiState.historyLoading,
                                        onSelect = {
                                            beginClosing(null)
                                            onSelect(session.id)
                                        },
                                        onRename = { editTarget = session },
                                        onPin = { onPin(session.id, !session.pinned) },
                                        onDelete = { deleteTarget = session },
                                    )
                                }
                            }
                        }
                    }
                },
            ) {
                Box(
                    Modifier.fillMaxSize()
                        .drawBehind { drawRect(scrimColor.copy(alpha = scrimAlpha)) }
                        .clickable(interactionSource = null, indication = null, role = Role.Button) { beginClosing(null) }
                        .semantics { contentDescription = dismiss }
                        .testTag("chat-history-scrim"),
                )
            }
        }
    }
    editTarget?.let { session ->
        var name by remember(session.id) { mutableStateOf(session.title) }
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = { Text(stringResource(R.string.chat_history_rename)) },
            text = {
                OutlinedTextField(
                    name, { name = it.limitChatTitle() },
                    modifier = Modifier.fillMaxWidth().testTag("chat-history-name"),
                    label = { Text(stringResource(R.string.chat_history_name)) },
                    singleLine = true,
                )
            },
            dismissButton = {
                TextButton(onClick = { editTarget = null }) { Text(stringResource(R.string.chat_config_cancel)) }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank() && name.trim() != session.title,
                    onClick = { onRename(session.id, name.trim()); editTarget = null },
                ) { Text(stringResource(R.string.chat_history_save)) }
            },
        )
    }
    deleteTarget?.let { session ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.chat_history_delete_confirm)) },
            text = { Text(session.title, maxLines = 3, overflow = TextOverflow.Ellipsis) },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.chat_config_cancel)) }
            },
            confirmButton = {
                TextButton(onClick = { onDelete(session.id); deleteTarget = null }) {
                    Text(stringResource(R.string.chat_history_delete))
                }
            },
        )
    }
}

@Composable
private fun ChatHistoryRow(
    session: ChatSessionSummary,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onPin: () -> Unit,
    onDelete: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val optionsLabel = stringResource(R.string.chat_history_actions)
    Box {
        Box(
            Modifier.fillMaxWidth()
                .heightIn(min = Dimensions.MinTouchTarget)
                .clip(MaterialTheme.shapes.medium)
                .background(if (selected) colors.secondaryContainer else Color.Transparent)
                .combinedClickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onSelect,
                    onLongClick = { showMenu = true },
                    onLongClickLabel = optionsLabel,
                )
                .semantics { this.selected = selected }
                .testTag("chat-history-session-${session.id}")
                .padding(horizontal = Spacing.Medium, vertical = Spacing.Medium),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                session.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_history_rename)) },
                onClick = { showMenu = false; onRename() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(if (session.pinned) R.string.chat_history_unpin else R.string.chat_history_pin)) },
                onClick = { showMenu = false; onPin() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_history_delete), color = colors.error) },
                onClick = { showMenu = false; onDelete() },
            )
        }
    }
}

private enum class HistoryGroup(@param:StringRes val label: Int) {
    Pinned(R.string.chat_history_pinned),
    Today(R.string.chat_history_today),
    Yesterday(R.string.chat_history_yesterday),
    Recent(R.string.chat_history_recent),
    Older(R.string.chat_history_older),
}

private fun ChatSessionSummary.historyGroup(today: LocalDate, zone: ZoneId): HistoryGroup {
    if (pinned) return HistoryGroup.Pinned
    val date = Instant.ofEpochMilli(updatedAtEpochMillis).atZone(zone).toLocalDate()
    return when {
        date >= today -> HistoryGroup.Today
        date == today.minusDays(1) -> HistoryGroup.Yesterday
        date >= today.minusDays(6) -> HistoryGroup.Recent
        else -> HistoryGroup.Older
    }
}
