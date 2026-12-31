package io.github.chenlongapps.modelatlas.ui.benchmark

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoardEntry
import io.github.chenlongapps.modelatlas.ui.modelcompare.effortLevel
import io.github.chenlongapps.modelatlas.ui.modellist.ModelLogo
import io.github.chenlongapps.modelatlas.ui.preview.AtlasSheetPreviewFrame
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BenchmarkResultSheet(
    board: BenchmarkBoard,
    entry: BenchmarkBoardEntry,
    onDismiss: () -> Unit,
    onOpenModel: () -> Unit,
) {
    if (LocalInspectionMode.current) {
        AtlasSheetPreviewFrame {
            Column {
                BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
                BenchmarkConfigurations(board, entry, onOpenModel)
            }
        }
        return
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        BenchmarkConfigurations(board, entry, onOpenModel)
    }
}

private data class Configuration(
    val entry: BenchmarkBoardEntry,
    val conditions: List<String>,
) {
    val effort = entry.reasoningEffort?.trim()?.takeIf(String::isNotEmpty)
    val name = effort ?: entry.variant?.trim()?.takeIf(String::isNotEmpty)
}

@Composable
internal fun BenchmarkConfigurations(
    board: BenchmarkBoard,
    entry: BenchmarkBoardEntry,
    onOpenModel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val others = board.otherResults[entry.modelId].orEmpty()
    val entries = remember(entry, others) { listOf(entry) + others }
    val version = entry.actualVersion()
    val commonVersion = entries.all { it.actualVersion() == version }
    val rows = entries.map { Configuration(it, configurationConditions(it, commonVersion)) }
    // 排名由榜单决定。仅表格按已知档位稳定排序，未知档位保留相对顺序。
    val ranked = rows.first()
    val shared = ranked.conditions.filter { value -> rows.all { value in it.conditions } }.toSet()
    val units = entries.mapNotNull { it.cost?.unit }.distinct()
    val columns = ComparisonColumns(cost = units.isNotEmpty(), unit = units.singleOrNull())
    // 柱长只比较面板内配置，坐标不随滚动变化。
    val range = remember(entries, board.minScore, board.maxScore) {
        benchmarkChartRange(entries.mapNotNull { it.score }, board.minScore, board.maxScore)
    }
    LazyColumn(
        modifier.fillMaxWidth().testTag("benchmark-configurations"),
        contentPadding = PaddingValues(
            start = Spacing.SheetGutter, end = Spacing.SheetGutter, bottom = Spacing.PageBottom,
        ),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(bottom = Spacing.ExtraLarge),
                horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ModelLogo(entry.modelId, size = 48.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
                    Text(entry.modelName, style = MaterialTheme.typography.titleLarge)
                    val subtitle = if (commonVersion && version != null)
                        stringResource(R.string.benchmark_name_version, board.name, version) else board.name
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Conditions(shared.toList())
                }
            }
        }
        item { RankedSummary(ranked, board.unit) }
        if (rows.size > 1) {
            item {
                Text(stringResource(R.string.benchmark_other_results),
                    Modifier.padding(top = Spacing.ExtraLarge).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                ComparisonRow(columns, range)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            items(rows.sortedBy { it.name.effortLevel()?.ordinal ?: Int.MAX_VALUE }, key = { it.entry.scoreId }) { row ->
                ComparisonRow(columns, range, row, board.unit, row.entry.scoreId == entry.scoreId)
                Conditions(row.conditions - shared)
            }
        }
        item {
            Button(onClick = onOpenModel,
                modifier = Modifier.fillMaxWidth()
                    .padding(top = if (rows.size > 1) Spacing.ExtraLarge else Spacing.Large)) {
                Text(stringResource(R.string.benchmark_view_model))
            }
        }
    }
}

@Composable
private fun RankedSummary(row: Configuration, unit: String?) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("benchmark-summary"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(Modifier.padding(Spacing.CardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                Text(stringResource(R.string.benchmark_ranked_configuration), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge)
                if (row.name != null) Text(row.name, Modifier.weight(1f), textAlign = TextAlign.End,
                    style = MaterialTheme.typography.labelLarge)
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
            ) {
                Text(formatBoardScore(row.entry, unit) ?: stringResource(R.string.no_data),
                    style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold)
                row.entry.cost?.let { cost ->
                    Column(Modifier.padding(start = Spacing.ComponentGap), horizontalAlignment = Alignment.End) {
                        Text(cost.compactAmount(), textAlign = TextAlign.End,
                            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
                        Text(costHeading(cost.unit, summary = true), textAlign = TextAlign.End,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private data class ComparisonColumns(val cost: Boolean, val unit: String?)

/** 表头与数据行共用列宽。窄屏大字号时名称独占一行，金额与分数仍逐行对齐。 */
@Composable
private fun ComparisonRow(
    columns: ComparisonColumns,
    range: BenchmarkChartRange,
    row: Configuration? = null,
    unit: String? = null,
    ranked: Boolean = false,
) {
    val header = row == null
    val color = when {
        header -> MaterialTheme.colorScheme.onSurfaceVariant
        ranked -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val style = if (header) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium
        .copy(fontFeatureSettings = "tnum", fontWeight = if (ranked) FontWeight.Bold else FontWeight.Normal)
    val name = if (header) stringResource(R.string.benchmark_configuration) else row?.name ?: "—"
    val rankedLabel = stringResource(R.string.benchmark_ranked_configuration)
    BoxWithConstraints(Modifier.fillMaxWidth().semantics { if (ranked) stateDescription = rankedLabel }) {
        val stacked = maxWidth < (if (columns.cost) 216.dp else 144.dp) * LocalDensity.current.fontScale
        Column(
            Modifier.fillMaxWidth()
                .heightIn(min = if (header) 36.dp else Dimensions.MinTouchTarget)
                .padding(vertical = if (header) 0.dp else Spacing.Small),
            verticalArrangement = Arrangement.Center,
        ) {
            if (stacked) Text(name, color = color, style = style)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
            ) {
                if (!stacked) Text(name, Modifier.weight(1f), color, style = style)
                val score = if (header) stringResource(R.string.benchmark_score_column)
                    else formatBoardScore(requireNotNull(row).entry, unit) ?: stringResource(R.string.no_data)
                Text(score, Modifier.weight(1f), color, textAlign = TextAlign.End, style = style)
                if (columns.cost) {
                    val cost = row?.entry?.cost
                    val amount = when {
                        header -> costHeading(columns.unit)
                        cost == null -> "—"
                        columns.unit == null -> cost.costLabel()
                        else -> cost.compactAmount()
                    }
                    val spoken = if (!header) cost.costLabel() else null
                    Text(amount, Modifier.weight(if (stacked) 1f else 1.3f)
                        .semantics { if (spoken != null) contentDescription = spoken },
                        color, textAlign = TextAlign.End, style = style)
                }
            }
            if (row?.entry?.score != null) {
                ScoreBar(row.entry, range, row.entry.scoreId,
                    Modifier.padding(top = Spacing.ExtraSmall))
            }
        }
    }
}

/** 与完整榜单相同的圆角柱条；只比较数值本身，不随名次或优劣方向反转。 */
@Composable
private fun ScoreBar(
    entry: BenchmarkBoardEntry,
    range: BenchmarkChartRange,
    scoreId: String,
    modifier: Modifier = Modifier,
) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(modifier.fillMaxWidth().height(6.dp).testTag("benchmark-config-bar:$scoreId")
        .clearAndSetSemantics {}) {
        Box(Modifier.matchParentSize().clip(RoundedCornerShape(50)).background(track))
        Box(Modifier.fillMaxWidth(range.fraction(requireNotNull(entry.score))).fillMaxHeight()
            .clip(RoundedCornerShape(50)).background(labChartColor(entry.lab, track)))
    }
}

@Composable
private fun costHeading(unit: String?, summary: Boolean = false): String = when (unit) {
    "USD/test" -> stringResource(if (summary) R.string.benchmark_test_cost_label else R.string.benchmark_per_test)
    "USD/task" -> stringResource(R.string.benchmark_per_task)
    "USD/weighted task" -> stringResource(R.string.benchmark_per_weighted)
    "USD/evaluation" -> stringResource(R.string.benchmark_total)
    null -> stringResource(R.string.benchmark_cost_column)
    else -> unit
}

@Composable
private fun Conditions(values: List<String>) {
    if (values.isNotEmpty()) Text(values.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun BenchmarkBoardEntry.actualVersion() = version?.trim()?.takeUnless {
    it.isEmpty() || it.equals("unspecified", ignoreCase = true)
}

@Composable
private fun configurationConditions(entry: BenchmarkBoardEntry, commonVersion: Boolean): List<String> {
    @Composable fun label(id: Int, value: String?): String? = value?.takeIf(String::isNotBlank)?.let {
        stringResource(R.string.label_value, stringResource(id), it)
    }
    return listOfNotNull(
        if (commonVersion) null else label(R.string.detail_benchmark_version, entry.actualVersion()),
        label(R.string.benchmark_harness, entry.harness),
        label(R.string.benchmark_dataset, entry.dataset),
        entry.toolsEnabled?.let { label(R.string.detail_benchmark_tools,
            stringResource(if (it) R.string.detail_benchmark_tools_enabled else R.string.detail_benchmark_tools_disabled)) },
        label(R.string.benchmark_date, entry.date),
    )
}
