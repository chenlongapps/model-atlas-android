package io.github.chenlongapps.modelatlas.data.local

import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll

interface CatalogStore {
    suspend fun hasCatalog(): Boolean
    suspend fun readCatalog(): CatalogSnapshot
    fun observeModelRows(): Flow<List<ModelListRow>>
    fun observeOfferingPriceRows(): Flow<List<ModelOfferingPriceRow>>
    fun observeModelDetail(id: String, reconcileBenchmarks: Boolean = true): Flow<ModelDetailRecord?>
    fun observeCompareDetail(id: String, requested: Flow<Boolean>): Flow<ModelDetailRecord?> =
        observeModelDetail(id).readWhenRequested(requested)
    suspend fun replaceCatalog(snapshot: CatalogSnapshot)
}

class RoomCatalogStore @Inject constructor(private val database: CatalogDatabase) : CatalogStore {
    private val dao get() = database.catalogDao()

    override suspend fun hasCatalog() = dao.hasCatalog()
    override suspend fun readCatalog() = dao.readCatalog()
    override fun observeModelRows() = dao.observeModelRows()
    override fun observeOfferingPriceRows() = dao.observeOfferingPriceRows()
    override fun observeModelDetail(id: String, reconcileBenchmarks: Boolean) = flow {
        if (reconcileBenchmarks) dao.reconcileUnspecifiedBenchmarkScores()
        emitAll(dao.observeModelDetail(id))
    }

    override fun observeCompareDetail(id: String, requested: Flow<Boolean>) = flow {
        database.prepareBenchmarkReads()
        emitAll(database.observeCatalogRead(requested,
            "models", "model_offerings", "providers", "benchmark_scores", "benchmark_definitions",
        ) { dao.readModelDetail(id) })
    }

    override suspend fun replaceCatalog(snapshot: CatalogSnapshot) = dao.replaceCatalog(snapshot)
}
