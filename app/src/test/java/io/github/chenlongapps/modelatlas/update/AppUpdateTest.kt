package io.github.chenlongapps.modelatlas.update

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import java.io.IOException
import java.time.Clock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.HttpException

@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdateTest {
    @get:Rule val folder = TemporaryFolder()
    private val device = Device("app", 5, 33, listOf("arm64-v8a"), "2.0.0")
    private val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val release = AppRelease(6, "1.0.0", 3, hash, "2026-02-01T00:00:00Z", "Notes")
    private val manifest = UpdateManifest("app", 6, release.name, 33, device.abis, "ModelAtlas-v1.0.0.apk", 3, hash)
    private val apk = ReleaseAsset(manifest.apk, 3, "uploaded", "sha256:$hash", release.url)
    private val json = ReleaseAsset("update.json", 200, "uploaded", null, release.url.substringBeforeLast('/') + "/update.json")
    private val latest = GitHubRelease("v1.0.0", false, false, release.published, release.notes, listOf(apk, json))

    private fun fetch(info: UpdateManifest = manifest, result: GitHubRelease = latest) = runBlocking {
        GitHubProvider(object : GitHubReleaseApi {
            override suspend fun latest() = result
            override suspend fun manifest(url: String) = info.also { assertEquals(json.url, url) }
        }, device).latest()
    }

    @Test fun comparesCodesEvenWhenVersionNamesSortDifferently() {
        assertEquals(release, fetch())
        assertNull(fetch(manifest.copy(versionCode = 5)))
        assertNull(fetch(manifest.copy(versionCode = 4)))
    }

    @Test fun skipsDraftPrereleaseAndIncompatibleBuilds() {
        assertNull(fetch(result = latest.copy(draft = true)))
        assertNull(fetch(result = latest.copy(prerelease = true)))
        assertNull(fetch(manifest.copy(minSdk = 34)))
        assertNull(fetch(manifest.copy(abis = listOf("x86"))))
    }

    @Test fun rejectsWrongDigestHostAndMissingAssets() {
        assertThrows(IllegalArgumentException::class.java) { fetch(manifest.copy(sha256 = "0".repeat(64))) }
        assertThrows(IllegalArgumentException::class.java) {
            fetch(result = latest.copy(assets = listOf(apk, json.copy(url = "http://example.org"))))
        }
        assertThrows(NoSuchElementException::class.java) { fetch(result = latest.copy(assets = emptyList())) }
    }

    private fun client(status: Int, body: String) = OkHttpClient.Builder().addInterceptor {
        Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).message("test")
            .code(status).body(body.toResponseBody()).build()
    }.build()

    @Test fun parsesGitHubAndWorkflowPayloadsWithoutCredentials() {
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.header("Authorization") == null)
            requests.add(request.url.toString())
            val payload = if (request.url.host == "api.github.com") {
                """{"tag_name":"v1.0.0","draft":false,"prerelease":false,"body":"Notes","extra":true,
                    "published_at":"${release.published}","assets":[
                    {"name":"update.json","size":201,"state":"uploaded","browser_download_url":"${json.url}"},
                    {"name":"${apk.name}","size":3,"state":"uploaded","digest":"sha256:$hash",
                     "browser_download_url":"${apk.url}"}]}"""
            } else {
                """{"packageName":"app","versionCode":6,"versionName":"1.0.0","minSdk":33,
                    "abis":["arm64-v8a"],"size":3,"sha256":"$hash","apk":"${apk.name}"}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("ok")
                .code(200).body(payload.toResponseBody()).build()
        }.build()
        assertEquals(release, runBlocking { GitHubProvider(client, device).latest() })
        assertEquals(listOf("https://api.github.com/repos/chenlongapps/model-atlas-android/releases/latest", json.url), requests)
    }

    @Test fun reportsRateLimitServerFailureAndMalformedJson() {
        for (code in listOf(403, 429, 503)) {
            val error = assertThrows(HttpException::class.java) {
                runBlocking { GitHubProvider(client(code, ""), device).latest() }
            }
            assertEquals(code, error.code())
        }
        assertThrows(kotlinx.serialization.SerializationException::class.java) {
            runBlocking { GitHubProvider(client(200, "{"), device).latest() }
        }
    }

    @Test fun streamsBoundedBytesAndDetectsDamage() {
        val file = folder.newFile()
        var bytes = 0L
        runBlocking {
            ApkDownloader(client(200, "abc")).download(release, file) { bytes = it }
            verifyDigest(file, release)
        }
        assertEquals(3L, bytes)
        file.writeText("xyz")
        assertThrows(IllegalArgumentException::class.java) { runBlocking { verifyDigest(file, release) } }
        for (bad in listOf("a", "abcd")) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { ApkDownloader(client(200, bad)).download(release, file) {} }
            }
        }
    }

    @Test fun requiresExactSignerSetPackageAndUpgrade() {
        fun check(pkg: String = "app", code: Long = 6, signers: Set<String> = setOf("a")) =
            verifyIdentity(device, release.copy(code = code), pkg, code, release.name, setOf("a"), signers)
        check()
        assertThrows(IllegalArgumentException::class.java) { check("other") }
        assertThrows(IllegalArgumentException::class.java) { check(code = 5) }
        assertThrows(IllegalArgumentException::class.java) { check(signers = setOf("a", "b")) }
        assertThrows(IllegalArgumentException::class.java) { check(signers = setOf("b")) }
        assertThrows(IllegalArgumentException::class.java) { check(signers = emptySet()) }
    }

    private val store = object : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
    private var checks = 0
    private var downloads = 0
    private var offline = false
    private var corrupt = false
    private val repository = AppUpdateRepository(
        { folder.root }, { device },
        { UpdateProvider { checks++; if (offline) throw IOException() else release } },
        { _, file, progress ->
            file.writeText(if (corrupt) "bad" else "abc")
            progress(2)
            when (++downloads) {
                1 -> awaitCancellation()
                2 -> throw IOException()
            }
        }, ::verifyDigest,
    )

    private fun scenario(block: TestScope.(manager: () -> AppUpdateManager) -> Unit) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            block { AppUpdateManager(repository, store, Clock.systemUTC(), dispatcher) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun singleFlightCooldownAndSnoozeSurviveRecreation() = scenario { create ->
        val manager = create()
        manager.start()
        manager.checkNow()
        manager.start()
        runCurrent()
        assertEquals(1, checks)
        assertTrue(manager.state.value.badge)
        manager.later()
        runCurrent()
        val next = create()
        next.start()
        runCurrent()
        assertEquals(1, checks)
        assertEquals(release, next.state.value.release)
        assertFalse(next.state.value.badge)
        next.checkNow()
        runCurrent()
        assertEquals(2, checks)
        advanceTimeBy(DAY + 1)
        assertTrue(next.state.value.badge)
        assertFalse(recent(DAY, 0))
        assertFalse(recent(0, 1))
    }

    @Test fun silentStartupFailureAndExplicitManualFailure() = scenario { create ->
        offline = true
        val manager = create()
        manager.start()
        runCurrent()
        assertEquals(Stage.Idle, manager.state.value.stage)
        manager.checkNow()
        runCurrent()
        assertEquals(Stage.CheckFailed, manager.state.value.stage)
        assertNull(manager.installFile())
    }

    @Test fun cancelRetryValidationPermissionAndCacheRecovery() = scenario { create ->
        val manager = create()
        manager.start()
        runCurrent()
        manager.download()
        manager.download()
        runCurrent()
        assertEquals(1, downloads)
        assertEquals(2L, manager.state.value.bytes)
        manager.cancel()
        runCurrent()
        assertEquals(Stage.Available, manager.state.value.stage)
        assertTrue(folder.root.listFiles()!!.isEmpty())
        manager.download()
        runCurrent()
        assertEquals(Stage.DownloadFailed, manager.state.value.stage)
        corrupt = true
        manager.download()
        runCurrent()
        assertEquals(Stage.Invalid, manager.state.value.stage)
        assertNull(manager.installFile())
        corrupt = false
        manager.download()
        runCurrent()
        assertEquals(Stage.ReadyToInstall, manager.state.value.stage)
        manager.installResult(Stage.PermissionDenied)
        assertEquals(Stage.PermissionDenied, manager.state.value.stage)
        val next = create()
        next.start()
        runCurrent()
        assertEquals(Stage.ReadyToInstall, next.state.value.stage)
        assertTrue(next.installFile()!!.delete())
        assertNull(next.installFile())
        assertEquals(Stage.Invalid, next.state.value.stage)
    }
}
