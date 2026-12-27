package io.github.chenlongapps.modelatlas.update

import android.content.pm.PackageManager
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class PagesApkLiveSmokeTest {
    @Test fun downloadLatestSignedApkFromPages() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("liveUpdate") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val device = Device("io.github.chenlongapps.modelatlas", 0, Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS.toList(), "")
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor {
            requests.add(it.request().url.toString())
            it.proceed(it.request())
        }.build()
        val file = File.createTempFile("pages-test", ".apk", context.cacheDir)
        try {
            runBlocking {
                val release = requireNotNull(PagesUpdateProvider(client, device).latest())
                ApkDownloader(client).download(release, file) {}
                assertEquals(listOf("https://chenlongapps.github.io/model-atlas-android/update.json", release.pagesUrl), requests)
                verifyDigest(file, release)
                val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                val apk = requireNotNull(context.packageManager.getPackageArchiveInfo(file.path, flags))
                assertEquals(device.packageName, apk.packageName)
                assertEquals(release.name, apk.versionName)
                assertEquals(release.code, apk.longVersionCode)
                val signers = requireNotNull(apk.signingInfo).apkContentsSigners
                assertTrue(signers.isNotEmpty())
                args.getString("expectedSigner")?.let { expected ->
                    assertEquals(expected, signers.single().toByteArray().let {
                        java.security.MessageDigest.getInstance("SHA-256").digest(it).joinToString("") { b -> "%02x".format(b) }
                    })
                }
            }
        } finally {
            file.delete()
        }
    }
}
