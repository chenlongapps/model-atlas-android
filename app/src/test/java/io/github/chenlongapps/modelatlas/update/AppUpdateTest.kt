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
    private val manifest = UpdateManifest(
        "app", 6, release.name, 33, device.abis, "ModelAtlas-v1.0.0.apk", 3, hash,
        requireNotNull(release.published), release.notes,
    )

    private fun fetch(info: UpdateManifest = manifest) = runBlocking {
        PagesUpdateProvider(client(200, kotlinx.serialization.json.Json.encodeToString(info)), device).latest()
    }

    @Test fun comparesCodesEvenWhenVersionNamesSortDifferently() {
        assertEquals(release, fetch())
        assertNull(fetch(manifest.copy(versionCode = 5)))
        assertNull(fetch(manifest.copy(versionCode = 4)))
    }

    @Test fun skipsIncompatibleBuilds() {
        assertNull(fetch(manifest.copy(minSdk = 34)))
        assertNull(fetch(manifest.copy(abis = listOf("x86"))))
    }

    @Test fun rejectsInvalidManifestFieldsAndOversize() {
        for (bad in listOf(
            manifest.copy(sha256 = "xyz"), manifest.copy(packageName = "other"),
            manifest.copy(versionName = "1.0.0-beta"), manifest.copy(apk = "other.apk"),
            manifest.copy(size = MAX_APK_BYTES + 1), manifest.copy(versionCode = 0),
            manifest.copy(notes = "a".repeat(256 * 1024)),
        )) assertThrows(IllegalArgumentException::class.java) { fetch(bad) }
        assertThrows(java.time.format.DateTimeParseException::class.java) { fetch(manifest.copy(published = "")) }
    }

    private fun client(status: Int, body: String) = OkHttpClient.Builder().addInterceptor {
        Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).message("test")
            .code(status).body(body.toResponseBody()).build()
    }.build()

    @Test fun checksOnlyPagesAndBuildsFixedReleaseDownloadUrl() {
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.header("Authorization") == null)
            requests.add(request.url.toString())
            val payload = """{"packageName":"app","versionCode":6,"versionName":"1.0.0","minSdk":33,
                "abis":["arm64-v8a"],"size":3,"sha256":"$hash","apk":"${manifest.apk}",
                "published":"${release.published}","notes":"Notes","url":"https://example.org"}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("ok")
                .code(200).body(payload.toResponseBody()).build()
        }.build()
        val result = runBlocking { PagesUpdateProvider(client, device).latest() }
        assertEquals(release, result)
        assertEquals(listOf("https://chenlongapps.github.io/model-atlas-android/update.json"), requests)
        assertEquals("https://chenlongapps.github.io/model-atlas-android/ModelAtlas-v1.0.0.apk", result?.pagesUrl)
        assertEquals("https://github.com/chenlongapps/model-atlas-android/releases/download/v1.0.0/ModelAtlas-v1.0.0.apk", result?.releaseUrl)
    }

    @Test fun reportsUnavailablePagesAndMalformedJson() {
        for (code in listOf(302, 403, 429, 503)) {
            val error = assertThrows(HttpException::class.java) {
                runBlocking { PagesUpdateProvider(client(code, ""), device).latest() }
            }
            assertEquals(code, error.code())
        }
        assertThrows(kotlinx.serialization.SerializationException::class.java) {
            runBlocking { PagesUpdateProvider(client(200, "{"), device).latest() }
        }
    }

    @Test fun prefersPagesAndRetriesOnlyUnavailableSourcesOnce() = runBlocking {
        for (status in listOf(200, 404, 503, 0)) {
            val requests = mutableListOf<String>()
            val progress = mutableListOf<Long>()
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                requests.add(chain.request().url.toString())
                val code = if (requests.size == 1) status else 200
                if (code == 0) throw IOException("offline")
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("test")
                    .code(code).body("abc".toResponseBody()).build()
            }.build()
            val file = folder.newFile().apply { writeText("partial download") }
            ApkDownloader(client).download(release, file) { progress.add(it) }
            verifyDigest(file, release)
            if (status == 200) {
                assertEquals(listOf(release.pagesUrl), requests)
                assertEquals(listOf(3L), progress)
            } else {
                assertEquals(listOf(release.pagesUrl, release.releaseUrl), requests)
                assertEquals(listOf(0L, 3L), progress)
            }
        }
    }

    @Test fun neverFallsBackOnSizeMismatchOrLocalWriteFailure() {
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.add(chain.request().url.toString())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("ok")
                .code(200).body("abc".toResponseBody()).build()
        }.build()
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { ApkDownloader(client).download(release.copy(size = 4), folder.newFile()) {} }
        }
        assertThrows(IOException::class.java) {
            runBlocking { ApkDownloader(client).download(release, folder.root) {} }
        }
        assertEquals(listOf(release.pagesUrl, release.pagesUrl), requests)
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
        { UpdateProvider { checks++; if (offline) throw IOException() else available } },
        { _, file, progress ->
            file.writeText(if (corrupt) "bad" else "abc")
            progress(2)
            when (++downloads) {
                1 -> awaitCancellation()
                2 -> throw IOException()
            }
        }, ::verifyDigest,
    )

    private var available = release
    private var clock = Clock.systemUTC()

    private fun scenario(block: TestScope.(manager: () -> AppUpdateManager) -> Unit) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            block { AppUpdateManager(repository, store, clock, dispatcher) }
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
        assertEquals(CheckError.Network, manager.state.value.checkError)
        assertNull(manager.installFile())
    }

    @Test fun failedCheckRetriesAfterOneHourAndRestoresUndatedRelease() = scenario { create ->
        offline = true
        create().start()
        runCurrent()
        offline = false
        available = release.copy(published = null, notes = "")
        create().start()
        runCurrent()
        assertEquals(1, checks)
        clock = Clock.offset(clock, java.time.Duration.ofHours(1))
        create().start()
        runCurrent()
        val restored = create()
        restored.start()
        runCurrent()
        assertEquals(2, checks)
        assertEquals(available, restored.state.value.release)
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
