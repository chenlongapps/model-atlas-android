package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import coil3.imageLoader
import io.github.chenlongapps.modelatlas.data.remote.atlas.LogoAsset
import io.github.chenlongapps.modelatlas.data.remote.atlas.LogoImage
import io.github.chenlongapps.modelatlas.data.remote.atlas.request
import io.github.chenlongapps.modelatlas.ui.components.LocalLogoCatalog
import io.github.chenlongapps.modelatlas.ui.components.LocalLogoImageLoader
import io.github.chenlongapps.modelatlas.ui.components.logoPixels
import io.github.chenlongapps.modelatlas.ui.components.useDarkLogo
import kotlinx.coroutines.launch

private const val ParallelDownloads = 3
private const val DecodeAhead = 12

@Composable
internal fun CatalogLogoPrefetch(entries: List<CatalogEntry>, state: LazyListState) {
    val catalog = LocalLogoCatalog.current ?: return
    val context = LocalContext.current
    val loader = LocalLogoImageLoader.current ?: context.imageLoader
    val useDark = useDarkLogo()
    val pixels = logoPixels()
    LaunchedEffect(entries, state, catalog, useDark, pixels, loader) {
        fun LogoAsset.image() = if (useDark) dark else light
        val indices = entries.withIndex().associate { "model:${it.value.id}" to it.index }
        val models = entries.map { catalog.model(it.id)?.image() }
        val others = (catalog.providers.values + catalog.benchmarks.values).mapNotNull { it?.image() }
        val queue = LogoPrefetchQueue(models, others)
        // 队列只在主线程调度。滚动仅改变下一次取图顺序，保留在途下载。
        var running = 0
        snapshotFlow {
            state.layoutInfo.visibleItemsInfo.firstNotNullOfOrNull { indices[it.key] } ?: 0
        }.collect { first ->
            queue.moveTo(first)
            repeat(ParallelDownloads - running) {
                running++
                launch {
                    try {
                        while (true) {
                            val (image, diskOnly) = queue.next() ?: break
                            loader.execute(image.request(context, pixels, diskOnly))
                        }
                    } finally {
                        running--
                    }
                }
            }
        }
    }
}

internal class LogoPrefetchQueue(
    private val models: List<LogoImage?>,
    private val others: List<LogoImage>,
) {
    private val requested = mutableSetOf<String>()
    private val decoded = mutableSetOf<String>()
    private var first = 0
    private var cursor = 0
    private var exhausted = false

    fun moveTo(index: Int) {
        first = index
        cursor = 0
        // 离开预解码范围后允许回滚时重新预热已被 LRU 淘汰的图片。
        decoded.retainAll(models.subList(first, minOf(first + DecodeAhead, models.size))
            .mapNotNull { it?.sha256 }.toSet())
    }

    fun next(): Pair<LogoImage, Boolean>? {
        val near = minOf(DecodeAhead, models.size - first)
        val limit = if (exhausted) near else models.size + others.size
        while (cursor < limit) {
            val offset = cursor++
            val image = if (offset < models.size) models[(first + offset) % models.size] ?: continue
                else others[offset - models.size]
            val fresh = requested.add(image.sha256)
            if (offset < near) {
                if (decoded.add(image.sha256)) return image to false
            } else if (fresh) {
                return image to true
            }
        }
        exhausted = true
        return null
    }
}
