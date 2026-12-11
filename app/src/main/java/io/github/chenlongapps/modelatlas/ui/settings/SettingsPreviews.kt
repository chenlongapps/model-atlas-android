package io.github.chenlongapps.modelatlas.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.ui.preview.AtlasPreviewTheme
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenPreview

@AtlasScreenPreview
@Composable
private fun SettingsPreview() = AtlasPreviewTheme {
    SettingsScreen(bottomOverlayPadding = 96.dp, onShowDataSource = {}, navigationAutoHideEnabled = true)
}

@AtlasScreenPreview
@Composable
private fun AppearanceSettingsPreview() = AtlasPreviewTheme {
    AppearanceScreen(AppearanceUiState(isLoading = false, startupComplete = true), onBack = {})
}

@AtlasScreenPreview
@Composable
private fun LanguageSettingsPreview() = AtlasPreviewTheme {
    LanguageScreen(AppLanguage.SimplifiedChinese, onSelect = {}, onBack = {})
}

@AtlasScreenPreview
@Composable
private fun DataSourcePreview() = AtlasPreviewTheme {
    DataSourceScreen(onBack = {}, catalogCount = 42)
}
