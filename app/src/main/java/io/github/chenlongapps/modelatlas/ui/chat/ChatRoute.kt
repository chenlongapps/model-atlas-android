package io.github.chenlongapps.modelatlas.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun ChatRoute(
    bottomOverlayPadding: Dp = 0.dp,
    isVisible: Boolean = true,
    onBack: (() -> Unit)? = null,
    onOpenModel: ((String) -> Unit)? = null,
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.flushHistory() }
    // 返回确认由宿主同步停止；动画退出端的可见性变化同样停止，配置重建不取消。
    LaunchedEffect(viewModel, isVisible) { if (!isVisible) viewModel.leaveAssistant() }
    ChatScreen(
        uiState = state,
        bottomOverlayPadding = bottomOverlayPadding,
        isVisible = isVisible,
        onBack = onBack,
        onOpenModel = onOpenModel,
        onStartNewChat = viewModel::startNewChat,
        onSelectConversation = viewModel::selectConversation,
        onRenameConversation = viewModel::renameConversation,
        onPinConversation = viewModel::setConversationPinned,
        onDeleteConversation = viewModel::deleteConversation,
        onRetryHistory = viewModel::retryHistory,
        onSaveScroll = viewModel::saveScroll,
        onSendSuggestion = viewModel::sendSuggestion,
        onRetry = viewModel::retry,
        onUsePlainChat = viewModel::usePlainChat,
        onEditCatalogTools = viewModel::editCatalogTools,
        onOpenConfig = viewModel::openConfig,
        onEditConfig = viewModel::editConfig,
        onEditProtocol = viewModel::editProtocol,
        onEditReasoningEffort = viewModel::editReasoningEffort,
        onEditThinkingBudget = viewModel::editThinkingBudget,
        onApplyConfig = viewModel::applyConfig,
        onDismissConfig = viewModel::dismissConfig,
        onReloadConfig = viewModel::retryLoadConfig,
        onRequestClearConfig = viewModel::requestClearConfig,
        onCancelClearConfig = viewModel::cancelClearConfig,
        onClearConfig = viewModel::clearConfig,
    )
}
