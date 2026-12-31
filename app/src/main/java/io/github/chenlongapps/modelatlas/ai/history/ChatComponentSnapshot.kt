package io.github.chenlongapps.modelatlas.ai.history

import io.github.chenlongapps.modelatlas.ai.tools.ApiPriceRow
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.BenchmarkScoreRow
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoardEntry
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.data.model.ModelDetailMetadata
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPriceTier
import io.github.chenlongapps.modelatlas.data.model.ModelParameterComponent
import io.github.chenlongapps.modelatlas.data.model.ModelParameters
import io.github.chenlongapps.modelatlas.data.model.ModelPriceSummary
import io.github.chenlongapps.modelatlas.data.model.ModelPriceTierSummary
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 稳定的本地展示快照。恢复只使用历史字段和规范 ID。 */
@Serializable
internal sealed interface ComponentSnapshot {
    @Serializable
    @SerialName("model_list")
    data class ModelList(val models: List<ModelSummarySnapshot>) : ComponentSnapshot

    @Serializable
    @SerialName("model_detail")
    data class ModelDetail(
        val id: String,
        val name: String,
        val metadata: ModelDetailMetadataSnapshot,
        val license: String?,
        val parameters: ModelParametersSnapshot?,
        val labDisplayName: String? = null,
    ) : ComponentSnapshot

    @Serializable
    @SerialName("benchmark_ranking")
    data class BenchmarkRanking(val board: BenchmarkBoardSnapshot) : ComponentSnapshot

    @Serializable
    @SerialName("benchmark_scores")
    data class BenchmarkScores(val rows: List<BenchmarkScoreSnapshot>) : ComponentSnapshot

    @Serializable
    @SerialName("api_price_comparison")
    data class ApiPriceComparison(val rows: List<ApiPriceSnapshot>) : ComponentSnapshot
}

internal fun AssistantDataComponent.toSnapshot(): ComponentSnapshot = when (this) {
    is AssistantDataComponent.ModelList -> ComponentSnapshot.ModelList(models.map(::ModelSummarySnapshot))
    is AssistantDataComponent.ModelDetail -> ComponentSnapshot.ModelDetail(
        id, name, ModelDetailMetadataSnapshot(metadata), license, parameters?.let(::ModelParametersSnapshot), labDisplayName,
    )
    is AssistantDataComponent.BenchmarkRanking -> ComponentSnapshot.BenchmarkRanking(BenchmarkBoardSnapshot(board))
    is AssistantDataComponent.BenchmarkScores -> ComponentSnapshot.BenchmarkScores(rows.map(::BenchmarkScoreSnapshot))
    is AssistantDataComponent.ApiPriceComparison -> ComponentSnapshot.ApiPriceComparison(rows.map(::ApiPriceSnapshot))
}

internal fun ComponentSnapshot.toComponent(): AssistantDataComponent = when (this) {
    is ComponentSnapshot.ModelList -> AssistantDataComponent.ModelList(models.map(ModelSummarySnapshot::toModel))
    is ComponentSnapshot.ModelDetail -> AssistantDataComponent.ModelDetail(
        id, name, metadata.toModel(), license, parameters?.toModel(), labDisplayName,
    )
    is ComponentSnapshot.BenchmarkRanking -> AssistantDataComponent.BenchmarkRanking(board.toModel())
    is ComponentSnapshot.BenchmarkScores -> AssistantDataComponent.BenchmarkScores(rows.map(BenchmarkScoreSnapshot::toModel))
    is ComponentSnapshot.ApiPriceComparison -> AssistantDataComponent.ApiPriceComparison(rows.map(ApiPriceSnapshot::toModel))
}

@Serializable
internal data class ModelSummarySnapshot(
    val id: String,
    val name: String,
    val releaseDate: String?,
    val contextLimitTokens: Long?,
    val outputLimitTokens: Long?,
    val inputModalities: List<String>?,
    val outputModalities: List<String>?,
    val openWeights: Boolean?,
    val license: String?,
    val price: ModelPriceSummarySnapshot?,
    val labDisplayName: String? = null,
) {
    constructor(value: ModelSummary) : this(
        value.id, value.name, value.releaseDate, value.contextLimitTokens, value.outputLimitTokens,
        value.inputModalities, value.outputModalities, value.openWeights, value.license,
        value.price?.let(::ModelPriceSummarySnapshot), value.labDisplayName,
    )

    fun toModel() = ModelSummary(
        id, name, releaseDate, contextLimitTokens, outputLimitTokens, inputModalities, outputModalities,
        openWeights, license, price?.toModel(), labDisplayName,
    )
}

@Serializable
internal data class ModelPriceSummarySnapshot(
    val providerId: String,
    val providerName: String,
    val isOfficial: Boolean,
    val input: Double?,
    val output: Double?,
    val cacheRead: Double?,
    val cacheWrite: Double?,
    val inputAudio: Double?,
    val outputAudio: Double?,
    val reasoning: Double?,
    val tiers: List<ModelPriceTierSummarySnapshot>,
    val offeringId: String? = null,
) {
    constructor(value: ModelPriceSummary) : this(
        value.providerId, value.providerName, value.isOfficial, value.input, value.output, value.cacheRead,
        value.cacheWrite, value.inputAudio, value.outputAudio, value.reasoning,
        value.tiers.map(::ModelPriceTierSummarySnapshot), value.offeringId,
    )

    fun toModel() = ModelPriceSummary(
        providerId, providerName, isOfficial, input, output, cacheRead, cacheWrite, inputAudio, outputAudio,
        reasoning, tiers.map(ModelPriceTierSummarySnapshot::toModel), offeringId,
    )
}

@Serializable
internal data class ModelPriceTierSummarySnapshot(
    val conditionType: String,
    val conditionSizeTokens: Long,
    val input: Double?,
    val output: Double?,
    val cacheRead: Double?,
    val cacheWrite: Double?,
    val reasoning: Double?,
    val inputAudio: Double?,
    val outputAudio: Double?,
) {
    constructor(value: ModelPriceTierSummary) : this(
        value.conditionType, value.conditionSizeTokens, value.input, value.output, value.cacheRead,
        value.cacheWrite, value.reasoning, value.inputAudio, value.outputAudio,
    )

    fun toModel() = ModelPriceTierSummary(
        conditionType, conditionSizeTokens, input, output, cacheRead, cacheWrite, reasoning, inputAudio,
        outputAudio,
    )
}

@Serializable
internal data class ModelDetailMetadataSnapshot(
    val description: String?,
    val family: String?,
    val knowledgeCutoff: String?,
    val releaseDate: String?,
    val sourceLastUpdated: String?,
    val attachment: Boolean?,
    val reasoning: Boolean?,
    val toolCall: Boolean?,
    val structuredOutput: Boolean?,
    val temperature: Boolean?,
    val openWeights: Boolean?,
    val contextLimitTokens: Long?,
    val inputLimitTokens: Long?,
    val outputLimitTokens: Long?,
    val inputModalities: List<String>?,
    val outputModalities: List<String>?,
    val descriptionZhCn: String? = null,
) {
    constructor(value: ModelDetailMetadata) : this(
        value.description, value.family, value.knowledgeCutoff, value.releaseDate, value.sourceLastUpdated,
        value.attachment, value.reasoning, value.toolCall, value.structuredOutput, value.temperature,
        value.openWeights, value.contextLimitTokens, value.inputLimitTokens, value.outputLimitTokens,
        value.inputModalities, value.outputModalities,
        value.descriptionZhCn,
    )

    fun toModel() = ModelDetailMetadata(
        description, family, knowledgeCutoff, releaseDate, sourceLastUpdated, attachment, reasoning, toolCall,
        structuredOutput, temperature, openWeights, contextLimitTokens, inputLimitTokens, outputLimitTokens,
        inputModalities, outputModalities,
        descriptionZhCn,
    )
}

@Serializable
internal data class ModelDetailPriceSnapshot(
    val input: Double?,
    val output: Double?,
    val cacheRead: Double?,
    val cacheWrite: Double?,
    val reasoning: Double?,
    val inputAudio: Double?,
    val outputAudio: Double?,
    val tiers: List<ModelDetailPriceTierSnapshot>?,
) {
    constructor(value: ModelDetailPrice) : this(
        value.input, value.output, value.cacheRead, value.cacheWrite, value.reasoning, value.inputAudio,
        value.outputAudio, value.tiers?.map(::ModelDetailPriceTierSnapshot),
    )

    fun toModel(): ModelDetailPrice = ModelDetailPrice(
        input, output, cacheRead, cacheWrite, reasoning, inputAudio, outputAudio,
        tiers?.map(ModelDetailPriceTierSnapshot::toModel),
    )
}

@Serializable
internal data class ModelDetailPriceTierSnapshot(
    val type: String,
    val size: Long,
    val price: ModelDetailPriceSnapshot,
) {
    constructor(value: ModelDetailPriceTier) : this(
        value.type, value.size, ModelDetailPriceSnapshot(value.price),
    )

    fun toModel(): ModelDetailPriceTier = ModelDetailPriceTier(
        type, size, price.toModel(),
    )
}

@Serializable
internal data class ModelBenchmarkSnapshot(
    val name: String,
    val score: Double?,
    val metric: String?,
    val source: String?,
    val date: String?,
    val version: String?,
    val variant: String?,
    val dataset: String?,
    val harness: String?,
    val unit: String?,
    val higherIsBetter: Boolean?,
    val reasoningEffort: String?,
    val toolsEnabled: Boolean?,
    val sourceType: String?,
    val description: String?,
    val scoreText: String?,
    val benchmarkId: String?,
    val benchmarkDefinitionVersion: String?,
    val descriptionZhCn: String? = null,
) {
    constructor(value: ModelBenchmark) : this(
        value.name, value.score, value.metric, value.source, value.date, value.version, value.variant,
        value.dataset, value.harness, value.unit, value.higherIsBetter, value.reasoningEffort, value.toolsEnabled,
        value.sourceType, value.description, value.scoreText, value.benchmarkId, value.benchmarkDefinitionVersion,
        value.descriptionZhCn,
    )

    fun toModel() = ModelBenchmark(
        name, score, metric, source, date, version, variant, dataset, harness, unit, higherIsBetter,
        reasoningEffort, toolsEnabled, sourceType, description, scoreText, benchmarkId,
        benchmarkDefinitionVersion,
        descriptionZhCn,
    )
}

@Serializable
internal data class BenchmarkBoardSnapshot(
    val id: String,
    val benchmarkId: String,
    val name: String,
    val version: String? = null,
    val metric: String,
    val unit: String?,
    val category: String?,
    val description: String?,
    val higherIsBetter: Boolean?,
    val minScore: Double?,
    val maxScore: Double?,
    val rankings: List<BenchmarkBoardEntrySnapshot>,
    val popularity: Double? = null,
    val descriptionZhCn: String? = null,
) {
    constructor(value: BenchmarkBoard) : this(
        value.id, value.benchmarkId, value.name, value.version, value.metric, value.unit, value.category,
        value.description, value.higherIsBetter, value.minScore, value.maxScore,
        value.rankings.map(::BenchmarkBoardEntrySnapshot), value.popularity,
        value.descriptionZhCn,
    )

    fun toModel() = BenchmarkBoard(
        id, benchmarkId, name, version, metric, unit, category, description, higherIsBetter, minScore, maxScore,
        rankings.map(BenchmarkBoardEntrySnapshot::toModel), popularity,
        descriptionZhCn,
    )
}

@Serializable
internal data class BenchmarkBoardEntrySnapshot(
    val scoreId: String,
    val modelId: String,
    val modelName: String,
    val lab: String?,
    val score: Double?,
    val scoreText: String?,
    val rank: Int?,
    val reasoningEffort: String?,
    val variant: String?,
    val harness: String?,
    val dataset: String?,
    val toolsEnabled: Boolean?,
    val version: String?,
    val source: String?,
    val sourceType: String?,
    val date: String?,
) {
    constructor(value: BenchmarkBoardEntry) : this(
        value.scoreId, value.modelId, value.modelName, value.lab, value.score, value.scoreText, value.rank,
        value.reasoningEffort, value.variant, value.harness, value.dataset, value.toolsEnabled, value.version,
        value.source, value.sourceType, value.date,
    )

    fun toModel() = BenchmarkBoardEntry(
        scoreId, modelId, modelName, lab, score, scoreText, rank, reasoningEffort, variant, harness, dataset,
        toolsEnabled, version, source, sourceType, date,
    )
}

@Serializable
internal data class ModelParametersSnapshot(
    val totalBillion: String?,
    val activeBillion: String?,
    val sources: List<String>?,
    val notes: String?,
    val components: List<ModelParameterComponentSnapshot>?,
) {
    constructor(value: ModelParameters) : this(
        value.totalBillion?.toString(), value.activeBillion?.toString(), value.sources, value.notes,
        value.components?.map(::ModelParameterComponentSnapshot),
    )

    fun toModel() = ModelParameters(
        totalBillion?.toBigDecimal(), activeBillion?.toBigDecimal(), sources, notes,
        components?.map(ModelParameterComponentSnapshot::toModel),
    )
}

@Serializable
internal data class ModelParameterComponentSnapshot(
    val name: String,
    val totalBillion: String?,
    val activeBillion: String?,
    val sources: List<String>,
    val notes: String?,
) {
    constructor(value: ModelParameterComponent) : this(
        value.name, value.totalBillion?.toString(), value.activeBillion?.toString(), value.sources, value.notes,
    )

    fun toModel() = ModelParameterComponent(
        name, totalBillion?.toBigDecimal(), activeBillion?.toBigDecimal(), sources, notes,
    )
}

@Serializable
internal data class BenchmarkScoreSnapshot(
    val modelId: String,
    val modelName: String,
    val benchmark: ModelBenchmarkSnapshot,
) {
    constructor(value: BenchmarkScoreRow) : this(
        value.modelId, value.modelName, ModelBenchmarkSnapshot(value.benchmark),
    )

    fun toModel() = BenchmarkScoreRow(
        modelId, modelName, benchmark.toModel(),
    )
}

@Serializable
internal data class ApiPriceSnapshot(
    val modelId: String,
    val modelName: String,
    val providerName: String,
    val offeringId: String,
    val basePrice: ModelDetailPriceSnapshot?,
) {
    constructor(value: ApiPriceRow) : this(
        value.modelId, value.modelName, value.providerName, value.offeringId,
        value.basePrice?.let(::ModelDetailPriceSnapshot),
    )

    fun toModel() = ApiPriceRow(
        modelId, modelName, providerName, offeringId, basePrice?.toModel(),
    )
}
