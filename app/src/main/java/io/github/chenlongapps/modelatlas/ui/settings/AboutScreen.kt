package io.github.chenlongapps.modelatlas.ui.settings

import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Layout
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun AboutRoute(state: LazyListState, onBack: () -> Unit, onShowDataSource: () -> Unit) {
    val context = LocalContext.current
    val handler = LocalUriHandler.current
    val version by produceState("", context) {
        value = withContext(Dispatchers.IO) {
            val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            "${info.versionName} (${info.longVersionCode})"
        }
    }
    AboutScreen(version, onBack, onShowDataSource, state = state, onOpen = { url ->
        try {
            handler.openUri(url)
        } catch (e: RuntimeException) {
            if (e !is ActivityNotFoundException && e !is IllegalArgumentException && e !is SecurityException) throw e
            Toast.makeText(context, R.string.detail_link_failed, Toast.LENGTH_SHORT).show()
        }
    })
}

@Composable
internal fun AboutScreen(
    version: String,
    onBack: () -> Unit,
    onShowDataSource: () -> Unit,
    onOpen: (String) -> Unit,
    state: LazyListState = rememberLazyListState(),
) {
    val owner = stringResource(R.string.about_owner)
    val project = "$owner/model-atlas-android"
    val repo = "https://github.com/$project"
    val colors = MaterialTheme.colorScheme
    Scaffold(
        containerColor = colors.surfaceContainerLowest,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SettingsHeader(R.string.about_title, onBack)
            LazyColumn(
                Modifier.fillMaxSize().testTag("about-content"),
                state = state,
                contentPadding = Layout.SubpageContentPadding,
                verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
            ) {
                item { AppCard(version) }
                item {
                    SettingsGroup(R.string.about_developer) {
                        SettingsActionRow(R.string.about_owner, R.drawable.about_owner, { onOpen("https://github.com/$owner") }, external = true) {
                            Image(painterResource(R.drawable.about_owner), null, Modifier.size(Dimensions.StatusIcon).clip(CircleShape))
                        }
                    }
                }
                item {
                    SettingsGroup(R.string.about_project) {
                        SettingsActionRow(R.string.about_github, R.drawable.ic_github, { onOpen(repo) }, subtitle = project, external = true) {
                            Icon(
                                painterResource(R.drawable.ic_github), null, Modifier.size(Dimensions.Icon),
                                tint = if (colors.surfaceContainerLow.luminance() > 0.18f) Color.Black else Color.White,
                            )
                        }
                        SettingsActionRow(
                            R.string.about_feedback, R.drawable.ic_chat, { onOpen("$repo/issues") },
                            subtitle = stringResource(R.string.about_feedback_summary), external = true,
                        )
                        SettingsActionRow(
                            R.string.about_releases, R.drawable.ic_history, { onOpen("$repo/releases") },
                            subtitle = stringResource(R.string.about_releases_summary), external = true,
                        )
                    }
                }
                item {
                    SettingsGroup(R.string.about_licenses) {
                        SettingsActionRow(R.string.data_source_action, R.drawable.ic_document, onShowDataSource)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppCard(version: String) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.primaryContainer) {
        Column(Modifier.padding(Spacing.RoomyCardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.about_logo), null, Modifier.size(72.dp).clip(MaterialTheme.shapes.large))
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.about_description), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (version.isNotEmpty()) AboutTag(version, colors.primary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
                verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
            ) {
                for (name in listOf("Kotlin", "Jetpack Compose", "Material 3")) AboutTag(name, colors.tertiaryContainer)
            }
        }
    }
}

@Composable
private fun AboutTag(label: String, background: Color) {
    Surface(shape = CircleShape, color = background) {
        Text(label, Modifier.padding(horizontal = Spacing.Medium, vertical = Spacing.ExtraSmall), style = MaterialTheme.typography.labelLarge)
    }
}
