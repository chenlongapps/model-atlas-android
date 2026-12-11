package io.github.chenlongapps.modelatlas.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.chenlongapps.modelatlas.ui.preview.AtlasCompactPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasComponentPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasPreviewTheme
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenStatePreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasSheetPreviewFrame
import io.github.chenlongapps.modelatlas.ui.preview.ChatPreviewData
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

@AtlasScreenPreview
@Composable
private fun ChatConversationPreview() = AtlasPreviewTheme {
    ChatScreen(remember { ChatPreviewData.conversation() }, onBack = {})
}

@AtlasScreenStatePreview
@Composable
private fun ChatUnconfiguredPreview() = AtlasPreviewTheme {
    ChatScreen(ChatUiState(), onBack = {})
}

@AtlasScreenStatePreview
@Composable
private fun ChatFailedReplyPreview() = AtlasPreviewTheme {
    ChatScreen(remember { ChatPreviewData.failedConversation() }, onBack = {})
}

@AtlasScreenPreview
@Composable
private fun ChatConfigSheetPreview() = AtlasPreviewTheme {
    AtlasSheetPreviewFrame {
        ChatConfigSheet(ChatPreviewData.draft, onEdit = { _, _, _ -> }, onApply = {}, onDismiss = {})
    }
}

@AtlasScreenStatePreview
@Composable
private fun ChatConfigReadErrorPreview() = AtlasPreviewTheme {
    AtlasSheetPreviewFrame {
        ChatConfigSheet(ChatConfigDraft(), onEdit = { _, _, _ -> }, onApply = {}, onDismiss = {}, loadFailed = true)
    }
}

@AtlasComponentPreview
@Composable
private fun ChatReconfigureDialogPreview() = AtlasPreviewTheme {
    ChatConfigSheet(ChatConfigDraft(), onEdit = { _, _, _ -> }, onApply = {}, onDismiss = {}, loadFailed = true, confirmClear = true)
}

@AtlasComponentPreview
@Composable
private fun AssistantBenchmarkScoresPreview() = AtlasPreviewTheme {
    Column(Modifier.padding(Spacing.PageGutter), verticalArrangement = Arrangement.spacedBy(Spacing.CardGap)) {
        AssistantDataRenderer(ChatPreviewData.singleModelScores, onOpenModel = null)
        AssistantDataRenderer(ChatPreviewData.comparisonScores, onOpenModel = null)
    }
}

@AtlasCompactPreview
@Composable
private fun AssistantPriceComparisonPreview() = AtlasPreviewTheme {
    Column(Modifier.padding(Spacing.PageGutter)) {
        AssistantDataRenderer(ChatPreviewData.prices, onOpenModel = null)
    }
}
