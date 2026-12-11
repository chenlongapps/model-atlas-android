package io.github.chenlongapps.modelatlas.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.ui.chat.ChatUiState
import io.github.chenlongapps.modelatlas.ui.preview.AtlasCompactPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasComponentPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasComponentStatePreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasPreviewTheme
import io.github.chenlongapps.modelatlas.ui.preview.ChatPreviewData
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

@AtlasComponentPreview
@AtlasCompactPreview
@Composable
private fun GlassNavigationPreview() = BottomBarPreview(BottomBarMode.Navigation, ChatUiState())

@AtlasComponentPreview
@Composable
private fun ChatComposerEmptyPreview() = BottomBarPreview(BottomBarMode.Chat, ChatPreviewData.ready)

@AtlasComponentStatePreview
@Composable
private fun ChatComposerMultilinePreview() = BottomBarPreview(BottomBarMode.Chat, ChatPreviewData.composerDraft)

@AtlasComponentStatePreview
@Composable
private fun ChatComposerGeneratingPreview() = BottomBarPreview(BottomBarMode.Chat, ChatPreviewData.ready.copy(isGenerating = true))

@Composable
private fun BottomBarPreview(mode: BottomBarMode, chat: ChatUiState) = AtlasPreviewTheme {
    val items = previewNavigationItems
    Box(Modifier.height(260.dp).padding(Spacing.PageGutter), contentAlignment = Alignment.BottomCenter) {
        MorphingBottomBar(
            mode = mode,
            pagerState = rememberPagerState { items.size },
            items = items,
            backdrop = null,
            chatState = rememberUpdatedState(chat),
            onNavigate = {},
            onModelsDoubleClick = {},
            onToggleChat = {},
            onChatInput = {},
            onSend = {},
            onStop = {},
        )
    }
}

private val previewNavigationItems = listOf(
    GlassNavigationItem.Models, GlassNavigationItem.Benchmarks, GlassNavigationItem.Compare, GlassNavigationItem.Settings,
)
