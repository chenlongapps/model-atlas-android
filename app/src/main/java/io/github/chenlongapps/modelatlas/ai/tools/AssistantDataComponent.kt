package io.github.chenlongapps.modelatlas.ai.tools

import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.ModelBenchmark
import io.github.chenlongapps.modelatlas.data.model.ModelDetailMetadata
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.model.ModelParameters
import io.github.chenlongapps.modelatlas.data.model.ModelSummary

internal enum class AssistantComponentType(val wireName: String) {
    MODEL_LIST("model_list"),
    MODEL_DETAIL("model_detail"),
    BENCHMARK_RANKING("benchmark_ranking"),
    BENCHMARK_SCORES("benchmark_scores"),
    API_PRICE_COMPARISON("api_price_comparison"),
}

/** 只由目录工具从实际返回的记录构造；网络参数不能反序列化成组件。 */
internal sealed interface AssistantDataComponent {
    val type: AssistantComponentType

    data class ModelList(val models: List<ModelSummary>) : AssistantDataComponent {
        override val type get() = AssistantComponentType.MODEL_LIST
    }

    data class ModelDetail(
        val id: String,
        val name: String,
        val metadata: ModelDetailMetadata,
        val license: String?,
        val parameters: ModelParameters?,
        val labDisplayName: String? = null,
    ) : AssistantDataComponent {
        override val type get() = AssistantComponentType.MODEL_DETAIL
    }

    data class BenchmarkRanking(val board: BenchmarkBoard) : AssistantDataComponent {
        override val type get() = AssistantComponentType.BENCHMARK_RANKING
    }

    data class BenchmarkScores(val rows: List<BenchmarkScoreRow>) : AssistantDataComponent {
        override val type get() = AssistantComponentType.BENCHMARK_SCORES
    }

    data class ApiPriceComparison(val rows: List<ApiPriceRow>) : AssistantDataComponent {
        override val type get() = AssistantComponentType.API_PRICE_COMPARISON
    }
}

internal data class BenchmarkScoreRow(val modelId: String, val modelName: String, val benchmark: ModelBenchmark)

internal data class ApiPriceRow(
    val modelId: String,
    val modelName: String,
    val providerName: String,
    val offeringId: String,
    val basePrice: ModelDetailPrice?,
)
