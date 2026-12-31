package io.github.chenlongapps.modelatlas.data.local

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.platform.app.InstrumentationRegistry
import io.github.chenlongapps.modelatlas.data.local.entity.BenchmarkDefinitionEntity
import io.github.chenlongapps.modelatlas.data.local.entity.BenchmarkScoreEntity
import io.github.chenlongapps.modelatlas.data.local.entity.CatalogReleaseEntity
import io.github.chenlongapps.modelatlas.data.local.entity.ModelEntity
import io.github.chenlongapps.modelatlas.data.mapper.CatalogMapper
import io.github.chenlongapps.modelatlas.data.mapper.mapAtlas
import io.github.chenlongapps.modelatlas.data.model.LlmInclusionPolicy
import io.github.chenlongapps.modelatlas.data.model.BenchmarkSelection
import io.github.chenlongapps.modelatlas.data.repository.RoomBenchmarkRepository
import io.github.chenlongapps.modelatlas.testing.fixtureAtlasRelease
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class BenchmarkRankingDatabaseTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder<CatalogDatabase>(context).setDriver(AndroidSQLiteDriver()).build()
    private val dao = db.catalogDao()
    private val repo = RoomBenchmarkRepository(db, Dispatchers.IO)
    private val definition = BenchmarkDefinitionEntity("test", "Benchmark", "1", "accuracy", unit = "percent", higherIsBetter = true)
    private fun snapshot(version: String, value: Double) = CatalogSnapshot(
        models = listOf(ModelEntity("lab/a", "a", "Model $version", 1, type = "llm", inputModalities = listOf("text"))),
        providers = emptyList(), offerings = emptyList(), definitions = listOf(definition.copy(descriptionZhCn = "说明 $version")),
        scores = listOf(BenchmarkScoreEntity("score", "lab/a", "test", value, metric = "accuracy", unit = "percent",
            higherIsBetter = true, version = "1")),
        release = CatalogReleaseEntity(dataVersion = version, gitCommit = version, publishedAt = version),
    )
    @After fun close() = db.close()

    @Test fun readsIndependentCostsOnlyOnTheirOwnConfiguration() = runBlocking {
        val initial = snapshot("cost", 90.0)
        val best = initial.scores!!.single()
        val second = best.copy(id = "second", score = 87.0, cost = 2.0, costUnit = "USD/task",
            costSource = "https://example.org/cost")
        dao.replaceCatalog(initial.copy(scores = listOf(best, second)))
        val overview = repo.observeOverview(MutableStateFlow(true)).first().single()
        assertTrue(overview.otherResults.isEmpty())
        val full = repo.observeLeaderboard(overview.id).first()!!
        assertNull(full.rankings.single().cost)
        val cost = full.otherResults.getValue(best.modelId).single().cost!!
        assertEquals(2.0, cost.amount, 0.0)
        assertEquals("USD/task", cost.unit)
        assertEquals(second.costSource, cost.source)
    }

    @Test fun preloadedReadSkipsUnchangedActivationAndDefersInvalidatedQueryUntilRequested() = runBlocking<Unit> {
        dao.replaceCatalog(snapshot("initial", 10.0))
        val requested = MutableStateFlow(true)
        val results = Channel<BenchmarkRankingRecord>(Channel.UNLIMITED)
        val collector = launch {
            db.observeCatalogRead(requested, "benchmark_definitions", "benchmark_scores", "models") {
                dao.readBenchmarkRankings().single()
            }.collect { results.send(it) }
        }
        try {
            val initial = withTimeout(5_000) { results.receive() }
            assertEquals("Model initial", initial.scores.single().model?.name)
            requested.value = false
            assertNull(withTimeoutOrNull(200) { results.receive() })
            requested.value = true
            assertNull(withTimeoutOrNull(200) { results.receive() })

            requested.value = false
            dao.replaceCatalog(snapshot("current", 90.0))
            assertNull(withTimeoutOrNull(200) { results.receive() })
            requested.value = true
            val updated = withTimeout(5_000) { results.receive() }
            assertEquals("Model current", updated.scores.single().model?.name)
            assertEquals(90.0, updated.scores.single().score.score!!, 0.0)
        } finally {
            collector.cancelAndJoin()
        }
    }

    @Test fun selectedLeaderboardMatchesOverviewIdentityAndIncludesMoreResults() = runBlocking {
        val initial = snapshot("initial", 10.0)
        val sixModels = (1..6).map { initial.models.single().copy(id = "lab/$it") }
        val sixScores = sixModels.mapIndexed { index, model ->
            initial.scores!!.single().copy(id = "score-$index", modelId = model.id, score = index.toDouble())
        }
        dao.replaceCatalog(initial.copy(models = sixModels, scores = sixScores))
        val overview = repo.observeOverview(MutableStateFlow(true)).first().single()
        val full = repo.observeLeaderboard(overview.id).first()!!
        assertEquals(6, full.rankings.size)
        assertEquals(full.rankings.take(3), overview.rankings)
        assertNull(repo.observeLeaderboard(overview.id + "old").first())
    }

    @Test fun selectedBenchmarksFilterOverviewAndLeaderboardWithoutDroppingStoredScores() = runBlocking {
        val initial = snapshot("selection", 10.0)
        val other = definition.copy(id = "other", name = "Other")
        val otherScore = initial.scores!!.single().copy(id = "score-other", benchmarkId = "other", score = 20.0)
        dao.replaceCatalog(initial.copy(definitions = listOf(definition, other), scores = initial.scores + otherScore))
        val requested = MutableStateFlow(true)
        val selection = MutableStateFlow(listOf("other"))
        val repo = RoomBenchmarkRepository(db, Dispatchers.IO, object : BenchmarkSelection {
            override val selectedIds = selection
        })

        assertEquals(listOf("other"), repo.observeOverview(requested).first().map { it.benchmarkId })
        val all = RoomBenchmarkRepository(db, Dispatchers.IO).observeOverview(requested).first()
        assertEquals(listOf("test", "other"), all.map { it.benchmarkId })
        assertEquals(2, all.sumOf { it.rankings.size })
        assertNull(repo.observeLeaderboard(all.single { it.benchmarkId == "test" }.id).first())
        assertEquals("other", repo.observeLeaderboard(all.single { it.benchmarkId == "other" }.id).first()!!.benchmarkId)

        // 精选为空时回退全量，成绩仍按同一投影生成。
        selection.value = emptyList()
        assertEquals(listOf("test", "other"), repo.observeOverview(requested).first().map { it.benchmarkId })
    }

    @Test fun nestedTransactionReadsLatestIdentityScoresAndDefinitionsTogether() = runBlocking {
        dao.replaceCatalog(snapshot("first", 10.0))
        val first = repo.observeBoards().first().single()
        assertEquals("Model first", first.rankings.single().modelName)
        assertEquals("说明 first", first.descriptionZhCn)
        assertEquals(10.0, first.rankings.single().score!!, 0.0)
        val next = async {
            withTimeout(10_000) { repo.observeBoards().first { it.single().rankings.single().score == 80.0 }.single() }
        }
        dao.replaceCatalog(snapshot("second", 80.0))
        val second = next.await()
        assertEquals("Model second", second.rankings.single().modelName)
        assertEquals("说明 second", second.descriptionZhCn)
        assertEquals(listOf("text"), dao.observeBenchmarkRankings().first().single().scores.single().model!!.inputModalities)
    }

    @Test fun modelRemovalClearsRankingWithoutReusingHistoricalIdentity() = runBlocking {
        val initial = snapshot("first", 10.0)
        dao.replaceCatalog(initial)
        assertEquals(1, repo.observeBoards().first().single().rankings.size)
        dao.replaceCatalog(initial.copy(models = emptyList()))
        val board = repo.observeBoards().first().single()
        assertTrue(board.rankings.isEmpty())
    }

    @Test fun popularityUpdatesReorderBoardsAndMissingValuesClearPreviousPopularity() = runBlocking {
        val initial = snapshot("first", 10.0).let { s -> s.copy(
            definitions = listOf(definition.copy(name = "Zulu", popularity = 0.98),
                definition.copy(id = "other", name = "Alpha", popularity = 0.6)),
            scores = s.scores!! + s.scores.single().copy(id = "other-score", benchmarkId = "other"),
        ) }
        dao.replaceCatalog(initial)
        val first = repo.observeBoards().first()
        assertEquals(listOf("test", "other"), first.map { it.benchmarkId })
        assertTrue(initial.hasSameContentAs(dao.readCatalog()))
        val updated = initial.copy(definitions = initial.definitions!!.map {
            it.copy(popularity = if (it.id == "other") 1.0 else it.popularity)
        })
        assertFalse(initial.hasSameContentAs(updated))
        val next = async { withTimeout(10_000) { repo.observeBoards().first { it.first().benchmarkId == "other" } } }
        dao.replaceCatalog(updated)
        val second = next.await()
        assertEquals(listOf("other", "test"), second.map { it.benchmarkId })
        assertEquals(first.associate { it.id to it.rankings }, second.associate { it.id to it.rankings })
        dao.replaceCatalog(initial.copy(definitions = initial.definitions.map { it.copy(popularity = null) }))
        assertEquals(listOf("other", "test"), repo.observeBoards().first().map { it.benchmarkId })
        assertTrue(dao.readCatalog().definitions!!.all { it.popularity == null })
    }

    @Test fun fileReopenRetainsPopularityAndBoardOrderWithoutNetwork() = runBlocking {
        val name = "benchmark-popularity-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder<CatalogDatabase>(context, name).setDriver(AndroidSQLiteDriver()).build()
        val initial = snapshot("first", 10.0).copy(definitions = listOf(
            definition.copy(name = "Zulu", popularity = 0.98), definition.copy(id = "other", name = "Alpha", popularity = 0.0),
        ))
        try {
            open().let { fileDb -> try { fileDb.catalogDao().replaceCatalog(initial) } finally { fileDb.close() } }
            open().let { fileDb -> try {
                assertTrue(initial.hasSameContentAs(fileDb.catalogDao().readCatalog()))
                val boards = RoomBenchmarkRepository(fileDb, Dispatchers.IO).observeBoards().first()
                assertEquals(listOf("test", "other"), boards.map { it.benchmarkId })
                assertEquals(listOf(0.98, 0.0), boards.map { it.popularity })
            } finally { fileDb.close() } }
        } finally { context.deleteDatabase(name) }
    }

    private fun oldUnspecifiedSnapshot(): CatalogSnapshot {
        val initial = snapshot("cached", 10.0)
        val original = initial.scores!!.single().copy(id = "atlas:lab/a:000000", benchmarkId = "unmapped:old",
            name = definition.name, version = null, unit = null, higherIsBetter = null,
            variant = "no tools", harness = "runner", subset = "original subset", reasoningEffort = "high",
            sourceUrl = "https://example.org/result")
        return initial.copy(
            definitions = listOf(definition.copy(version = "unspecified"),
                definition.copy(id = "strict", name = "Versioned"),
                definition.copy(id = "ambiguous-a", name = "Ambiguous", version = "unspecified"),
                definition.copy(id = "ambiguous-b", name = "Ambiguous", version = "unspecified")),
            scores = listOf(original,
                original.copy(id = "atlas:lab/a:000001", version = "2", score = 30.0),
                original.copy(id = "atlas:lab/a:000002", version = "unspecified", score = 20.0),
                original.copy(id = "manual"),
                original.copy(id = "atlas:lab/a:000003", metric = "other"),
                original.copy(id = "atlas:lab/a:000004", name = "Versioned"),
                original.copy(id = "atlas:lab/a:000005", name = "Ambiguous")),
        )
    }

    @Test fun boardObservationRepairsOldCacheOfflineAndFileReopenRetainsRawVersions() = runBlocking {
        val name = "benchmark-unspecified-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder<CatalogDatabase>(context, name).setDriver(AndroidSQLiteDriver()).build()
        val initial = oldUnspecifiedSnapshot()
        try {
            open().let { fileDb -> try {
                fileDb.catalogDao().replaceCatalog(initial)
                fileDb.favoriteDao().add("lab/a", 123)
            } finally { fileDb.close() } }
            open().let { fileDb -> try {
                val fileDao = fileDb.catalogDao()
                assertTrue(initial.hasSameContentAs(fileDao.readCatalog()))
                val board = RoomBenchmarkRepository(fileDb, Dispatchers.IO).observeBoards().first().single { it.benchmarkId == "test" }
                assertEquals("unspecified", board.version)
                assertEquals(30.0, board.rankings.single().score!!, 0.0)
                val after = fileDao.readCatalog()
                assertEquals(initial.release, after.release)
                assertEquals(initial.models, after.models)
                val beforeById = initial.scores!!.associateBy { it.id }
                after.scores!!.forEach { score ->
                    val before = beforeById.getValue(score.id)
                    if (score.id in listOf("atlas:lab/a:000000", "atlas:lab/a:000001", "atlas:lab/a:000002")) {
                        assertEquals(before.copy(benchmarkId = "test", unit = "percent", higherIsBetter = true), score)
                    } else if (before.name == "Ambiguous") {
                        assertTrue(score.benchmarkId.startsWith("unmapped:"))
                        assertEquals(before.copy(benchmarkId = score.benchmarkId), score)
                    } else assertEquals(before, score)
                }
                fileDao.reconcileUnspecifiedBenchmarkScores()
                assertEquals(after, fileDao.readCatalog())
                assertEquals(123L, fileDb.favoriteDao().observeFavorite("lab/a").first()!!.favoritedAtEpochMillis)
            } finally { fileDb.close() } }
            open().let { fileDb -> try {
                val scores = fileDb.catalogDao().readCatalog().scores!!.associateBy { it.id }
                assertNull(scores.getValue("atlas:lab/a:000000").version)
                assertEquals("2", scores.getValue("atlas:lab/a:000001").version)
                assertEquals("test", scores.getValue("atlas:lab/a:000001").benchmarkId)
            } finally { fileDb.close() } }
        } finally { context.deleteDatabase(name) }
    }

    @Test fun readOnlyDetailObservationLeavesOldCatalogUntouched() = runBlocking {
        dao.replaceCatalog(oldUnspecifiedSnapshot())
        val before = dao.readCatalog()
        val detail = RoomCatalogStore(db).observeModelDetail("lab/a", reconcileBenchmarks = false).first()!!
        assertNull(detail.scores.single { it.score.id == "atlas:lab/a:000000" }.definition)
        assertEquals(before, dao.readCatalog())
    }

    @Test fun readOnlyBoardObservationLeavesOldCatalogUntouched() = runBlocking {
        val legacy = oldUnspecifiedSnapshot()
        val scores = requireNotNull(legacy.scores)
        val linked = scores.first().copy(
            id = "atlas:lab/a:000006", benchmarkId = "test", unit = "percent", higherIsBetter = true, score = 17.0,
        )
        dao.replaceCatalog(legacy.copy(scores = scores + linked))
        val before = dao.readCatalog()
        val board = repo.observeBoards(reconcileBenchmarks = false).first().single { it.benchmarkId == "test" }
        assertEquals(linked.id, board.rankings.single().scoreId)
        assertEquals(17.0, board.rankings.single().score!!, 0.0)
        assertEquals(before, dao.readCatalog())
    }

    @Test fun detailObservationRepairsOldCacheWithoutOpeningBenchmarkPage() = runBlocking {
        dao.replaceCatalog(oldUnspecifiedSnapshot())
        val detail = RoomCatalogStore(db).observeModelDetail("lab/a").first()!!
        val scores = detail.scores.associateBy { it.score.id }
        val missingVersion = scores.getValue("atlas:lab/a:000000")
        assertEquals("test", missingVersion.definition!!.id)
        assertNull(missingVersion.score.version)
        assertEquals("2", scores.getValue("atlas:lab/a:000001").score.version)
        assertNull(scores.getValue("manual").definition)
    }

    @Test fun realReleaseProducesOnlyMatchedLlmBoards() = runBlocking {
        val snapshot = CatalogMapper().mapAtlas(fixtureAtlasRelease(), emptyMap(), 1, 1)
        dao.replaceCatalog(snapshot)
        val boards = repo.observeBoards().first()
        assertEquals(11, boards.map { it.benchmarkId }.toSet().size)
        val models = snapshot.models.filter { LlmInclusionPolicy.includes(it.type, it.inputModalities, it.outputModalities) }.associateBy { it.id }
        val scores = snapshot.scores!!.associateBy { it.id }
        val definitions = requireNotNull(snapshot.definitions).associateBy { it.id }
        assertTrue(boards.sumOf { it.rankings.size } > 0)
        boards.forEach { board ->
            val definition = definitions.getValue(board.benchmarkId)
            assertEquals(definition.version, board.version)
            assertFalse(board.benchmarkId.startsWith("unmapped:"))
            assertEquals(board.rankings.size, board.rankings.map { it.modelId }.toSet().size)
            assertTrue(board.rankings.zipWithNext().all { (a, b) -> a.score!! >= b.score!! })
            board.rankings.forEach { entry ->
                assertTrue(entry.modelId in models)
                val source = scores.getValue(entry.scoreId)
                if (board.version != "unspecified") {
                    val acceptedVersions = definition.compatibleVersions.orEmpty() + definition.version
                    assertTrue("${source.version} is not an accepted version for ${definition.id}", source.version in acceptedVersions)
                }
                assertEquals(source.version, entry.version)
                assertEquals(source.sourceUrl, entry.source)
                assertEquals(source.sourceType, entry.sourceType)
                assertEquals(source.evaluatedAt, entry.date)
                assertEquals(source.score, entry.score)
                assertEquals(source.scoreText, entry.scoreText)
            }
        }
        assertEquals(84, boards.single { it.benchmarkId == "humanitys-last-exam" }.rankings.size)
        assertTrue(snapshot.hasSameContentAs(dao.readCatalog()))
    }
}
