package io.github.chenlongapps.modelatlas.ui.debug

import androidx.compose.runtime.Composable
import io.github.chenlongapps.modelatlas.ui.preview.AtlasPreviewTheme
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenPreview
import io.github.chenlongapps.modelatlas.ui.preview.ChatPreviewData

@AtlasScreenPreview
@Composable
private fun DebugToolsPreview() = AtlasPreviewTheme {
    DebugScreen(
        DebugUiState(statistics = DebugCatalogStatistics(1200, 60, 3200)),
        DebugDeviceInfo("1.0-debug", 1, "io.github.chenlongapps.modelatlas.debug", true, "Google", "Pixel", "17", 37),
        onReadStatistics = {}, onRefresh = {}, onBack = {},
    )
}

@AtlasScreenPreview
@Composable
private fun DebugComponentsPreview() = AtlasPreviewTheme {
    DebugComponentsScreen(DebugPreviewData.components, onBack = {}, onRetry = {})
}

@AtlasScreenPreview
@Composable
private fun DebugDatabasePreview() = AtlasPreviewTheme {
    DebugDatabaseScreen(
        DebugPreviewData.database,
        DatabaseActions(
            back = {}, openTable = {}, search = {}, page = {}, openRow = {}, create = {}, edit = {},
            change = { _, _ -> }, save = {}, requestDelete = {}, dismissDelete = {}, delete = {},
            dismissDiscard = {}, discard = {}, retry = {},
        ),
    )
}

private object DebugPreviewData {
    val components = DebugComponentsUiState.Loaded(mapOf(
        DebugComponentSection.MODEL_LIST to ChatPreviewData.modelList,
        DebugComponentSection.MODEL_DETAIL to ChatPreviewData.modelDetail,
        DebugComponentSection.BENCHMARK_RANKING to ChatPreviewData.ranking,
        DebugComponentSection.BENCHMARK_SCORES_SINGLE to ChatPreviewData.singleModelScores,
        DebugComponentSection.BENCHMARK_SCORES_MULTI to ChatPreviewData.comparisonScores,
        DebugComponentSection.API_PRICE_COMPARISON to ChatPreviewData.prices,
    ))
    val database = DatabaseUiState(overview = DatabaseOverview(
        version = 1,
        counts = mapOf(DatabaseTable.MODELS to 1200L, DatabaseTable.OFFERINGS to 3200L),
        databaseBytes = 2_097_152,
        walBytes = 32_768,
        shmBytes = 0,
    ))
}
