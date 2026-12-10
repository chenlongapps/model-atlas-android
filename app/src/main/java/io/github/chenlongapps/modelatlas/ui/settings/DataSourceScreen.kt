package io.github.chenlongapps.modelatlas.ui.settings

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.modellist.ModelListViewModel
import io.github.chenlongapps.modelatlas.ui.theme.Layout
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

@Composable
internal fun DataSourceRoute(viewModel: ModelListViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val catalogCount = state.takeUnless { it.isLoading || it.error != null }?.models?.size
    DataSourceScreen(onBack, catalogCount = catalogCount)
}

@Composable
internal fun DataSourceScreen(onBack: () -> Unit, modifier: Modifier = Modifier, catalogCount: Int? = null) {
    val resources = LocalResources.current
    val license = remember(resources) {
        resources.openRawResource(R.raw.models_dev_license).bufferedReader().use { it.readText() }
    }
    Scaffold(
        modifier = modifier.testTag("data-source-screen"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(Layout.SubpageHeaderPadding),
                horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        contentDescription = stringResource(R.string.navigate_back),
                    )
                }
                Text(
                    stringResource(R.string.data_source_action),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("data-source-content"),
                contentPadding = Layout.SubpageContentPadding,
                verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
            ) {
                item(key = "display-guide") {
                    DataSourceSection(
                        title = stringResource(R.string.data_display_guide),
                        paragraphs = listOfNotNull(
                            catalogCount?.let { pluralStringResource(R.plurals.model_list_count, it, it) },
                            stringResource(R.string.model_list_order),
                            stringResource(R.string.model_list_price_notice),
                            stringResource(R.string.benchmark_overview_notice),
                            stringResource(R.string.compare_subtitle),
                        ),
                    )
                }
                item(key = "source") {
                    DataSourceSection(
                        title = stringResource(R.string.data_source_notice_title),
                        text = stringResource(R.string.model_list_source_notice),
                    )
                }
                item(key = "license") {
                    DataSourceSection(
                        title = stringResource(R.string.data_source_license_title),
                        text = license,
                        bodyStyle = MaterialTheme.typography.bodySmall,
                    )
                }
                item(key = "benchmark-source-notice") {
                    DataSourceSection(
                        title = stringResource(R.string.benchmark_data_source_title),
                        text = stringResource(R.string.benchmark_data_source_notice),
                    )
                }
            }
        }
    }
}

@Composable
private fun DataSourceSection(
    title: String,
    text: String,
    bodyStyle: TextStyle = MaterialTheme.typography.bodyMedium,
) = DataSourceSection(title, listOf(text), bodyStyle)

@Composable
private fun DataSourceSection(
    title: String,
    paragraphs: List<String>,
    bodyStyle: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(Spacing.RoomyCardPadding),
            verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
        ) {
            Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            paragraphs.forEach {
                Text(it, style = bodyStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Preview(name = "Data source · Light", showBackground = true)
@Preview(name = "Data source · Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Data source · Large font", showBackground = true, widthDp = 320, fontScale = 2f)
@Composable
private fun DataSourceScreenPreview() {
    ModelAtlasTheme(dynamicColor = false) { DataSourceScreen(onBack = {}, catalogCount = 42) }
}
