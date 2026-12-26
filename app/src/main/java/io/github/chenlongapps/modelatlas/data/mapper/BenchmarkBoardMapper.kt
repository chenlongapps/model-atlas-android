package io.github.chenlongapps.modelatlas.data.mapper

import io.github.chenlongapps.modelatlas.data.local.BenchmarkRankingRecord
import io.github.chenlongapps.modelatlas.data.local.BenchmarkRankingScoreRecord
import io.github.chenlongapps.modelatlas.data.local.entity.BenchmarkDefinitionEntity
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoardEntry
import io.github.chenlongapps.modelatlas.data.model.LlmInclusionPolicy

internal fun BenchmarkDefinitionEntity.benchmarkBoardId(): String =
    listOf(id, version, metric, unit.orEmpty()).joinToString("|") { "${it.length}:$it" }

/** 兼容版本并入定义版本，保留成绩原始版本。总览只生成前三行的展示对象。 */
internal fun List<BenchmarkRankingRecord>.toBenchmarkBoards(limit: Int = Int.MAX_VALUE): List<BenchmarkBoard> = map { record ->
    val definition = record.definition
    val bestByModel = mutableMapOf<String, BenchmarkRankingScoreRecord>()
    if (definition.higherIsBetter == true) {
        record.scores.forEach { candidate ->
            val (score, model) = candidate
            val value = score.score
            if (model == null || value == null || !value.isFinite() || !score.scoreText.isNullOrBlank() ||
                !LlmInclusionPolicy.includes(model.type, model.inputModalities, model.outputModalities) ||
                score.benchmarkId != definition.id || score.metric != definition.metric ||
                !definition.acceptsVersion(score.version) || score.unit != definition.unit ||
                score.higherIsBetter != definition.higherIsBetter) return@forEach
            val previous = bestByModel[model.id]?.score
            val scoreOrder = previous?.score?.let(value::compareTo) ?: 1
            if (scoreOrder > 0 || scoreOrder == 0 && score.id < previous!!.id) {
                bestByModel[model.id] = candidate
            }
        }
    }
    val order = compareByDescending<BenchmarkRankingScoreRecord> { it.score.score }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.model!!.name?.takeIf(String::isNotBlank) ?: it.model.id }
        .thenBy { it.model!!.id }
    val best = if (limit == Int.MAX_VALUE) bestByModel.values.sortedWith(order) else {
        // 保持有界候选列表，避免为了前三行排序完整榜单。
        val top = mutableListOf<BenchmarkRankingScoreRecord>()
        bestByModel.values.forEach { candidate ->
            val index = top.binarySearch(candidate, order).let { if (it >= 0) it else -it - 1 }
            if (index < limit) {
                top.add(index, candidate)
                if (top.size > limit) top.removeAt(top.lastIndex)
            }
        }
        top
    }
    var rank = 0
    val ranked = best.mapIndexed { index, entry ->
        if (index == 0 || entry.score.score != best[index - 1].score.score) rank = index + 1
        entry.toBoardEntry().copy(rank = rank)
    }
    BenchmarkBoard(
        id = definition.benchmarkBoardId(),
        benchmarkId = definition.id, name = definition.name, version = definition.version.ifEmpty { null },
        metric = definition.metric, unit = definition.unit, category = definition.category,
        description = definition.description?.takeIf(String::isNotBlank),
        descriptionZhCn = definition.descriptionZhCn?.takeIf(String::isNotBlank),
        higherIsBetter = definition.higherIsBetter, minScore = definition.minScore, maxScore = definition.maxScore,
        rankings = ranked,
        popularity = definition.popularity,
    )
}.sortedWith(compareByDescending<BenchmarkBoard> { it.popularity }
    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.version }.thenBy { it.id })

private fun BenchmarkRankingScoreRecord.toBoardEntry(): BenchmarkBoardEntry = BenchmarkBoardEntry(
    scoreId = score.id, modelId = model!!.id, modelName = model.name?.takeIf(String::isNotBlank) ?: model.id,
    lab = model.id.substringBefore('/', "").takeIf(String::isNotBlank),
    score = score.score?.takeIf(Double::isFinite), scoreText = score.scoreText?.takeIf(String::isNotBlank),
    reasoningEffort = score.reasoningEffort, variant = score.variant, harness = score.harness,
    dataset = score.subset, toolsEnabled = score.toolsEnabled,
    version = score.version, source = score.sourceUrl, sourceType = score.sourceType, date = score.evaluatedAt,
)
