package io.github.chenlongapps.modelatlas.ui.preview

import io.github.chenlongapps.modelatlas.data.model.FavoriteIdentity
import io.github.chenlongapps.modelatlas.data.model.FavoriteModel
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.data.model.ModelDetailMetadata
import io.github.chenlongapps.modelatlas.data.model.ModelDetailOffering
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.model.ModelDetailProvider
import io.github.chenlongapps.modelatlas.data.model.ModelPriceSummary
import io.github.chenlongapps.modelatlas.data.model.ModelPriceTierSummary
import io.github.chenlongapps.modelatlas.data.model.ModelSummary

internal object ModelPreviewData {
    val summary = ModelSummary(
        id = "deepseek/atlas-vision",
        name = "Atlas Vision 1.5 Preview",
        releaseDate = "2026-10-17",
        contextLimitTokens = 1_000_000,
        outputLimitTokens = 384_000,
        inputModalities = listOf("text", "image", "audio", "video", "pdf"),
        outputModalities = listOf("text", "audio"),
        openWeights = true,
        license = "MIT",
        price = ModelPriceSummary(
            providerId = "deepseek",
            providerName = "DeepSeek",
            isOfficial = true,
            input = 0.15,
            output = 0.60,
            cacheRead = 0.003,
            inputAudio = 0.80,
            tiers = listOf(ModelPriceTierSummary("context", 272_000, input = 0.3, output = 1.2)),
        ),
    )

    val other = ModelSummary(
        id = "moonshotai/atlas-reasoner",
        name = "Atlas Reasoner 3.1 Long Context",
        releaseDate = "2026-09-15",
        contextLimitTokens = 400_000,
        outputLimitTokens = 128_000,
        inputModalities = listOf("text", "image"),
        outputModalities = listOf("text"),
        openWeights = false,
        price = ModelPriceSummary("openrouter", "OpenRouter", false, input = 0.3, output = 1.2),
    )

    val catalog = listOf(summary, other, ModelSummary("example/atlas-mini", "Atlas Mini"))

    val offering = ModelDetailOffering(
        id = "atlas-vision-1.5-preview-2026-10-17",
        name = "Atlas Vision",
        metadata = ModelDetailMetadata(contextLimitTokens = 1_000_000, outputLimitTokens = 384_000),
        status = null,
        price = ModelDetailPrice(input = 0.15, output = 0.60),
        modes = null,
        reasoningOptions = null,
        interleaved = null,
        source = "models.dev",
        fetchedAtEpochMillis = 0,
    )
    val provider = ModelDetailProvider("deepseek", "DeepSeek", null, listOf(offering))

    val detail = summary.asDetail(description = "预览用模型样例，展示多模态、长上下文与工具调用。").copy(
        providers = listOf(provider),
        benchmarks = listOf(BenchmarkPreviewData.score, BenchmarkPreviewData.textScore),
    )
    val otherDetail = other.asDetail().copy(benchmarks = listOf(BenchmarkPreviewData.score.copy(score = 68.2)))

    val favorites = listOf(
        FavoriteModel(FavoriteIdentity(summary.id, summary.name, summary.lab), 0, summary),
        FavoriteModel(FavoriteIdentity("example/atlas-legacy", "Atlas Legacy", "example"), 0, null),
    )

    private fun ModelSummary.asDetail(description: String? = null) = ModelDetail(
        id = id,
        name = name,
        metadata = ModelDetailMetadata(
            description = description,
            releaseDate = releaseDate,
            contextLimitTokens = contextLimitTokens,
            outputLimitTokens = outputLimitTokens,
            inputModalities = inputModalities,
            outputModalities = outputModalities,
            openWeights = openWeights,
            reasoning = true,
            toolCall = true,
            structuredOutput = true,
        ),
        license = license,
        fetchedAtEpochMillis = 0,
        defaultPrice = price,
    )
}
