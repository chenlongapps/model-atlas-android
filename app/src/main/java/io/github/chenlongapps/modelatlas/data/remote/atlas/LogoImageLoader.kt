package io.github.chenlongapps.modelatlas.data.remote.atlas

import android.content.Context
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.decode.BlackholeDecoder
import coil3.disk.DiskCache
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.serviceLoaderEnabled
import coil3.svg.SvgDecoder
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Path.Companion.toOkioPath

@OptIn(ExperimentalCoilApi::class)
internal fun LogoImage.request(context: Context, pixels: Int, diskOnly: Boolean = false): ImageRequest =
    ImageRequest.Builder(context)
        .data("$ATLAS_BASE_URL$path?sha256=$sha256")
        .memoryCacheKey("$sha256:$pixels")
        .diskCacheKey(sha256)
        .size(pixels)
        .apply {
            if (diskOnly) {
                // 保留相同请求键，让进入视口的请求等待下载完成，再从磁盘正常解码。
                memoryCachePolicy(CachePolicy.DISABLED)
                decoderFactory(BlackholeDecoder.Factory())
            }
        }
        .build()

internal fun logoImageLoader(context: Context, client: OkHttpClient, directory: File? = null): ImageLoader =
    ImageLoader.Builder(context)
        .serviceLoaderEnabled(false)
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.10).build() }
        .diskCache {
            DiskCache.Builder()
                .directory((directory ?: File(context.cacheDir, "atlas-logos")).toOkioPath())
                .maxSizeBytes(32L * 1024 * 1024)
                .build()
        }
        .components {
            add(SharedLogoRequests())
            add(OkHttpNetworkFetcherFactory(callFactory = { logoClient(client) }))
            add(SvgDecoder.Factory())
        }
        .build()

/** 同一帧的多张卡片可能共用一张图。等首个请求解码并写入内存后再查缓存，取消时允许接手。 */
private class SharedLogoRequests : Interceptor {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<ErrorResult?>>()

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val key = chain.request.memoryCacheKey ?: return chain.proceed()
        val done = CompletableDeferred<ErrorResult?>()
        while (true) {
            val other = pending.putIfAbsent(key, done) ?: break
            other.await()?.let { return it.copy(request = chain.request) }
        }
        var failure: ErrorResult? = null
        return try {
            chain.proceed().also { failure = it as? ErrorResult }
        } finally {
            pending.remove(key)
            done.complete(failure)
        }
    }
}

/** 阻止 CDN 的旧内容、错误页或发布过程中的 404 被长期缓存到新指纹下。 */
internal fun logoClient(client: OkHttpClient) = client.newBuilder()
    .followRedirects(false)
    .followSslRedirects(false)
    .addInterceptor { chain ->
        val request = chain.request()
        val expected = request.url.queryParameter("sha256")
        if (expected == null) return@addInterceptor chain.proceed(request)
        chain.proceed(request).use { response ->
            if (!response.isSuccessful) throw IOException("Logo HTTP ${response.code}")
            val body = response.body
            val bytes = try {
                body.byteStream().readAtlasBytes(2 * 1024 * 1024)
            } catch (error: IllegalArgumentException) {
                throw IOException(error)
            }
            if (bytes.sha256() != expected) throw IOException("Logo checksum mismatch")
            response.newBuilder().body(bytes.toResponseBody(body.contentType())).build()
        }
    }
    .build()
