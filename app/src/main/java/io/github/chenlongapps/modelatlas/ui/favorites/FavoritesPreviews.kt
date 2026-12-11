package io.github.chenlongapps.modelatlas.ui.favorites

import androidx.compose.runtime.Composable
import io.github.chenlongapps.modelatlas.ui.preview.AtlasPreviewTheme
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenStatePreview
import io.github.chenlongapps.modelatlas.ui.preview.ModelPreviewData

@AtlasScreenPreview
@Composable
private fun FavoritesPreview() = AtlasPreviewTheme {
    FavoritesScreen(FavoritesUiState(isLoading = false, favorites = ModelPreviewData.favorites), onModelClick = {})
}

@AtlasScreenStatePreview
@Composable
private fun FavoritesEmptyPreview() = AtlasPreviewTheme {
    FavoritesScreen(FavoritesUiState(isLoading = false), onModelClick = {})
}
