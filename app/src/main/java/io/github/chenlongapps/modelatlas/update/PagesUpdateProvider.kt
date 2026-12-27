package io.github.chenlongapps.modelatlas.update

import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Streaming

internal fun interface UpdateProvider {
    suspend fun latest(): AppRelease?
}

private const val PAGES = "https://chenlongapps.github.io/model-atlas-android/"

@Serializable
internal data class AppRelease(
    val code: Long,
    val name: String,
    val size: Long,
    val sha256: String,
    val published: String?,
    val notes: String,
) {
    val pagesUrl get() = "${PAGES}ModelAtlas-v$name.apk"
    val releaseUrl get() = "https://github.com/chenlongapps/model-atlas-android/releases/download/v$name/ModelAtlas-v$name.apk"
}

internal interface PagesApi {
    @Streaming
    @GET("update.json")
    suspend fun manifest(): ResponseBody
}

@Serializable
internal data class UpdateManifest(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val minSdk: Int,
    val abis: List<String>,
    val apk: String,
    val size: Long,
    val sha256: String,
    val published: String,
    val notes: String,
)

internal data class Device(val packageName: String, val code: Long, val sdk: Int, val abis: List<String>, val version: String) {
    fun supports(minSdk: Int, native: Collection<String>) =
        minSdk in 1..sdk && (native.isEmpty() || native.any { it in abis })
}

internal val stableName = Regex("""\d+\.\d+\.\d+""")
internal val shaPattern = Regex("[0-9a-f]{64}")
internal const val MAX_APK_BYTES = 512L * 1024 * 1024

internal fun releaseDownloadClient(client: OkHttpClient): OkHttpClient = client.newBuilder()
    .followSslRedirects(false)
    .addNetworkInterceptor { chain ->
        val url = chain.request().url
        if (!url.isHttps || url.port != 443 || url.host !in setOf(
                "github.com", "release-assets.githubusercontent.com",
                "objects.githubusercontent.com", "github-releases.githubusercontent.com",
            )
        ) throw java.io.IOException("Unexpected update host")
        chain.proceed(chain.request())
    }.build()

private val releaseJson = Json { ignoreUnknownKeys = true }

internal class PagesUpdateProvider(client: OkHttpClient, private val device: Device) : UpdateProvider {
    private val api = Retrofit.Builder().baseUrl(PAGES)
        .client(client.newBuilder().followRedirects(false).callTimeout(30, TimeUnit.SECONDS).build())
        .build().create(PagesApi::class.java)

    override suspend fun latest(): AppRelease? {
        val manifest = api.manifest().use {
            require(!it.source().request(256 * 1024L + 1))
            releaseJson.decodeFromString<UpdateManifest>(it.string())
        }
        with(manifest) {
            require(packageName == device.packageName && stableName.matches(versionName))
            require(apk == "ModelAtlas-v$versionName.apk" && size in 1..MAX_APK_BYTES)
            require(shaPattern.matches(sha256) && versionCode > 0)
            val timestamp = Instant.parse(published)
            if (versionCode <= device.code || !device.supports(minSdk, abis)) return null
            return AppRelease(versionCode, versionName, size, sha256, timestamp.toString(), notes)
        }
    }
}
