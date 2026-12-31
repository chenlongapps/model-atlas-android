package io.github.chenlongapps.modelatlas.data.model

/**
 * 独立列表摘要模型。
 *
 * [openWeights] 是来源报告的训练权重公开状态，不等于开源、允许任意用途或允许商用；
 * [license] 保留原始许可字符串，仅在权重公开且许可名称简短时随列表展示，具体许可以来源文本为准。
 * [price] 是从多个服务商报价中选出的单条展示报价，详见
 * [io.github.chenlongapps.modelatlas.data.mapper.selectPriceFor]；为 null 表示暂无可用报价。
 */
data class ModelSummary(
    val id: String,
    val name: String,
    val releaseDate: String? = null,
    val contextLimitTokens: Long? = null,
    val outputLimitTokens: Long? = null,
    val inputModalities: List<String>? = null,
    val outputModalities: List<String>? = null,
    val openWeights: Boolean? = null,
    val license: String? = null,
    val price: ModelPriceSummary? = null,
    val labDisplayName: String? = null,
) {
    val labLabel: String? get() = labLabel(lab, labDisplayName)
    val lab: String?
        get() = id.substringBefore('/', missingDelimiterValue = "").takeIf { it.isNotBlank() }

    /** 规范 ID 已包含原始 LAB ID。 */
    internal fun matchesSearchTerm(term: String): Boolean =
        name.contains(term, ignoreCase = true) || id.contains(term, ignoreCase = true) ||
            labDisplayName?.contains(term, ignoreCase = true) == true
}

internal fun labLabel(lab: String?, displayName: String?): String? =
    displayName?.takeIf(String::isNotBlank) ?: lab
