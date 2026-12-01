package io.github.chenlongapps.modelatlas.ui.chat

import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkChartRange
import io.github.chenlongapps.modelatlas.ui.modeldetail.isSafeDetailUrl
import java.math.BigDecimal

internal enum class BenchmarkCondition {
    Version, Metric, Unit, Dataset, Harness, Variant, Effort, Tools, SourceType, Date, Direction, Source,
}

internal data class AssistantBenchmarkGroup(
    val name: String,
    val runs: List<AssistantBenchmarkRun>,
    val differingConditions: Set<BenchmarkCondition>,
)

internal data class AssistantBenchmarkRun(
    val rows: List<BenchmarkScoreRow>,
    val conditions: Map<BenchmarkCondition, String?>,
    val confirmed: Boolean,
    val range: BenchmarkChartRange?,
)

private data class BenchmarkIdentity(val id: String?, val name: String?)
private data class BenchmarkRunKey(
    val conditions: Map<BenchmarkCondition, String?>,
    val needsSource: Boolean,
) {
    val coreIsKnown: Boolean get() =
        conditions[BenchmarkCondition.Version] != null &&
            conditions[BenchmarkCondition.Metric] != null &&
            conditions[BenchmarkCondition.Unit] != null
}

internal fun assistantBenchmarkGroups(rows: List<BenchmarkScoreRow>): List<AssistantBenchmarkGroup> =
    rows.groupBy { row ->
        val benchmark = row.benchmark
        val id = benchmark.benchmarkId.specifiedBenchmarkCondition()?.takeUnless { it.startsWith("unmapped:") }
        BenchmarkIdentity(id, benchmark.name.takeIf { id == null })
    }.map { (identity, entries) ->
        val runs = entries.groupBy { row ->
            val conditions = row.benchmark.runConditions()
            // 缺报条件或未关联定义时，只有完整且相同的出处可以支持共用尺度。
            val needsSource = identity.id == null || conditions.containsValue(null)
            val source = row.benchmark.source?.takeIf { needsSource && isSafeDetailUrl(it) }
            BenchmarkRunKey(conditions + (BenchmarkCondition.Source to source), needsSource)
        }.map { (key, runRows) ->
            val confirmed = key.coreIsKnown && (!key.needsSource ||
                key.conditions[BenchmarkCondition.Source] != null && runRows.map { it.modelId }.distinct().size >= 2)
            val scores = runRows.mapNotNull { row -> row.benchmark.numericScore()?.let { row.modelId to it } }
            val range = if (confirmed && scores.map { it.first }.distinct().size >= 2) {
                assistantBenchmarkRange(scores.map { it.second }, key.conditions.getValue(BenchmarkCondition.Unit).orEmpty())
            } else null
            AssistantBenchmarkRun(runRows, key.conditions, confirmed, range)
        }
        val differing = BenchmarkCondition.entries.filterTo(mutableSetOf()) { condition ->
            runs.map { it.conditions[condition] }.distinct().size > 1
        }
        AssistantBenchmarkGroup(entries.first().benchmark.name, runs, differing)
    }

private fun ModelBenchmark.runConditions(): Map<BenchmarkCondition, String?> = mapOf(
    BenchmarkCondition.Version to version.specifiedBenchmarkCondition(),
    BenchmarkCondition.Metric to metric.specifiedBenchmarkCondition(),
    BenchmarkCondition.Unit to unit.specifiedBenchmarkCondition(),
    BenchmarkCondition.Dataset to dataset.specifiedBenchmarkCondition(),
    BenchmarkCondition.Harness to harness.specifiedBenchmarkCondition(),
    BenchmarkCondition.Variant to variant.specifiedBenchmarkCondition(),
    BenchmarkCondition.Effort to reasoningEffort.specifiedBenchmarkCondition(),
    BenchmarkCondition.Tools to toolsEnabled?.toString(),
    BenchmarkCondition.SourceType to sourceType.specifiedBenchmarkCondition(),
    BenchmarkCondition.Date to date.specifiedBenchmarkCondition(),
    BenchmarkCondition.Direction to higherIsBetter?.toString(),
)

private val unspecifiedConditions = setOf("unspecified", "unknown", "n/a")

internal fun String?.specifiedBenchmarkCondition(): String? = this?.takeIf {
    it.isNotBlank() && it.trim().lowercase() !in unspecifiedConditions
}

internal fun ModelBenchmark.numericScore(): Double? =
    score?.takeIf { scoreText.isNullOrBlank() && it.isFinite() }

private fun assistantBenchmarkRange(values: List<Double>, unit: String): BenchmarkChartRange {
    if (unit.trim().lowercase() in setOf("%", "percent") && values.all { it in 0.0..100.0 }) {
        return BenchmarkChartRange(BigDecimal.ZERO, BigDecimal.valueOf(100))
    }
    val start = minOf(0.0, values.min())
    val end = maxOf(0.0, values.max())
    return BenchmarkChartRange(BigDecimal.valueOf(start), BigDecimal.valueOf(if (start == end) 1.0 else end))
}
