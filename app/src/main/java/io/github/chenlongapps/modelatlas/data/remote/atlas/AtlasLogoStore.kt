package io.github.chenlongapps.modelatlas.data.remote.atlas

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import okhttp3.OkHttpClient

/** 独立于目录事务。先恢复本机索引，再按到达顺序处理最新清单。 */
@Singleton
class AtlasLogoStore @Inject constructor(
    @ApplicationContext context: Context,
    client: OkHttpClient,
    @IoDispatcher dispatcher: CoroutineDispatcher,
) {
    private val updates = Channel<JsonElement>(Channel.CONFLATED)
    private val current = MutableStateFlow<LogoCatalog?>(null)
    internal val catalog = current.asStateFlow()

    init {
        CoroutineScope(SupervisorJob() + dispatcher).launch {
            val http = AtlasHttpSource(client)
            val cache = LogoIndexCache(File(context.noBackupFilesDir, "atlas-logos.json"))
            current.value = cache.restore()
            for (entry in updates) {
                cache.update(entry) { limit -> http.download(ATLAS_BASE_URL + "logos.json", limit) }
                    ?.let { current.value = it }
            }
        }
    }

    internal fun refresh(files: JsonElement?) {
        (files as? JsonObject)?.get("logos.json")?.let { updates.trySend(it) }
    }
}

private const val IndexLimit = 4 * 1024 * 1024

internal class LogoIndexCache(private val file: File) {
    private var digest: String? = null

    fun restore(): LogoCatalog = try {
        val bytes = file.inputStream().use { it.readAtlasBytes(IndexLimit) }
        LogoCatalog.parse(bytes).also { digest = bytes.sha256() }
    } catch (_: Exception) {
        LogoCatalog.Empty
    }

    suspend fun update(entry: JsonElement, download: suspend (Int) -> ByteArray): LogoCatalog? {
        try {
            val expected = AtlasJson.decodeFromJsonElement<AtlasFile>(entry)
            if (digest == expected.sha256) return null
            require(expected.size in 1L..IndexLimit.toLong() && logoDigest.matches(expected.sha256))
            val bytes = download(expected.size.toInt())
            require(bytes.size.toLong() == expected.size && bytes.sha256() == expected.sha256)
            val catalog = LogoCatalog.parse(bytes)
            val staging = File(file.parentFile, "${file.name}.tmp")
            staging.writeBytes(bytes)
            Files.move(staging.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            digest = expected.sha256
            return catalog
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 网络、格式、摘要或写入失败均保留上一份索引，下次目录刷新重试。
            return null
        }
    }
}
