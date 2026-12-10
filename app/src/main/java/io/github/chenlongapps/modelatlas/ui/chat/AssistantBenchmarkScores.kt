package io.github.chenlongapps.modelatlas.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkChartRange
import io.github.chenlongapps.modelatlas.ui.modeldetail.formatBenchmarkScore
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import kotlin.math.abs

@Composable
internal fun AssistantBenchmarkScores(rows: List<BenchmarkScoreRow>, interactive: Boolean) {
    val models = remember(rows) { rows.distinctBy { it.modelId } }
    AssistantDataPanel(R.string.chat_data_scores) {
        val model = models.singleOrNull()
        if (model != null) {
            AssistantDataIdentity(model.modelId, model.modelName)
            SingleModelScores(rows, interactive)
        } else if (models.isNotEmpty()) {
            MultiModelScores(rows, models)
        }
    }
}

@Composable
private fun SingleModelScores(rows: List<BenchmarkScoreRow>, interactive: Boolean) {
    Column {
        rows.forEachIndexed { index, row ->
            key(index) {
                val benchmark = row.benchmark
                val details = singleModelConditions(benchmark)
                val detailContent: (@Composable () -> Unit)? = if (details.isEmpty()) null else {
                    {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
                            details.forEach { AssistantDataCaption(it) }
                        }
                    }
                }
                AssistantDataDivider()
                AssistantDataRow(
                    modifier = Modifier.testTag("assistant-score-row:$index"),
                    interactive = interactive,
                    expandLabel = R.string.chat_data_expand_conditions,
                    collapseLabel = R.string.chat_data_collapse_conditions,
                    details = detailContent,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
                        ScoreLine(benchmark.name, benchmark.displayScore())
                        if (benchmark.sourceType == "test") {
                            AssistantDataCaption(stringResource(R.string.chat_data_test_score))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun singleModelConditions(benchmark: ModelBenchmark): List<String> {
    val fields = listOf(
        BenchmarkCondition.Version to benchmark.version,
        BenchmarkCondition.Metric to benchmark.metric,
        BenchmarkCondition.Effort to benchmark.reasoningEffort,
        BenchmarkCondition.Dataset to benchmark.dataset,
        BenchmarkCondition.Harness to benchmark.harness,
        BenchmarkCondition.Variant to benchmark.variant,
        BenchmarkCondition.Tools to benchmark.toolsEnabled?.toString(),
    )
    val details = mutableListOf<String>()
    for ((condition, value) in fields) {
        if (!value.isNullOrBlank()) details += condition.label(value)
    }
    return details
}

@Composable
private fun MultiModelScores(rows: List<BenchmarkScoreRow>, models: List<BenchmarkScoreRow>) {
    val groups = remember(rows) { assistantBenchmarkGroups(rows) }
    val scheme = MaterialTheme.colorScheme
    val palette = listOf(
        scheme.primary, scheme.tertiary, scheme.secondary, scheme.error, scheme.onPrimaryContainer,
        scheme.onTertiaryContainer, scheme.onSecondaryContainer, scheme.onErrorContainer, scheme.outline, scheme.onSurface,
    )
    val colors = models.mapIndexed { index, model -> model.modelId to palette[index % palette.size] }.toMap()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        models.forEach { model ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.TextGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).background(colors.getValue(model.modelId), CircleShape))
                AssistantDataIdentity(model.modelId, model.modelName)
            }
        }
    }
    groups.forEach { group ->
        AssistantDataDivider()
        Text(group.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        val sharedFields = listOf(BenchmarkCondition.Version, BenchmarkCondition.Metric)
            .filterNot { it in group.differingConditions }
            .filter { group.runs.first().conditions[it] != null }
        BenchmarkConditionLabels(sharedFields, group.runs.first().conditions)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
            group.runs.forEachIndexed { index, run ->
                if (index > 0) AssistantDataDivider()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val differing = group.differingConditions.filterNot {
                        it == BenchmarkCondition.SourceType && run.conditions[it] == "test"
                    }
                    BenchmarkConditionLabels(differing, run.conditions)
                    if (run.conditions[BenchmarkCondition.SourceType] == "test") {
                        AssistantDataCaption(stringResource(R.string.chat_data_test_score))
                    }
                    if (!run.confirmed) AssistantDataCaption(stringResource(R.string.chat_data_conditions_unconfirmed))
                    RunScores(run, colors)
                }
            }
        }
    }
}

@Composable
private fun BenchmarkConditionLabels(
    fields: List<BenchmarkCondition>,
    values: Map<BenchmarkCondition, String?>,
) {
    if (fields.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
        verticalArrangement = Arrangement.spacedBy(Spacing.TextGap),
    ) {
        fields.forEach { AssistantDataCaption(it.label(values[it])) }
    }
}

@Composable
private fun RunScores(run: AssistantBenchmarkRun, colors: Map<String, Color>) {
    val range = run.range
    if (range == null) {
        run.rows.forEach { ScoreLine(it.modelName, it.benchmark.displayScore()) }
        return
    }
    val chartRows = remember(run.rows) { run.rows.filter { it.benchmark.numericScore() != null } }
    val typography = MaterialTheme.typography
    val measurer = rememberTextMeasurer()
    val nameWidth = remember(chartRows, typography, measurer) {
        chartRows.maxOf { measurer.assistantDataTextWidth(it.modelName, typography.bodyMedium) }
    }
    val scoreWidth = remember(chartRows, typography, measurer) {
        chartRows.maxOf { measurer.assistantDataTextWidth(it.benchmark.displayScore(), typography.labelLarge) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val minTrack = 52.dp
        val showNameInline = with(density) {
            nameWidth + scoreWidth + minTrack.roundToPx() + 2 * Spacing.ComponentGap.roundToPx() <= constraints.maxWidth
        }
        val showScoreInline = with(density) {
            scoreWidth + minTrack.roundToPx() + Spacing.ComponentGap.roundToPx() <= constraints.maxWidth
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            run.rows.forEach { row ->
                val score = row.benchmark.numericScore()
                if (score == null) {
                    ScoreLine(row.modelName, row.benchmark.displayScore())
                } else {
                    val display = row.benchmark.displayScore()
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
                        if (!showNameInline) Text(row.modelName, style = typography.bodyMedium)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (showNameInline) {
                                Text(row.modelName, Modifier.width(with(density) { nameWidth.toDp() }), style = typography.bodyMedium)
                            }
                            ScoreBar(score, range, colors.getValue(row.modelId),
                                Modifier.weight(1f).testTag("assistant-score-bar:${row.modelId}"))
                            if (showScoreInline) {
                                ScoreValue(display, Modifier.width(with(density) { scoreWidth.toDp() }))
                            }
                        }
                        if (!showScoreInline) ScoreValue(display, Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreLine(label: String, score: String) {
    val typography = MaterialTheme.typography
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val inline = remember(label, score, typography, measurer, constraints.maxWidth, density) {
            measurer.assistantDataTextWidth(label, typography.bodyMedium) +
                measurer.assistantDataTextWidth(score, typography.labelLarge) +
                with(density) { Spacing.ComponentGap.roundToPx() } <= constraints.maxWidth
        }
        if (inline) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, Modifier.weight(1f), style = typography.bodyMedium)
                ScoreValue(score)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
                Text(label, style = typography.bodyMedium)
                ScoreValue(score, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ScoreValue(score: String, modifier: Modifier = Modifier) {
    val missing = stringResource(R.string.chat_data_missing)
    Text(
        score,
        if (score == NoAssistantData) modifier.clearAndSetSemantics { text = AnnotatedString(missing) } else modifier,
        style = MaterialTheme.typography.labelLarge,
        textAlign = assistantDataEndAlignment(),
    )
}

@Composable
private fun ScoreBar(score: Double, range: BenchmarkChartRange, color: Color, modifier: Modifier) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val baseline = range.fraction(0.0)
    val end = range.fraction(score)
    Canvas(modifier.height(6.dp)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        val width = abs(end - baseline) * size.width
        if (width > 0f) {
            val start = if (layoutDirection == LayoutDirection.Ltr) minOf(baseline, end) else 1f - maxOf(baseline, end)
            drawRoundRect(
                color, topLeft = Offset(start * size.width, 0f), size = Size(width, size.height),
                cornerRadius = CornerRadius(minOf(radius.x, width / 2), radius.y),
            )
        }
    }
}

private fun ModelBenchmark.displayScore(): String {
    val value = formatBenchmarkScore(this) ?: return NoAssistantData
    val label = unit.specifiedBenchmarkCondition() ?: return value
    return if (label == "%") "$value%" else "$value $label"
}

@Composable
private fun BenchmarkCondition.label(value: String?): String {
    val label = when (this) {
        BenchmarkCondition.Version -> R.string.chat_data_version
        BenchmarkCondition.Metric -> R.string.chat_data_metric
        BenchmarkCondition.Unit -> R.string.chat_data_unit
        BenchmarkCondition.Dataset -> R.string.chat_data_dataset
        BenchmarkCondition.Harness -> R.string.chat_data_harness
        BenchmarkCondition.Variant -> R.string.chat_data_variant
        BenchmarkCondition.Effort -> R.string.chat_data_effort
        BenchmarkCondition.Tools -> R.string.chat_data_tools
        BenchmarkCondition.SourceType -> R.string.chat_data_source_type
        BenchmarkCondition.Date -> R.string.chat_data_date
        BenchmarkCondition.Direction -> R.string.chat_data_direction
        BenchmarkCondition.Source -> R.string.chat_data_source
    }
    val display = when {
        value == null -> stringResource(R.string.chat_data_missing)
        this == BenchmarkCondition.Tools -> stringResource(
            if (value == "true") R.string.chat_data_tools_enabled else R.string.chat_data_tools_disabled,
        )
        this == BenchmarkCondition.Direction -> stringResource(
            if (value == "true") R.string.chat_data_higher_better else R.string.chat_data_lower_better,
        )
        else -> value
    }
    return stringResource(R.string.chat_data_field, stringResource(label), display)
}
