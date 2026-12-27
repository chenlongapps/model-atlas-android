package io.github.chenlongapps.modelatlas.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.data.model.ThemeMode
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Layout
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import io.github.chenlongapps.modelatlas.ui.update.UpdateRow
import io.github.chenlongapps.modelatlas.ui.update.updateBadge

internal data class SettingsActionEntry(
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    val tag: String,
)

@Composable
internal fun SettingsScreen(
    bottomOverlayPadding: Dp,
    onShowAbout: () -> Unit,
    modifier: Modifier = Modifier,
    onShowAppearance: () -> Unit = {},
    themeMode: ThemeMode = ThemeMode.System,
    language: AppLanguage = AppLanguage.System,
    onShowLanguage: () -> Unit = {},
    navigationAutoHideEnabled: Boolean = false,
    onNavigationAutoHideChange: (Boolean) -> Unit = {},
    canEdit: Boolean = true,
    hasReadError: Boolean = false,
    onRetry: () -> Unit = {},
    update: UpdateRow? = null,
    onShowUpdate: () -> Unit = {},
    debugEntry: SettingsActionEntry? = null,
    onShowDebug: () -> Unit = {},
) {
    val layoutDirection = LocalLayoutDirection.current
    Scaffold(
        modifier = modifier.testTag("settings-screen"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().consumeWindowInsets(innerPadding).testTag("settings-content"),
            contentPadding = PaddingValues(
                start = innerPadding.calculateStartPadding(layoutDirection) + Spacing.PageGutter,
                top = innerPadding.calculateTopPadding() + Spacing.PageTop,
                end = innerPadding.calculateEndPadding(layoutDirection) + Spacing.PageGutter,
                bottom = innerPadding.calculateBottomPadding() + bottomOverlayPadding + Spacing.PageBottom,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
        ) {
            item {
                Text(
                    stringResource(R.string.nav_settings),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(horizontal = Spacing.PageHeadingInset).semantics { heading() },
                )
            }
            item {
                SettingsGroup(R.string.settings_personalization) {
                    SettingsActionRow(
                        R.string.appearance_title, R.drawable.ic_palette, onShowAppearance,
                        modifier = Modifier.testTag("settings-appearance"),
                        summary = when (themeMode) {
                            ThemeMode.Light -> R.string.appearance_light
                            ThemeMode.Dark -> R.string.appearance_dark
                            ThemeMode.System -> R.string.appearance_system_mode
                        },
                        iconTint = MaterialTheme.colorScheme.primary,
                    )
                    SettingsActionRow(
                        R.string.language_title, R.drawable.ic_language, onShowLanguage,
                        modifier = Modifier.testTag("settings-language"),
                        summary = language.label,
                    )
                    Row(
                        modifier = Modifier.settingsRow()
                            .testTag("settings-navigation-auto-hide")
                            .toggleable(
                                value = navigationAutoHideEnabled,
                                enabled = canEdit,
                                role = Role.Switch,
                                onValueChange = onNavigationAutoHideChange,
                            )
                            .heightIn(min = Dimensions.SettingsRowMinHeight)
                            .padding(horizontal = Spacing.CardPadding, vertical = Spacing.CompactCardPadding),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_bottom_navigation), null, Modifier.size(Dimensions.Icon),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
                            Text(stringResource(R.string.navigation_auto_hide_title), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.navigation_auto_hide_description),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = navigationAutoHideEnabled, onCheckedChange = null, enabled = canEdit)
                    }
                }
            }
            if (hasReadError) item {
                Column {
                    Text(stringResource(R.string.appearance_read_error), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
            }
            item {
                SettingsGroup(R.string.settings_app) {
                    if (update != null) {
                        SettingsActionRow(
                            update.title, R.drawable.ic_catalog_sync, onShowUpdate,
                            modifier = Modifier.testTag("settings-update"),
                            summary = update.summary,
                            subtitle = update.current,
                            badge = update.badge,
                        )
                    }
                    SettingsActionRow(R.string.about_title, R.drawable.ic_info, onShowAbout)
                }
            }
            if (debugEntry != null) item {
                SettingsGroup(R.string.about_developer) {
                    SettingsActionRow(
                        debugEntry.label, debugEntry.icon, onShowDebug,
                        modifier = Modifier.testTag(debugEntry.tag),
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsHeader(@StringRes title: Int, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(Layout.SubpageHeaderPadding),
        horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_back))
        }
        Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
internal fun SettingsGroup(@StringRes title: Int, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
        Text(
            stringResource(title),
            Modifier.padding(horizontal = Spacing.CardPadding).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Column(
            modifier = Modifier.clip(MaterialTheme.shapes.large),
            verticalArrangement = Arrangement.spacedBy(Spacing.ExtraSmall),
        ) {
            content()
        }
    }
}

@Composable
private fun Modifier.settingsRow() = fillMaxWidth()
    .clip(MaterialTheme.shapes.small)
    .background(MaterialTheme.colorScheme.surfaceContainerLow)

@Composable
internal fun SettingsActionRow(
    @StringRes label: Int,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @StringRes summary: Int? = null,
    subtitle: String = "",
    badge: Boolean = false,
    external: Boolean = false,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    leading: @Composable () -> Unit = {
        Icon(
            painterResource(icon), contentDescription = null,
            modifier = Modifier.size(Dimensions.Icon).updateBadge(badge), tint = iconTint,
        )
    },
) {
    Row(
        modifier = modifier.settingsRow().clickable(onClick = onClick)
            .heightIn(min = Dimensions.SettingsRowMinHeight)
            .padding(horizontal = Spacing.CardPadding, vertical = Spacing.CompactCardPadding),
        horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(Spacing.TextGap),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.padding(end = Spacing.ComponentGap)) {
                Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (summary != null) {
                Text(stringResource(summary), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(
            painterResource(if (external) R.drawable.ic_external_link else R.drawable.ic_chevron_right),
            contentDescription = null, modifier = Modifier.size(Dimensions.SmallIcon),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
