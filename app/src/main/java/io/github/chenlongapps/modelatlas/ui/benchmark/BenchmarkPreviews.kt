package io.github.chenlongapps.modelatlas.ui.benchmark

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.chenlongapps.modelatlas.ui.preview.AtlasCompactPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasPreviewTheme
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenStatePreview
import io.github.chenlongapps.modelatlas.ui.preview.BenchmarkPreviewData
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

@AtlasScreenPreview
@Composable
private fun BenchmarkOverviewPreview() = AtlasPreviewTheme {
    BenchmarkScreen(BenchmarkUiState(isLoading = false, boards = listOf(BenchmarkPreviewData.board)), onOpen = {})
}

@AtlasScreenStatePreview
@Composable
private fun BenchmarkOverviewErrorPreview() = AtlasPreviewTheme {
    BenchmarkScreen(BenchmarkUiState(isLoading = false, hasError = true), onOpen = {})
}

@AtlasCompactPreview
@Composable
private fun BenchmarkCardPreview() = AtlasPreviewTheme {
    BenchmarkCard(BenchmarkPreviewData.leaderboard, onClick = {}, modifier = Modifier.padding(Spacing.PageGutter), showVersion = true)
}

@AtlasScreenPreview
@Composable
private fun BenchmarkLeaderboardPreview() = AtlasPreviewTheme {
    val board = BenchmarkPreviewData.leaderboard
    BenchmarkLeaderboardScreen(BenchmarkUiState(isLoading = false, boards = listOf(board)), board.id, onBack = {})
}

@AtlasScreenPreview
@Composable
private fun BenchmarkResultSheetPreview() = AtlasPreviewTheme {
    val board = BenchmarkPreviewData.configurations
    BenchmarkResultSheet(board, board.rankings[1], onDismiss = {}, onOpenModel = {})
}

@AtlasCompactPreview
@Composable
private fun BenchmarkConfigurationsCompactPreview() = AtlasPreviewTheme {
    val board = BenchmarkPreviewData.configurations
    BenchmarkConfigurations(board, board.rankings[1], onOpenModel = {})
}

@AtlasScreenStatePreview
@Composable
private fun BenchmarkSingleResultPreview() = AtlasPreviewTheme {
    val board = BenchmarkPreviewData.configurations
    BenchmarkResultSheet(board, board.rankings.first(), onDismiss = {}, onOpenModel = {})
}

@AtlasScreenStatePreview
@Composable
private fun BenchmarkResultsWithoutCostPreview() = AtlasPreviewTheme {
    val board = BenchmarkPreviewData.configurations
    val entry = board.rankings[1].copy(cost = null)
    val others = board.otherResults.getValue(entry.modelId).map { configuration ->
        configuration.copy(cost = null,
            score = if (configuration.reasoningEffort == "xhigh") null else configuration.score,
            scoreText = if (configuration.reasoningEffort == "xhigh") "899 ± 18" else null)
    }
    BenchmarkResultSheet(board.copy(otherResults = mapOf(entry.modelId to others)), entry, {}, {})
}
