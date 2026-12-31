package io.github.chenlongapps.modelatlas.data.remote.atlas

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.chenlongapps.modelatlas.data.model.BenchmarkSelection
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

internal const val ATLAS_BENCHMARK_SELECTION = "benchmark-selection.json"
internal const val ATLAS_SELECTION_LIMIT = 1024 * 1024

/** 精选配置只是展示范围，不改变已收录的成绩与定义；重复、空白或非文本数组整份忽略。 */
internal fun parseBenchmarkSelection(bytes: ByteArray): List<String> {
    val ids = decodeAtlasJson<List<String>>(bytes)
    require(ids.size <= 10_000)
    require(ids.all { it.isNotBlank() && it.length <= 200 })
    require(ids.distinct().size == ids.size)
    return ids
}

/**
 * 精选评测独立于发布清单和目录事务：内容是展示顺序，失败不阻断目录刷新。
 * 恢复顺序为先读本机缓存，再在目录刷新后重读远端。
 */
@Singleton
class AtlasBenchmarkSelectionStore @Inject constructor(
    @ApplicationContext context: Context,
    client: OkHttpClient,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : BenchmarkSelection {
    private val http = AtlasHttpSource(client)
    private val source = BenchmarkSelectionSource(
        BenchmarkSelectionCache(File(context.noBackupFilesDir, "atlas-benchmark-selection.json")),
    ) { http.download(ATLAS_BASE_URL + ATLAS_BENCHMARK_SELECTION, ATLAS_SELECTION_LIMIT) }
    private val current = MutableStateFlow(source.restore())

    override val selectedIds: StateFlow<List<String>> = current.asStateFlow()

    suspend fun refresh() = withContext(ioDispatcher) {
        source.refresh(current.value)?.let { current.value = it }
    }
}

/** 成功解析且与当前不同时写入缓存并返回新列表；网络、格式或写入失败保留当前列表。 */
internal class BenchmarkSelectionSource(
    private val cache: BenchmarkSelectionCache,
    private val download: suspend () -> ByteArray,
) {
    fun restore(): List<String> = cache.restore()

    suspend fun refresh(current: List<String>): List<String>? {
        val bytes = try {
            download()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
        val ids = try {
            parseBenchmarkSelection(bytes)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
        if (ids == current) return null
        cache.save(bytes)
        return ids
    }
}

internal class BenchmarkSelectionCache(private val file: File) {
    fun restore(): List<String> = try {
        file.inputStream().use { parseBenchmarkSelection(it.readAtlasBytes(ATLAS_SELECTION_LIMIT)) }
    } catch (_: Exception) {
        emptyList()
    }

    fun save(bytes: ByteArray) {
        try {
            val staging = File(file.parentFile, "${file.name}.tmp")
            staging.writeBytes(bytes)
            Files.move(staging.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            // 写入失败只影响下次启动的离线展示，本次仍按新列表显示。
        }
    }
}
