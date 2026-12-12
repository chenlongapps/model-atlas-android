package io.github.chenlongapps.modelatlas.update

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.ByteString.Companion.toByteString

internal class ApkDownloader(client: OkHttpClient) {
    private val http = client.newBuilder().callTimeout(15, TimeUnit.MINUTES).build()

    suspend fun download(release: AppRelease, file: File, progress: (Long) -> Unit) =
        suspendCancellableCoroutine { continuation ->
            val call = http.newCall(Request.Builder().url(release.url).build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use {
                            require(it.code == 200)
                            val length = it.body.contentLength()
                            require(length == -1L || length == release.size)
                            it.body.byteStream().use { input ->
                                // 取消时管理器立即删除占位文件，迟到的回调不能重新创建它。
                                Files.newOutputStream(file.toPath(), StandardOpenOption.WRITE).use { output ->
                                    val buffer = ByteArray(64 * 1024)
                                    var count = 0L
                                    while (true) {
                                        continuation.context.ensureActive()
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        count += read
                                        require(count <= release.size)
                                        output.write(buffer, 0, read)
                                        progress(count)
                                    }
                                    require(count == release.size)
                                }
                            }
                        }
                        continuation.resume(Unit)
                    } catch (failure: Exception) {
                        continuation.resumeWithException(failure)
                    }
                }
            })
        }
}

internal suspend fun verifyDigest(file: File, release: AppRelease) {
    require(file.length() == release.size)
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    require(digest.digest().toByteString().hex() == release.sha256)
}

internal fun verifyIdentity(
    device: Device, release: AppRelease, packageName: String, code: Long, name: String?,
    installed: Set<String>, candidate: Set<String>,
) {
    require(packageName == device.packageName && code == release.code && code > device.code && name == release.name)
    // 本项目固定发布证书。拒绝空签名、部分匹配和未经审核的换钥。
    require(installed.isNotEmpty() && installed == candidate)
}

internal class ApkVerifier(private val pm: PackageManager, private val device: Device) {
    suspend fun verify(file: File, release: AppRelease) {
        verifyDigest(file, release)
        val flags = PackageManager.PackageInfoFlags.of(
            PackageManager.GET_SIGNING_CERTIFICATES.toLong() or PackageManager.GET_CONFIGURATIONS.toLong(),
        )
        val apk = requireNotNull(pm.getPackageArchiveInfo(file.path, flags))
        val current = pm.getPackageInfo(device.packageName, flags)
        fun PackageInfo.signers() = signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
        verifyIdentity(device, release, apk.packageName, apk.longVersionCode, apk.versionName, current.signers(), apk.signers())
        val app = requireNotNull(apk.applicationInfo)
        require(app.flags and (ApplicationInfo.FLAG_DEBUGGABLE or ApplicationInfo.FLAG_TEST_ONLY) == 0)
        require(apk.splitNames.isNullOrEmpty())
        val native = ZipFile(file).use { zip ->
            zip.entries().asSequence().map { it.name }
                .filter { it.startsWith("lib/") && it.endsWith(".so") }
                .map { it.substringAfter('/').substringBefore('/') }.toSet()
        }
        require(device.supports(app.minSdkVersion, native))
        for (feature in apk.reqFeatures.orEmpty()) {
            if (feature.flags and android.content.pm.FeatureInfo.FLAG_REQUIRED != 0) {
                require(feature.name != null && pm.hasSystemFeature(feature.name, feature.version))
            }
        }
    }
}
