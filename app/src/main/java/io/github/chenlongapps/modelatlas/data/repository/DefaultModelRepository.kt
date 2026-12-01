package io.github.chenlongapps.modelatlas.data.repository

import io.github.chenlongapps.modelatlas.data.local.CatalogSnapshot
import io.github.chenlongapps.modelatlas.data.local.CatalogStore
import io.github.chenlongapps.modelatlas.data.mapper.CatalogMapper
import io.github.chenlongapps.modelatlas.data.mapper.mapAtlas
import io.github.chenlongapps.modelatlas.data.remote.atlas.AtlasDataSource
import io.github.chenlongapps.modelatlas.data.mapper.toModelSummaries
import io.github.chenlongapps.modelatlas.data.mapper.toModelDetail
import io.github.chenlongapps.modelatlas.data.remote.ModelsDevApi
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import java.io.IOException
import java.time.Clock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import retrofit2.HttpException

class CatalogRateLimitException(val retryAtEpochMillis: Long, cause: Throwable? = null) :
    IOException("Catalog request throttled", cause)

@Singleton
class DefaultModelRepository @Inject constructor(
    private val api: ModelsDevApi,
    private val store: CatalogStore,
    private val mapper: CatalogMapper,
    private val clock: Clock,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val atlas: AtlasDataSource,
) : ModelRepository {
    private val refreshMutex = Mutex()
    private val refreshLock = Any()
    private var inFlightRefresh: CompletableDeferred<Boolean>? = null
    private var retryNotBefore = 0L

    override suspend fun hasLocalCatalog() = refreshMutex.withLock {
        withContext(ioDispatcher) {
            // 已提交的合法空发布也是可展示缓存，不能因零条记录阻断离线启动。
            if (store.hasCatalog() || store.readCatalog().release != null) return@withContext true
            val release = atlas.bundled() ?: return@withContext false
            coroutineContext.ensureActive()
            store.replaceCatalog(mapper.mapAtlas(release, emptyMap(), clock.millis(), clock.millis()))
            true
        }
    }

    override fun observeModels() = combine(
        store.observeModelRows(),
        store.observeOfferingPriceRows(),
    ) { rows, priceRows ->
        rows.toModelSummaries(priceRows.groupBy { it.canonicalModelId })
    }.flowOn(ioDispatcher)

    override fun observeModelDetail(id: String, reconcileBenchmarks: Boolean) =
        store.observeModelDetail(id, reconcileBenchmarks)
            .map { it?.toModelDetail() }
            .distinctUntilChanged()
            .flowOn(ioDispatcher)

    override fun observeCompareDetail(id: String, requested: Flow<Boolean>) =
        store.observeCompareDetail(id, requested)
            .map { it?.toModelDetail(forComparison = true) }
            .distinctUntilChanged()
            .flowOn(ioDispatcher)

    override suspend fun refresh(): Boolean {
        // 模型启动同步、评测下拉和 Debug 操作共享在途结果，不排队重复联网。
        // 请求仍属于发起者的协程；等待者取消不会中断发起者，发起者取消则共同结束。
        val (request, owner) = synchronized(refreshLock) {
            inFlightRefresh?.let { it to false }
                ?: (CompletableDeferred<Boolean>().also { inFlightRefresh = it } to true)
        }
        if (!owner) return request.await()
        try {
            val changed = refreshMutex.withLock {
                withContext(ioDispatcher) {
                    val snapshot = fetchCatalog()
                    val changed = !snapshot.hasSameContentAs(store.readCatalog())
                    if (changed) store.replaceCatalog(snapshot)
                    changed
                }
            }
            request.complete(changed)
            return changed
        } catch (error: Throwable) {
            request.completeExceptionally(error)
            throw error
        } finally {
            synchronized(refreshLock) { if (inFlightRefresh === request) inFlightRefresh = null }
        }
    }

    private suspend fun fetchCatalog(): CatalogSnapshot {
        if (clock.millis() < retryNotBefore) throw CatalogRateLimitException(retryNotBefore)
        try {
            return withContext(ioDispatcher) {
                val models = async { atlas.fetch() to clock.millis() }
                val providers = async { api.getProviders() to clock.millis() }
                val (modelData, modelsFetchedAt) = models.await()
                val (providerData, providersFetchedAt) = providers.await()
                coroutineContext.ensureActive()
                mapper.mapAtlas(modelData, providerData, modelsFetchedAt, providersFetchedAt)
            }
        } catch (error: HttpException) {
            if (error.code() == 429 || error.code() == 503) {
                val now = clock.millis()
                val header = error.response()?.headers()?.get("Retry-After")
                val retryAt = header?.toLongOrNull()?.takeIf { it >= 0 }
                    ?.coerceAtMost((Long.MAX_VALUE - now) / 1_000)?.let { now + it * 1_000 }
                    ?: header?.let {
                        runCatching { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
                            .getOrNull()
                    }
                retryNotBefore = maxOf(now, retryAt ?: (now + 60_000))
                throw CatalogRateLimitException(retryNotBefore, error)
            }
            throw error
        }
    }
}
