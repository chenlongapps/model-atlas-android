package io.github.chenlongapps.modelatlas.ui.debug

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.tools.AssistantComponentType
import io.github.chenlongapps.modelatlas.ui.chat.AssistantDataRenderer
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme

/** Debug 专用组件画廊：只渲染固定示例数据，便于查看和调整原生组件外观。 */
@Composable
internal fun DebugComponentsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    samples: List<DebugComponentSample> = debugComponentSamples,
) {
    Scaffold(
        modifier = modifier.testTag("debug-components-screen"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "notice") {
                    Text(
                        stringResource(R.string.debug_components_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(samples, key = { it.id }) { sample ->
                    ComponentSample(sample)
                }
            }
        }
    }
}

@Composable
private fun ComponentSample(sample: DebugComponentSample) {
    val component = sample.component
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("debug-component-${sample.id}"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(when (sample.id) {
                            "benchmark_scores_single" -> R.string.debug_components_benchmark_scores_single
                            "benchmark_scores_multi" -> R.string.debug_components_benchmark_scores_multi
                            else -> component.type.labelResource()
                        }),
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        component.type.wireName,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    stringResource(R.string.debug_components_source, component.type.sourceTool()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AssistantDataRenderer(component, onOpenModel = null)
        }
    }
}

private fun AssistantComponentType.labelResource(): Int = when (this) {
    AssistantComponentType.MODEL_LIST -> R.string.debug_components_model_list
    AssistantComponentType.MODEL_DETAIL -> R.string.debug_components_model_detail
    AssistantComponentType.BENCHMARK_RANKING -> R.string.debug_components_benchmark_ranking
    AssistantComponentType.BENCHMARK_SCORES -> R.string.debug_components_benchmark_scores
    AssistantComponentType.API_PRICE_COMPARISON -> R.string.debug_components_api_price_comparison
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
        DebugComponentsScreen(onBack = {})
    }
}
