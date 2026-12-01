package io.github.chenlongapps.modelatlas.ui.debug

import io.github.chenlongapps.modelatlas.ai.tools.ApiPriceRow
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoardEntry
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.data.model.ModelDetailMetadata
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.model.ModelParameters
import io.github.chenlongapps.modelatlas.data.model.ModelPriceSummary
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import java.math.BigDecimal

internal data class DebugComponentSample(val id: String, val component: AssistantDataComponent)

private val codingScore = ModelBenchmark(
    name = "示例编程评测", score = 92.5, metric = "accuracy", unit = "%", version = "v1",
    reasoningEffort = "high", toolsEnabled = true, dataset = "demo-set", harness = "demo-harness",
    variant = "standard", sourceType = "model", date = "2026-02-01", higherIsBetter = true,
    benchmarkId = "demo-coding",
)
private const val longServiceId = "catalog/provider/atlas-pro/research-and-development-edition/preview-2026-02-01"

 /**
 * 调试页的原生组件示例。
 *
 * 只用于预览组件外观；新增或调整 [AssistantDataComponent] 时同步修改这里，
 * 不读取真实聊天记录，也不参与任何业务逻辑。
 */
internal val debugComponentSamples: List<DebugComponentSample> = listOf(
    DebugComponentSample("model_list", AssistantDataComponent.ModelList(
        listOf(
            ModelSummary(
                id = "demo/atlas-lite",
                name = "Atlas Lite",
                releaseDate = "2026-01-15",
                contextLimitTokens = 128_000,
                outputLimitTokens = 8_192,
                inputModalities = listOf("text", "image"),
                outputModalities = listOf("text"),
                openWeights = false,
                price = ModelPriceSummary(
                    providerId = "demo",
                    providerName = "Demo Provider",
                    isOfficial = true,
                    input = 0.25,
                    output = 1.0,
                    cacheRead = 0.05,
                    offeringId = "demo/atlas-lite",
                ),
            ),
            ModelSummary(
                id = "demo/atlas-open-7b",
                name = "Atlas Open 7B",
                releaseDate = "2025-11-02",
                contextLimitTokens = 32_768,
                outputLimitTokens = 4_096,
                inputModalities = listOf("text"),
                outputModalities = listOf("text"),
                openWeights = true,
                license = "Apache-2.0",
            ),
        ),
    )),
    DebugComponentSample("model_detail", AssistantDataComponent.ModelDetail(
        id = "demo/atlas-pro",
        name = "Atlas Pro",
        metadata = ModelDetailMetadata(
            description = "用于界面预览的示例模型。",
            family = "Atlas",
            knowledgeCutoff = "2025-06",
            releaseDate = "2026-02-01",
            sourceLastUpdated = "2026-02-03",
            attachment = true,
            reasoning = true,
            toolCall = true,
            structuredOutput = true,
            temperature = true,
            openWeights = false,
            contextLimitTokens = 200_000,
            inputLimitTokens = 180_000,
            outputLimitTokens = 16_384,
            inputModalities = listOf("text", "image", "audio"),
            outputModalities = listOf("text"),
        ),
        license = null,
        parameters = ModelParameters(
            totalBillion = BigDecimal("70.6"),
            activeBillion = BigDecimal("12.0"),
            sources = listOf("https://example.com/parameters"),
        ),
    )),
    DebugComponentSample("benchmark_ranking", AssistantDataComponent.BenchmarkRanking(
        BenchmarkBoard(
            id = "demo-coding-v1",
            benchmarkId = "demo-coding",
            name = "示例编程榜单",
            version = "1.0",
            metric = "accuracy",
            unit = "%",
            category = "编程",
            description = "仅用于组件预览。",
            higherIsBetter = true,
            minScore = 0.0,
            maxScore = 100.0,
            rankings = listOf(
                BenchmarkBoardEntry(
                    scoreId = "demo-score-1", modelId = "demo/atlas-pro", modelName = "Atlas Pro",
                    lab = "demo", score = 92.5, scoreText = null, rank = 1,
                ),
                BenchmarkBoardEntry(
                    scoreId = "demo-score-2", modelId = "demo/atlas-lite", modelName = "Atlas Lite",
                    lab = "demo", score = 88.1, scoreText = null, rank = 2,
                ),
                BenchmarkBoardEntry(
                    scoreId = "demo-score-3", modelId = "demo/atlas-open-7b", modelName = "Atlas Open 7B",
                    lab = "demo", score = 76.4, scoreText = null, rank = 3,
                ),
            ),
        ),
    )),
    DebugComponentSample("benchmark_scores_single", AssistantDataComponent.BenchmarkScores(
        listOf(
            BenchmarkScoreRow("anthropic/demo-pro", "Atlas Pro", codingScore),
            BenchmarkScoreRow("anthropic/demo-pro", "Atlas Pro", ModelBenchmark(
                name = "示例文字成绩", score = null, scoreText = "899 ± 18", metric = "elo",
                unit = "points", version = "v2", sourceType = "test",
            )),
            BenchmarkScoreRow("anthropic/demo-pro", "Atlas Pro", ModelBenchmark("示例缺失成绩", null)),
        ),
    )),
    DebugComponentSample("benchmark_scores_multi", AssistantDataComponent.BenchmarkScores(
        listOf(
            BenchmarkScoreRow("anthropic/demo-pro", "Atlas Pro", codingScore),
            BenchmarkScoreRow("openai/demo-lite", "Atlas Lite", codingScore.copy(score = 88.1)),
            BenchmarkScoreRow("google/demo-open", "Atlas Open 7B", codingScore.copy(score = 85.0, harness = "demo-harness-v2")),
            BenchmarkScoreRow("anthropic/demo-pro", "Atlas Pro", codingScore.copy(
                name = "示例工具评测", benchmarkId = "demo-tools", score = null, scoreText = "899 ± 18",
                unit = "points", version = "v2", sourceType = "test",
            )),
            BenchmarkScoreRow("openai/demo-lite", "Atlas Lite", ModelBenchmark("示例工具评测", null,
                benchmarkId = "demo-tools", sourceType = "test")),
        ),
    )),
    DebugComponentSample("api_price_comparison", AssistantDataComponent.ApiPriceComparison(
        listOf(
            ApiPriceRow(
                modelId = "anthropic/demo-pro", modelName = "Atlas Pro", providerName = "Demo Provider",
                offeringId = longServiceId, basePrice = ModelDetailPrice(input = 3.0, output = 15.0, cacheRead = 0.3),
            ),
            ApiPriceRow(
                modelId = "anthropic/demo-pro", modelName = "Atlas Pro",
                providerName = "International Research and Development Provider",
                offeringId = longServiceId, basePrice = ModelDetailPrice(input = 0.0, output = 0.0000000123),
            ),
            ApiPriceRow(
                modelId = "google/demo-open", modelName = "Atlas Open Research and Development Edition 7B",
                providerName = "Missing Price Provider", offeringId = "demo/atlas-open-7b", basePrice = null,
            ),
        ),
    )),
)
