package io.github.chenlongapps.modelatlas.ui.preview

import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoardEntry
import io.github.chenlongapps.modelatlas.data.model.BenchmarkCost
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark

internal object BenchmarkPreviewData {
    val score = ModelBenchmark(
        name = "Terminal-Bench",
        score = 78.4,
        metric = "task resolution rate",
        source = "https://example.org/results",
        version = "4.0",
        dataset = "public",
        harness = "terminal-bench",
        unit = "%",
        reasoningEffort = "high",
        toolsEnabled = true,
        benchmarkId = "terminal-bench-v4",
    )

    val textScore = ModelBenchmark(
        name = "GDPval-AA",
        score = null,
        version = "2.1",
        reasoningEffort = "Adaptive/Max",
        variant = "without tools",
        description = "衡量专业知识工作中的任务表现。",
        scoreText = "899 ± 18",
        benchmarkId = "gdpval-aa-v2.1",
        unit = "Elo points",
    )

    val board = BenchmarkBoard(
        id = "preview",
        benchmarkId = "terminal-bench-v4",
        name = score.name,
        version = "4.0.0",
        metric = "task resolution rate",
        unit = "percent",
        category = "coding",
        description = null,
        higherIsBetter = true,
        minScore = null,
        maxScore = null,
        rankings = listOf(
            BenchmarkBoardEntry("a", "deepseek/a", "模型 A", "deepseek", 72.4, null, rank = 1),
            BenchmarkBoardEntry("b", "anthropic/b", "模型 B", "anthropic", 65.1, null, rank = 2),
            BenchmarkBoardEntry("c", "google/c", "模型 C", "google", 58.7, null, rank = 3),
        ),
    )

    val leaderboard = board.copy(
        description = "模型在终端环境中完成软件工程任务的能力，按任务解决率排名。",
        rankings = listOf(
            board.rankings[0].copy(reasoningEffort = "high", toolsEnabled = true),
            board.rankings[1].copy(variant = "thinking", harness = "terminal-bench"),
            board.rankings[2].copy(dataset = "public", toolsEnabled = false),
        ),
    )

    /** 同一模型的入榜配置与其他档位；版本等相同条件由面板合并展示。 */
    val configurations = run {
        val source = "https://example.org/results"
        val ranked = leaderboard.copy(
            rankings = listOf(
                board.rankings[0].copy(version = "4.0", reasoningEffort = "high", source = source,
                    cost = BenchmarkCost(10.98, "USD/test", source)),
                board.rankings[1].copy(version = "4.0", reasoningEffort = "low", source = source,
                    cost = BenchmarkCost(9.44, "USD/test", source)),
                board.rankings[2].copy(version = "4.0", reasoningEffort = "max", source = source,
                    cost = BenchmarkCost(27.3, "USD/test", source)),
            ),
        )
        val winner = ranked.rankings[1].copy(reasoningEffort = "max", score = 71.7,
            cost = BenchmarkCost(19.70, "USD/test", source))
        val others = listOf(
            Triple("high", 68.0, 5.31), Triple("low", 56.3, 1.68),
            Triple("xhigh", 69.2, null), Triple("medium", 66.1, 3.31),
        ).map { (effort, score, amount) ->
            winner.copy(scoreId = effort, reasoningEffort = effort, score = score, rank = null,
                cost = amount?.let { BenchmarkCost(it, "USD/test", source) })
        }
        ranked.copy(rankings = listOf(ranked.rankings.first(), winner, ranked.rankings.last()),
            otherResults = mapOf(winner.modelId to others))
    }
}
