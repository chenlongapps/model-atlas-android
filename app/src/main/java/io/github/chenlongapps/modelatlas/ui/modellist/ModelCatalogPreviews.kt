package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.chenlongapps.modelatlas.ui.favorites.FavoritesUiState
import io.github.chenlongapps.modelatlas.ui.preview.AtlasCompactPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasComponentPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasPreviewTheme
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenStatePreview
import io.github.chenlongapps.modelatlas.ui.preview.ModelPreviewData
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

@AtlasScreenPreview
@Composable
private fun ModelCatalogPreview() = AtlasPreviewTheme {
    ModelListScreen(ModelListUiState(models = ModelPreviewData.catalog, isLoading = false))
}

@AtlasScreenStatePreview
@Composable
private fun ModelCatalogInitialSnapshotPreview() = AtlasPreviewTheme {
    ModelListScreen(ModelListUiState())
}

@AtlasScreenStatePreview
@Composable
private fun ModelCatalogLoadingPreview() = AtlasPreviewTheme {
    ModelListScreen(ModelListUiState(showSkeleton = true))
}

@AtlasScreenStatePreview
@Composable
private fun ModelCatalogSyncingPreview() = AtlasPreviewTheme {
    ModelListScreen(ModelListUiState(ModelPreviewData.catalog, isLoading = false, refreshMode = RefreshMode.AUTOMATIC))
}

@AtlasScreenStatePreview
@Composable
private fun ModelCatalogUpdatedPreview() = AtlasPreviewTheme {
    ModelListScreen(ModelListUiState(ModelPreviewData.catalog, isLoading = false, automaticUpdate = true))
}

@AtlasScreenStatePreview
@Composable
private fun ModelCatalogEmptyPreview() = AtlasPreviewTheme {
    ModelListScreen(ModelListUiState(isLoading = false))
}

@AtlasScreenStatePreview
@Composable
private fun ModelCatalogNoMatchesPreview() = AtlasPreviewTheme {
    ModelListScreen(
        ModelListUiState(models = ModelPreviewData.catalog, isLoading = false, query = ModelListQuery(search = "unmatched")),
    )
}

@AtlasScreenStatePreview
@Composable
private fun ModelCatalogErrorPreview() = AtlasPreviewTheme {
    ModelListScreen(ModelListUiState(isLoading = false, error = ModelListError.NETWORK))
}

@AtlasScreenStatePreview
@Composable
private fun ModelCatalogDatabaseErrorPreview() = AtlasPreviewTheme {
    ModelListScreen(
        ModelListUiState(isLoading = false, error = ModelListError.STORAGE, hasDatabaseError = true),
        favoritesState = FavoritesUiState(isLoading = false, hasError = true, hasDatabaseError = true),
    )
}

@AtlasComponentPreview
@AtlasCompactPreview
@Composable
private fun ModelCardPreview() = AtlasPreviewTheme {
    ModelCard(ModelPreviewData.summary, modifier = Modifier.padding(Spacing.PageGutter))
}

@AtlasCompactPreview
@Composable
private fun ModelCatalogActiveFiltersPreview() = AtlasPreviewTheme {
    Box(Modifier.padding(Spacing.PageGutter)) {
        ModelCatalogControls(filterPreviewQuery, ModelPreviewData.catalog, onQueryChange = {}, onShowFilters = {})
    }
}

@AtlasComponentPreview
@Composable
private fun CatalogUpdatedNoticePreview() = AtlasPreviewTheme {
    CatalogStatusNotice(CatalogNotice(message = ModelListMessage.UPDATED), onRefresh = {}, onDismiss = {})
}

@AtlasCompactPreview
@Composable
private fun CatalogRefreshFailedNoticePreview() = AtlasPreviewTheme {
    CatalogStatusNotice(CatalogNotice(refreshError = ModelListError.NETWORK), onRefresh = {}, onDismiss = {})
}

internal val filterPreviewQuery = ModelListQuery(
    search = "Atlas",
    labs = setOf("deepseek"),
    weights = WeightFilter.OPEN,
    inputModalities = setOf("image"),
)
