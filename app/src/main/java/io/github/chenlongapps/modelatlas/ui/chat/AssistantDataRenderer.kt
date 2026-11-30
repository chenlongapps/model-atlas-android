package io.github.chenlongapps.modelatlas.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.tools.ApiPriceRow
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkIdentity
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkResultRow
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkScale
import io.github.chenlongapps.modelatlas.ui.benchmark.benchmarkChartRange
import io.github.chenlongapps.modelatlas.ui.model.ModelIdentity
import io.github.chenlongapps.modelatlas.ui.model.ModelModalities
import io.github.chenlongapps.modelatlas.ui.modeldetail.OverviewDates
import io.github.chenlongapps.modelatlas.ui.modeldetail.OverviewMetrics
import io.github.chenlongapps.modelatlas.ui.modeldetail.formatBenchmarkScore
import io.github.chenlongapps.modelatlas.ui.modellist.ModelCard
import io.github.chenlongapps.modelatlas.ui.modellist.formatUsdPerMillionTokens

@Composable
internal fun AssistantDataRenderer(component: AssistantDataComponent, onOpenModel: ((String) -> Unit)?) {
    Box(Modifier.fillMaxWidth().testTag("chat-data:${component.type.wireName}")) {
        when (component) {
            is AssistantDataComponent.ModelList -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                component.models.forEach { model ->
                    ModelCard(model, onOpenDetail = onOpenModel?.let { open -> { open(model.id) } }, showCatalogExtras = false)
                }
            }
            is AssistantDataComponent.ModelDetail -> AssistantModelDetail(component, onOpenModel)
            is AssistantDataComponent.BenchmarkRanking -> AssistantRanking(component.board)
            is AssistantDataComponent.BenchmarkScores -> AssistantScoreTable(component.rows)
            is AssistantDataComponent.ApiPriceComparison -> AssistantPriceTable(component.rows)
        }
    }
}

@Composable
private fun AssistantModelDetail(model: AssistantDataComponent.ModelDetail, onOpenModel: ((String) -> Unit)?) {
    val modifier = Modifier.fillMaxWidth().testTag("model:${model.id}")
    val content: @Composable () -> Unit = {
        val metadata = model.metadata
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ModelIdentity(model.name, model.id.substringBefore('/', "").takeIf(String::isNotBlank),
                metadata.openWeights, model.license)
            OverviewMetrics(metadata, model.parameters)
            OverviewDates(metadata)
            ModelModalities(metadata.inputModalities, metadata.outputModalities, showText = true)
        }
    }
    if (onOpenModel == null) {
        Surface(modifier, shape = MaterialTheme.shapes.large, content = content)
    } else {
        val label = stringResource(R.string.detail_open)
        Surface(
            onClick = { onOpenModel(model.id) },
            modifier = modifier.semantics { role = Role.Button; onClick(label = label, action = null) },
            shape = MaterialTheme.shapes.large,
            content = content,
        )
    }
}

@Composable
private fun AssistantRanking(board: BenchmarkBoard) {
    val range = remember(board) {
        benchmarkChartRange(board.rankings.mapNotNull { it.score }, board.minScore, board.maxScore)
    }
    DataSurface {
        BenchmarkIdentity(board, sharedElementsEnabled = false)
        TableCaption(stringResource(R.string.benchmark_ranking_notice))
        board.rankings.forEach { BenchmarkResultRow(it, board.unit, range) }
        BenchmarkScale(range, board.unit)
    }
}

@Composable
private fun AssistantScoreTable(rows: List<BenchmarkScoreRow>) {
    val missing = stringResource(R.string.no_data)
    val headers = listOf(
        stringResource(R.string.chat_data_model),
        stringResource(R.string.benchmark_page_title),
        stringResource(R.string.detail_benchmark_score),
        stringResource(R.string.chat_data_run_conditions),
    )
    DataSurface {
        DataHeading(stringResource(R.string.chat_data_scores))
        if (rows.any { it.benchmark.sourceType == "test" }) TableCaption(stringResource(R.string.detail_benchmark_test_notice))
        DataTable(headers, rows.map { (_, name, benchmark) ->
            val score = formatBenchmarkScore(benchmark)
            val conditions = listOfNotNull(
                benchmark.version?.takeIf(String::isNotBlank)?.let { stringResource(R.string.benchmark_version, it) },
                benchmark.reasoningEffort?.takeIf(String::isNotBlank)?.let { stringResource(R.string.benchmark_condition_effort, it) },
                benchmark.variant?.takeIf(String::isNotBlank),
                benchmark.toolsEnabled?.let {
                    stringResource(if (it) R.string.detail_benchmark_tools_enabled else R.string.detail_benchmark_tools_disabled)
                },
                benchmark.dataset?.takeIf(String::isNotBlank),
                benchmark.harness?.takeIf(String::isNotBlank),
                if (benchmark.sourceType == "test") stringResource(R.string.chat_data_test_score) else null,
            )
            listOf(
                name,
                listOfNotNull(benchmark.name, benchmark.metric?.takeIf(String::isNotBlank)).joinToString("\n"),
                if (score == null) missing else listOfNotNull(score, benchmark.unit?.takeIf(String::isNotBlank)).joinToString(" "),
                conditions.joinToString("\n").ifEmpty { missing },
            )
        })
    }
}

@Composable
private fun AssistantPriceTable(rows: List<ApiPriceRow>) {
    val missing = stringResource(R.string.no_data)
    val headers = listOf(
        stringResource(R.string.chat_data_model),
        stringResource(R.string.detail_offering_provider),
        stringResource(R.string.model_list_input_label),
        stringResource(R.string.model_list_output_label),
    )
    DataSurface {
        DataHeading(stringResource(R.string.chat_data_base_prices))
        TableCaption(stringResource(R.string.model_list_price_unit))
        DataTable(headers, rows.map { row ->
            listOf(
                row.modelName,
                "${row.providerName}\n${row.offeringId}",
                row.basePrice?.input?.let { formatUsdPerMillionTokens(it) } ?: missing,
                row.basePrice?.output?.let { formatUsdPerMillionTokens(it) } ?: missing,
            )
        })
    }
}

@Composable
private fun DataSurface(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun DataHeading(title: String) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun TableCaption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Four columns when readable; otherwise each row retains its labels and wraps vertically. */
@Composable
private fun DataTable(headers: List<String>, rows: List<List<String>>) {
    val minimumColumn = 100.dp * LocalDensity.current.fontScale
    val typography = MaterialTheme.typography
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val inline = maxWidth >= minimumColumn * headers.size
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (inline) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    headers.forEach {
                        Text(it, Modifier.weight(1f), style = typography.labelMedium, color = muted)
                    }
                }
            }
            rows.forEachIndexed { index, cells ->
                if (inline || index > 0) HorizontalDivider()
                if (inline) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        cells.forEachIndexed { column, value ->
                            Text(value, Modifier.weight(1f).clearAndSetSemantics {
                                contentDescription = "${headers[column]}：$value"
                            }, style = typography.bodyMedium)
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(cells.first(), style = typography.titleSmall)
                        for (column in 1 until headers.size) {
                            Column {
                                Text(headers[column], style = typography.labelMedium, color = muted)
                                Text(cells[column], style = typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}
