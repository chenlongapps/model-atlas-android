package io.github.chenlongapps.modelatlas.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.update.UpdateRow
import io.github.chenlongapps.modelatlas.ui.preview.AtlasPreviewTheme
import io.github.chenlongapps.modelatlas.ui.preview.AtlasScreenPreview

@AtlasScreenPreview
@Composable
private fun SettingsPreview() = AtlasPreviewTheme {
    SettingsScreen(
        bottomOverlayPadding = 96.dp, onShowAbout = {}, navigationAutoHideEnabled = true,
        language = AppLanguage.SimplifiedChinese,
        update = UpdateRow(R.string.update_title, R.string.update_available, "1.2.0 (12)", badge = true),
    )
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
private fun AboutPreview() = AtlasPreviewTheme {
    AboutScreen("0.1.3 (4)", onBack = {}, onShowDataSource = {}, onOpen = {})
}

@AtlasScreenPreview
@Composable
private fun DataSourcePreview() = AtlasPreviewTheme {
    DataSourceScreen(onBack = {}, catalogCount = 42)
}
