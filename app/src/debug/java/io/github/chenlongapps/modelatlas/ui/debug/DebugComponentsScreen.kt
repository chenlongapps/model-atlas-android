package io.github.chenlongapps.modelatlas.ui.debug

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.tools.AssistantComponentType
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ui.chat.AssistantDataRenderer
import io.github.chenlongapps.modelatlas.ui.theme.Layout
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

@Composable
internal fun DebugComponentsScreen(
    state: DebugComponentsUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.testTag("debug-components-screen"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)) {
            Row(
                Modifier.fillMaxWidth().padding(Layout.SubpageHeaderPadding),
                horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_back))
                }
                Text(
                    stringResource(R.string.debug_components_title),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("debug-components-content"),
                contentPadding = Layout.SubpageContentPadding,
                verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
            ) {
                when (state) {
                    DebugComponentsUiState.Loading -> item {
                        CircularProgressIndicator()
                    }
                    DebugComponentsUiState.ReadFailed -> item {
                        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                            Text(stringResource(R.string.debug_components_read_failed))
                            TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                        }
                    }
                    is DebugComponentsUiState.Loaded -> {
                        items(DebugComponentSection.entries, key = { it.id }) { section ->
                            ComponentSample(section, state.samples[section])
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComponentSample(section: DebugComponentSection, component: AssistantDataComponent?) {
    val type = section.type
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("debug-component-${section.id}"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(Spacing.CardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
                    verticalArrangement = Arrangement.spacedBy(Spacing.TextGap),
                ) {
                    Text(
                        stringResource(section.labelResource()),
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        type.wireName,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    stringResource(R.string.debug_components_tool, type.sourceTool()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (component == null) {
                Text(
                    stringResource(R.string.debug_components_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                AssistantDataRenderer(component, onOpenModel = null)
            }
        }
    }
}

private fun DebugComponentSection.labelResource(): Int = when (this) {
    DebugComponentSection.MODEL_LIST -> R.string.debug_components_model_list
    DebugComponentSection.MODEL_DETAIL -> R.string.debug_components_model_detail
    DebugComponentSection.BENCHMARK_RANKING -> R.string.debug_components_benchmark_ranking
    DebugComponentSection.BENCHMARK_SCORES_SINGLE -> R.string.debug_components_benchmark_scores_single
    DebugComponentSection.BENCHMARK_SCORES_MULTI -> R.string.debug_components_benchmark_scores_multi
    DebugComponentSection.API_PRICE_COMPARISON -> R.string.debug_components_api_price_comparison
}

private fun AssistantComponentType.sourceTool(): String = when (this) {
    AssistantComponentType.MODEL_LIST -> "search_models"
    AssistantComponentType.MODEL_DETAIL -> "get_model_detail"
    AssistantComponentType.BENCHMARK_RANKING -> "get_benchmark_ranking"
    AssistantComponentType.BENCHMARK_SCORES -> "get_model_benchmarks"
    AssistantComponentType.API_PRICE_COMPARISON -> "get_model_prices"
}

@Preview(name = "Native components · Light", showBackground = true)
@Preview(name = "Native components · Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Native components · Large font", showBackground = true, widthDp = 320, fontScale = 2f)
@Composable
private fun DebugComponentsScreenPreview() {
    ModelAtlasTheme(dynamicColor = false) {
        DebugComponentsScreen(DebugComponentsUiState.Loaded(emptyMap()), onBack = {}, onRetry = {})
    }
}
