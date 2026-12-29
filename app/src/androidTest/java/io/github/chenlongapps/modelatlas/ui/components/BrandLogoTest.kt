package io.github.chenlongapps.modelatlas.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.platform.app.InstrumentationRegistry
import coil3.decode.DataSource
import coil3.request.ErrorResult
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.chenlongapps.modelatlas.data.model.AppearanceSettings
import io.github.chenlongapps.modelatlas.data.model.ThemeColorSource
import io.github.chenlongapps.modelatlas.data.remote.atlas.*
import io.github.chenlongapps.modelatlas.ui.modeldetail.BenchmarkLogo
import io.github.chenlongapps.modelatlas.ui.modeldetail.ProviderLogo
import io.github.chenlongapps.modelatlas.ui.modellist.ModelLogo
import io.github.chenlongapps.modelatlas.ui.modellist.CatalogEntry
import io.github.chenlongapps.modelatlas.ui.modellist.CatalogLogoPrefetch
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class BrandLogoTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "logo-test-${System.nanoTime()}")
    private val calls = AtomicInteger()
    private val images = mutableMapOf<String, ByteArray>()
    @Volatile private var offline = false
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        calls.incrementAndGet()
        if (offline) throw IOException("offline")
        val request = chain.request()
        val key = request.url.queryParameter("sha256")
        val bytes = images[key] ?: throw IOException("missing")
        val type = if (request.url.encodedPath.endsWith(".svg")) "image/svg+xml" else "image/png"
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(bytes.toResponseBody(type.toMediaType())).build()
    }.build()
    private val loader = logoImageLoader(context, client, directory)

    @After fun close() {
        loader.shutdown()
        loader.diskCache?.shutdown()
        directory.deleteRecursively()
    }

    private fun svg(color: String): LogoImage {
        val bytes = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 20 20"><circle cx="10" cy="10" r="8" fill="$color"/></svg>""".toByteArray()
        images[bytes.sha256()] = bytes
        return LogoImage("logos/models/sample.svg", bytes.sha256(), color == "white")
    }

    @Test fun identicalContentSharesMemoryAndOfflineDiskWhileChangedBytesFetchAgain() = runBlocking {
        val original = svg("red")
        val request = original.request(context, 96)
        assertEquals(32L * 1024 * 1024, loader.diskCache?.maxSize)
        val results = List(5) { async { loader.execute(request) } }.awaitAll()
        assertTrue(results.all { it is SuccessResult })
        assertEquals(4, results.count { (it as SuccessResult).dataSource == DataSource.MEMORY_CACHE })
        assertEquals(1, calls.get())
        val alias = original.copy(path = "logos/organizations/alias.svg").request(context, 96)
        assertEquals(DataSource.MEMORY_CACHE, (loader.execute(alias) as SuccessResult).dataSource)
        loader.memoryCache!!.clear()
        offline = true
        assertEquals(DataSource.DISK, (loader.execute(alias) as SuccessResult).dataSource)
        assertEquals(1, calls.get())
        val updated = svg("blue").request(context, 96)
        assertTrue(loader.execute(updated) is ErrorResult)
        offline = false
        assertEquals(DataSource.NETWORK, (loader.execute(updated) as SuccessResult).dataSource)
        assertEquals(3, calls.get())
    }

    @Test fun idleCatalogWarmsNearbyModelsAndDownloadsDistantLogosWithoutRenderingRows() {
        val near = svg("red")
        val far = svg("blue")
        val provider = svg("green")
        val benchmark = svg("yellow")
        val index = LogoCatalog(mapOf("0" to LogoAsset(near), "29" to LogoAsset(far)), emptyMap(),
            mapOf("p" to LogoAsset(provider)), mapOf("b" to LogoAsset(benchmark)))
        val entries = List(30) { CatalogEntry("$it", null, null) }
        compose.setContent {
            CompositionLocalProvider(LocalLogoCatalog provides index, LocalLogoImageLoader provides loader) {
                CatalogLogoPrefetch(entries, rememberLazyListState())
            }
        }
        compose.waitUntil(5_000) {
            loader.memoryCache!!.keys.any { it.key.startsWith("${near.sha256}:") } &&
                listOf(far, provider, benchmark).all { loader.diskCache!!.openSnapshot(it.sha256)?.use { true } == true }
        }
        assertEquals(1, loader.memoryCache!!.keys.size)
        offline = true
        runBlocking {
            assertEquals(DataSource.DISK, (loader.execute(far.request(context, 96)) as SuccessResult).dataSource)
        }
        assertEquals(4, calls.get())
    }

    @Test fun variantsPngHostAndFallbackRenderAcrossDynamicAndCustomThemes() {
        val mark = LogoAsset(svg("red"), svg("white"))
        val png = ByteArrayOutputStream().apply {
            Bitmap.createBitmap(32, 16, Bitmap.Config.ARGB_8888).apply {
                eraseColor(android.graphics.Color.BLUE)
            }.compress(Bitmap.CompressFormat.PNG, 100, this)
        }.toByteArray()
        images[png.sha256()] = png
        val lab = LogoAsset(LogoImage("logos/organizations/sample.png", png.sha256(), true))
        val missing = LogoAsset(LogoImage("logos/models/missing.svg", "a".repeat(64), false))
        val index = LogoCatalog(mapOf("lab/model" to mark), emptyMap(), mapOf("provider" to lab, "missing" to missing),
            mapOf("bench-v1" to mark))
        val dark = mutableStateOf(false)
        val custom = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalLogoCatalog provides index, LocalLogoImageLoader provides loader) {
                ModelAtlasTheme(darkTheme = dark.value, appearance = if (custom.value)
                    AppearanceSettings(colorSource = ThemeColorSource.Custom, customHue = 120f) else null) {
                    Row {
                        ModelLogo("lab/model", Modifier.testTag("sample"))
                        ProviderLogo("provider")
                        BenchmarkLogo("bench-v1")
                        ProviderLogo("missing")
                    }
                }
            }
        }
        for (color in listOf(false, true)) for (night in listOf(false, true)) {
            compose.runOnIdle { dark.value = night; custom.value = color }
            val base = if (night) Color.Black else Color.White
            val ink = if (night) Color.White else Color.Red
            checkArtwork("sample", base, ink)
            checkArtwork("benchmark-logo:bench-v1", base, ink)
            checkArtwork("provider-logo:provider", Color.Black, Color.Blue)
            checkArtwork("provider-logo:missing", Color.White, null)
        }
    }

    @Test fun firstLoadRevealsFromCenterAndMemoryHitSkipsReveal() {
        val index = LogoCatalog(mapOf("lab/model" to LogoAsset(svg("red"))), emptyMap(), emptyMap(), emptyMap())
        val repeat = mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalLogoCatalog provides index, LocalLogoImageLoader provides loader) {
                Row {
                    ModelLogo("lab/model", Modifier.testTag("first"))
                    if (repeat.value) ModelLogo("lab/model", Modifier.testTag("cached"))
                }
            }
        }
        fun sample(tag: String, x: Float = 0.5f): Color {
            val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            return pixels[(pixels.width * x).toInt(), pixels.height / 2]
        }
        compose.waitUntil(5_000) { loader.memoryCache!!.keys.isNotEmpty() }
        val outer = sample("first", 0.85f)
        assertNotEquals(Color.Red, sample("first"))
        compose.mainClock.advanceTimeBy(208)
        assertEquals(Color.Red, sample("first"))
        assertEquals(outer, sample("first", 0.85f))
        compose.mainClock.advanceTimeBy(368)
        assertEquals(Color.Red, sample("first", 0.85f))
        compose.runOnIdle { repeat.value = true }
        compose.mainClock.advanceTimeBy(48)
        assertEquals(Color.Red, sample("cached", 0.85f))
        assertEquals(1, calls.get())
    }

    @Test fun jumpingBetweenRowsNeverKeepsThePreviousModel() {
        val index = LogoCatalog(mapOf("lab/0" to LogoAsset(svg("red")), "lab/1" to LogoAsset(svg("blue"))),
            emptyMap(), emptyMap(), emptyMap())
        compose.setContent {
            CompositionLocalProvider(LocalLogoCatalog provides index, LocalLogoImageLoader provides loader) {
                LazyColumn(Modifier.testTag("list")) {
                    items(200) { index -> ModelLogo("lab/${index % 2}", Modifier.testTag("row:$index")) }
                }
            }
        }
        for (index in listOf(0, 101, 24, 153, 0)) {
            compose.onNodeWithTag("list").performScrollToIndex(index)
            checkArtwork("row:$index", Color.White, if (index % 2 == 0) Color.Red else Color.Blue)
        }
    }

    private fun checkArtwork(tag: String, base: Color, ink: Color?) {
        val node = compose.onNodeWithTag(tag, useUnmergedTree = true)
        compose.waitUntil(5000) {
            val pixels = node.captureToImage().toPixelMap()
            pixels[pixels.width / 2, 1] == base && if (ink != null) {
                pixels[pixels.width / 2, pixels.height / 2] == ink
            } else (pixels.height / 6 until pixels.height * 5 / 6 step 3).any { y ->
                (pixels.width / 6 until pixels.width * 5 / 6 step 3).any { x -> pixels[x, y] != base }
            }
        }
    }

    /** 仅显式传入本地发布目录时遍历真实原图；不把发布样本编进任一 APK。 */
    @Test fun suppliedReleaseDecodesEveryImage() {
        val path = InstrumentationRegistry.getArguments().getString("logoDist")
        assumeTrue(path != null)
        val dist = File(requireNotNull(path))
        val bytes = dist.resolve("logos.json").readBytes()
        val index = LogoCatalog.parse(bytes)
        val source = AtlasJson.parseToJsonElement(bytes.decodeToString()).jsonObject
        val logos = source.getValue("logos").jsonObject
        fun verify(table: String, lookup: (String) -> LogoAsset?) {
            source.getValue(table).jsonObject.forEach { (id, key) ->
                val expected = logos[key.jsonPrimitive.content]?.jsonObject?.getValue("file")?.jsonPrimitive?.content
                assertEquals(id, expected, lookup(id)?.light?.path)
            }
        }
        verify("models", index::model)
        verify("providers", index.providers::get)
        verify("benchmarks", index.benchmarks::get)
        val files = logos.values.flatMap { entry ->
            val fields = entry.jsonObject
            (listOf(fields.getValue("file")) + fields["variants"]?.jsonObject?.values.orEmpty())
                .map { dist.resolve(it.jsonPrimitive.content) }
        }
        assertTrue(files.isNotEmpty())
        val sheet = Bitmap.createBitmap(24 * 96, ((files.size + 23) / 24) * 96, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheet)
        val failures = mutableListOf<String>()
        runBlocking {
            for ((i, file) in files.withIndex()) {
                val data = file.readBytes()
                val hash = data.sha256()
                images[hash] = data
                val image = LogoImage(file.relativeTo(dist).path, hash, false)
                val request = image.request(context, 96).newBuilder().allowHardware(false).build()
                val bitmap = (loader.execute(request) as? SuccessResult)?.image?.toBitmap()
                if (bitmap != null) canvas.drawBitmap(bitmap, (i % 24 * 96).toFloat(), (i / 24 * 96).toFloat(), null)
                if (bitmap == null || (0 until bitmap.height).none { y ->
                        (0 until bitmap.width).any { x -> bitmap.getPixel(x, y) ushr 24 > 128 }
                    }) failures += file.name
            }
        }
        dist.resolve("rendered.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Empty or failed: $failures", failures.isEmpty())
    }
}
