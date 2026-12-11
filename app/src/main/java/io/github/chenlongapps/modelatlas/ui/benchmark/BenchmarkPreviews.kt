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
