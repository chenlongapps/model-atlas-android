package io.github.chenlongapps.modelatlas.data.repository

import io.github.chenlongapps.modelatlas.data.local.CatalogDatabase
import io.github.chenlongapps.modelatlas.data.local.observeCatalogRead
import io.github.chenlongapps.modelatlas.data.local.readWhenRequested
import io.github.chenlongapps.modelatlas.data.mapper.benchmarkBoardId
import io.github.chenlongapps.modelatlas.data.mapper.selectBenchmarks
import io.github.chenlongapps.modelatlas.data.mapper.toBenchmarkBoards
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.data.model.BenchmarkSelection
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

interface BenchmarkRepository {
    /** 只读调用可跳过旧缓存的评测关联修复。 */
    fun observeBoards(reconcileBenchmarks: Boolean = true): Flow<List<BenchmarkBoard>>

    fun observeOverview(requested: Flow<Boolean>): Flow<List<BenchmarkBoard>> =
        observeBoards().readWhenRequested(requested)

    fun observeLeaderboard(boardId: String): Flow<BenchmarkBoard?> =
        observeBoards().map { boards -> boards.find { it.id == boardId } }
}

class RoomBenchmarkRepository @Inject constructor(
    private val database: CatalogDatabase,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val selection: BenchmarkSelection = BenchmarkSelection.Unspecified,
) : BenchmarkRepository {
    private val dao get() = database.catalogDao()

    override fun observeOverview(requested: Flow<Boolean>) = combine(
        database.observeCatalogRead(
            requested, "benchmark_definitions", "benchmark_scores", "models",
        ) { dao.readBenchmarkRankings().toBenchmarkBoards(limit = 3) },
        selection.selectedIds,
    ) { boards, selectedIds -> boards.selectBenchmarks(selectedIds) }
        .onStart { database.prepareBenchmarkReads() }
        .distinctUntilChanged().flowOn(ioDispatcher)

    override fun observeLeaderboard(boardId: String): Flow<BenchmarkBoard?> {
        // 榜单 ID 以长度为前缀，定义 ID 本身可包含分隔符。
        val length = boardId.substringBefore(':').toIntOrNull()
        val definitionId = boardId.substringAfter(':', "").take(length?.coerceAtLeast(0) ?: 0)
        return combine(
            dao.observeBenchmarkRanking(definitionId),
            selection.selectedIds,
        ) { record, selectedIds ->
            record?.takeIf { it.definition.benchmarkBoardId() == boardId }
                ?.takeIf { selectedIds.isEmpty() || it.definition.id in selectedIds }
                ?.let { listOf(it).toBenchmarkBoards(includeConfigurations = true).single() }
        }
            .onStart { database.prepareBenchmarkReads() }
            .distinctUntilChanged().flowOn(ioDispatcher)
    }

    override fun observeBoards(reconcileBenchmarks: Boolean) = dao.observeBenchmarkRankings().map { it.toBenchmarkBoards() }
        .onStart { if (reconcileBenchmarks) dao.reconcileUnspecifiedBenchmarkScores() }
        .distinctUntilChanged().flowOn(ioDispatcher)
}
