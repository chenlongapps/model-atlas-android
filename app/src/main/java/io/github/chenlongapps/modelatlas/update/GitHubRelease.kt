package io.github.chenlongapps.modelatlas.update

import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Url

internal fun interface UpdateProvider {
    suspend fun latest(): AppRelease?
}

@Serializable
internal data class AppRelease(
    val code: Long,
    val name: String,
    val size: Long,
    val sha256: String,
    val published: String,
    val notes: String,
) {
    val url get() = "${releaseBase("v$name")}/ModelAtlas-v$name.apk"
}

internal interface GitHubReleaseApi {
    @GET("repos/chenlongapps/model-atlas-android/releases/latest")
    suspend fun latest(): GitHubRelease

    @GET
    suspend fun manifest(@Url url: String): UpdateManifest
}

@Serializable
internal data class GitHubRelease(
    @SerialName("tag_name") val tag: String,
    val draft: Boolean,
    val prerelease: Boolean,
    @SerialName("published_at") val published: String?,
    val body: String? = null,
    val assets: List<ReleaseAsset>,
)

@Serializable
internal data class ReleaseAsset(
    val name: String,
    val size: Long,
    val state: String,
    val digest: String? = null,
    @SerialName("browser_download_url") val url: String,
)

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
)

internal data class Device(val packageName: String, val code: Long, val sdk: Int, val abis: List<String>, val version: String) {
    fun supports(minSdk: Int, native: Collection<String>) =
        minSdk in 1..sdk && (native.isEmpty() || native.any { it in abis })
}

private fun releaseBase(tag: String) =
    "https://github.com/chenlongapps/model-atlas-android/releases/download/$tag"

internal val stableName = Regex("""\d+\.\d+\.\d+""")
internal val shaPattern = Regex("[0-9a-f]{64}")
internal const val MAX_APK_BYTES = 512L * 1024 * 1024

internal fun updateClient(client: OkHttpClient): OkHttpClient = client.newBuilder()
    .followSslRedirects(false)
    .addNetworkInterceptor { chain ->
        val url = chain.request().url
        if (!url.isHttps || url.port != 443 || url.host !in setOf(
                "api.github.com", "github.com", "release-assets.githubusercontent.com",
                "objects.githubusercontent.com", "github-releases.githubusercontent.com",
            )
        ) throw java.io.IOException("Unexpected update host")
        chain.proceed(chain.request())
    }.build()

private val releaseJson = Json { ignoreUnknownKeys = true }

internal class GitHubProvider(private val api: GitHubReleaseApi, private val device: Device) : UpdateProvider {
    constructor(client: OkHttpClient, device: Device) : this(
        Retrofit.Builder().baseUrl("https://api.github.com/")
            .client(client.newBuilder().callTimeout(30, TimeUnit.SECONDS).build())
            .addConverterFactory(releaseJson.asConverterFactory("application/json".toMediaType()))
            .build().create(GitHubReleaseApi::class.java), device,
    )

    override suspend fun latest(): AppRelease? {
        val release = api.latest()
        if (release.draft || release.prerelease) return null
        val name = release.tag.removePrefix("v")
        require(release.tag == "v$name" && stableName.matches(name))
        fun asset(file: String) = release.assets.single { it.name == file }.also {
            require(it.state == "uploaded" && it.url == "${releaseBase(release.tag)}/$file")
        }
        val json = asset("update.json")
        require(json.size in 1..16384)
        val manifest = api.manifest(json.url)
        val apk = asset("ModelAtlas-${release.tag}.apk")
        require(manifest.packageName == device.packageName && manifest.versionName == name)
        require(manifest.apk == apk.name && manifest.size == apk.size && apk.size in 1..MAX_APK_BYTES)
        require(shaPattern.matches(manifest.sha256) && apk.digest == "sha256:${manifest.sha256}")
        require(manifest.versionCode > 0)
        if (manifest.versionCode <= device.code || !device.supports(manifest.minSdk, manifest.abis)) return null
        val published = Instant.parse(requireNotNull(release.published))
        return AppRelease(manifest.versionCode, name, apk.size, manifest.sha256, published.toString(), release.body.orEmpty())
    }
}
