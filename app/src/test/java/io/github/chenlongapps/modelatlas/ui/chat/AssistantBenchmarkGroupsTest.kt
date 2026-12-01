package io.github.chenlongapps.modelatlas.ui.chat

import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantBenchmarkGroupsTest {
    private val score = ModelBenchmark(
        name = "Programming",
        score = 60.0,
        benchmarkId = "programming",
        version = "v1",
        metric = "accuracy",
        unit = "%",
        dataset = "suite-a",
        harness = "runner-a",
        variant = "standard",
        reasoningEffort = "high",
        toolsEnabled = false,
        sourceType = "model",
        date = "2026-01-01",
        higherIsBetter = true,
    )

    @Test fun formalIdentityTakesPrecedenceAndUnmappedRowsKeepOriginalNames() {
        val groups = assistantBenchmarkGroups(listOf(
            row("a", score), row("b", score.copy(name = "Alternate title")),
            row("b", score.copy(benchmarkId = "other")),
            row("a", score.copy(benchmarkId = "unmapped:one", name = "Raw title")),
            row("b", score.copy(benchmarkId = null, name = "Raw title")),
            row("b", score.copy(benchmarkId = null, name = "raw title")),
        ))
        assertEquals(listOf("Programming", "Programming", "Raw title", "raw title"), groups.map { it.name })
        assertEquals(listOf(2, 1, 2, 1), groups.map { it.runs.single().rows.size })
        assertNotNull(groups.first().runs.single().range)
        assertFalse(groups[2].runs.single().confirmed)
    }

    @Test fun eachConflictingConditionSplitsRunsEvenWhenTheyShareAnExactSource() {
        val original = score.copy(source = "https://example.com/report")
        val cases = mapOf(
            BenchmarkCondition.Version to original.copy(version = "v2", benchmarkDefinitionVersion = original.version),
            BenchmarkCondition.Metric to original.copy(metric = "pass@1"),
            BenchmarkCondition.Unit to original.copy(unit = "points"),
            BenchmarkCondition.Dataset to original.copy(dataset = "suite-b"),
            BenchmarkCondition.Harness to original.copy(harness = "runner-b"),
            BenchmarkCondition.Variant to original.copy(variant = "extra"),
            BenchmarkCondition.Effort to original.copy(reasoningEffort = "low"),
            BenchmarkCondition.Tools to original.copy(toolsEnabled = true),
            BenchmarkCondition.SourceType to original.copy(sourceType = "test"),
            BenchmarkCondition.Date to original.copy(date = "2026-02-01"),
            BenchmarkCondition.Direction to original.copy(higherIsBetter = false),
        )
        for ((condition, changed) in cases) {
            val group = groups(original, changed).single()
            assertEquals(setOf(condition), group.differingConditions)
            assertEquals(2, group.runs.size)
            assertTrue(group.runs.all { it.confirmed && it.range == null })
        }
    }

    @Test fun completeConditionsCanMatchWithoutSourceButSharedGapsRequireIdenticalFullUrls() {
        val url = "https://example.com/report?id=1#results"
        val otherUrl = "https://example.com/report?id=2#results"
        assertNotNull(groups(score.copy(source = url), score.copy(source = otherUrl)).single().runs.single().range)

        val missing = score.copy(harness = null, source = url)
        assertNotNull(groups(missing, missing).single().runs.single().range)
        assertNotNull(runs(missing.copy(benchmarkId = "unmapped:a"), missing.copy(benchmarkId = null)).single().range)
        for (source in listOf(null, otherUrl, "https://example.com/report?id=1", "example.com/report",
            "https://user@example.com/report", "ftp://example.com/report")) {
            assertTrue(runs(missing, missing.copy(source = source)).all { !it.confirmed && it.range == null })
        }
        assertNull(runs(missing.copy(source = "example.com/report"), missing.copy(source = "example.com/report")).single().range)
        assertNull(runs(missing.copy(benchmarkId = null, source = null), missing.copy(benchmarkId = null, source = null)).single().range)
    }

    @Test fun coreFieldsMustBeExplicitEvenWithExactSources() {
        val original = score.copy(source = "https://example.com/report", benchmarkDefinitionVersion = "v1")
        for (missing in listOf(original.copy(version = " unspecified "), original.copy(metric = ""), original.copy(unit = null))) {
            assertFalse(runs(missing, missing).single().confirmed)
            assertNull(runs(missing, missing).single().range)
        }
    }

    @Test fun chartsNeedFiniteNumericScoresFromTwoDifferentModelsAndKeepOtherRows() {
        val text = score.copy(scoreText = "899 ± 18")
        val missing = score.copy(score = null)
        val invalid = score.copy(score = Double.POSITIVE_INFINITY)
        val entries = listOf(row("a", score), row("a", score.copy(score = 0.0)), row("b", text), row("b", missing), row("b", invalid))
        val run = assistantBenchmarkGroups(entries).single().runs.single()
        assertEquals(entries, run.rows)
        assertNull(run.range)
        assertNotNull(assistantBenchmarkGroups(entries + row("b", score.copy(score = 0.0))).single().runs.single().range)
    }

    @Test fun percentAndOtherScalesIncludeZeroAndUseOriginalFiniteValues() {
        val percent = requireNotNull(runs(score, score.copy(score = 0.0)).single().range)
        assertEquals(.6f, percent.fraction(60.0), .001f)
        assertEquals(0f, percent.fraction(0.0), 0f)
        assertEquals(1f, percent.fraction(100.0), 0f)
        val oversized = requireNotNull(runs(score, score.copy(score = 120.0)).single().range)
        assertEquals(.5f, oversized.fraction(60.0), .001f)
        val mixed = requireNotNull(runs(score.copy(score = -Double.MAX_VALUE), score.copy(score = Double.MAX_VALUE)).single().range)
        assertEquals(.5f, mixed.fraction(0.0), .001f)
        val negative = requireNotNull(runs(score.copy(score = -2.0, unit = "points"), score.copy(score = -4.0, unit = "points")).single().range)
        assertEquals(1f, negative.fraction(0.0), 0f)
        assertEquals(.5f, negative.fraction(-2.0), .001f)
        val zeros = requireNotNull(runs(score.copy(score = 0.0, unit = "points"), score.copy(score = -0.0, unit = "points")).single().range)
        assertEquals(0f, zeros.fraction(0.0), 0f)
    }

    private fun row(id: String, value: ModelBenchmark) = BenchmarkScoreRow("lab/$id", "Model $id", value)
    private fun groups(first: ModelBenchmark, second: ModelBenchmark) =
        assistantBenchmarkGroups(listOf(row("a", first), row("b", second)))
    private fun runs(first: ModelBenchmark, second: ModelBenchmark) = groups(first, second).single().runs
}
