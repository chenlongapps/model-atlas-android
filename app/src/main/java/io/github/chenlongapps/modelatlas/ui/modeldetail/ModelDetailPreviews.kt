package io.github.chenlongapps.modelatlas.ui.modeldetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.chenlongapps.modelatlas.ui.favorites.FavoriteActionState
import io.github.chenlongapps.modelatlas.ui.preview.AtlasCompactPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasComponentPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasPreviewTheme
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenStatePreview
import io.github.chenlongapps.modelatlas.ui.preview.BenchmarkPreviewData
import io.github.chenlongapps.modelatlas.ui.preview.ModelPreviewData
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

@AtlasScreenPreview
@Composable
private fun ModelDetailPreview() = AtlasPreviewTheme {
    ModelDetailScreen(
        ModelDetailUiState(ModelPreviewData.detail.id, ModelDetailStatus.CONTENT, ModelPreviewData.detail),
        onBack = {},
        favoriteState = FavoriteActionState(isLoaded = true),
    )
}

@AtlasScreenStatePreview
@Composable
private fun ModelDetailUnavailablePreview() = AtlasPreviewTheme {
    ModelDetailScreen(ModelDetailUiState(ModelPreviewData.detail.id, ModelDetailStatus.NOT_FOUND), onBack = {})
}

@AtlasCompactPreview
@Composable
private fun ModelDetailHeaderPreview() = AtlasPreviewTheme {
    ModelDetailHeader(ModelPreviewData.detail, collapseProgress = { 0f }, onNameBoundsChanged = {})
}

@AtlasComponentPreview
@AtlasCompactPreview
@Composable
private fun ModelServiceCardPreview() = AtlasPreviewTheme {
    val provider = ModelPreviewData.provider
    ModelServiceCard(ModelPreviewData.offering, provider.id, provider.name)
}

@AtlasComponentPreview
@Composable
private fun ModelBenchmarkCardsPreview() = AtlasPreviewTheme {
    Column(Modifier.padding(Spacing.PageGutter), verticalArrangement = Arrangement.spacedBy(Spacing.CardGap)) {
        ModelBenchmarkCard(BenchmarkPreviewData.score)
        ModelBenchmarkCard(BenchmarkPreviewData.textScore)
    }
}
