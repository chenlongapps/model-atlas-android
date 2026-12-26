package io.github.chenlongapps.modelatlas.data.remote.atlas

import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LogoCatalogTest {
    @get:Rule val directory = TemporaryFolder()
    private val hash = "a".repeat(64)
    private val json = """{
        "schema_version":1,
        "logos":{
            "lab":{"file":"logos/organizations/lab.png","sha256":"$hash","preferred_background":"dark"},
            "mark":{"file":"logos/models/mark.svg","sha256":"${"b".repeat(64)}",
                "variants":{"dark":"logos/models/mark-dark.svg"},
                "variant_info":{"dark":{"sha256":"${"c".repeat(64)}","size":99}}}
        },
        "models":{"lab/model":"mark","lab/no-logo":null},"labs":{"lab":"lab"},
        "providers":{"provider.id":"lab"},"benchmarks":{"test-v1.0":"mark"}
    }"""

    @Test fun exactIdsResolvedNullAndVariants() {
        val index = LogoCatalog.parse(json.toByteArray())
        val mark = requireNotNull(index.model("lab/model"))
        assertEquals("logos/models/mark.svg", mark.light.path)
        assertFalse(mark.light.darkBase)
        assertTrue(mark.dark.darkBase)
        assertNotEquals(mark.light.sha256, mark.dark.sha256)
        assertNull(index.model("lab/no-logo"))
        assertNull(index.model("model"))
        assertNull(index.model("Lab/model"))
        val lab = requireNotNull(index.model("lab/future"))
        assertEquals(lab.light, lab.dark)
        assertTrue(lab.light.darkBase)
        assertSame(lab, index.providers["provider.id"])
        assertNull(index.providers["Provider.id"])
        assertSame(mark, index.benchmarks["test-v1.0"])
        assertNull(index.benchmarks["test-v1"])
        assertNull(index.benchmarks["unmapped:test-v1.0"])
    }

    @Test fun onlyValidNewVersionsReplaceLastGoodIndex() = runTest {
        val file = File(directory.root, "index.json")
        val cache = LogoIndexCache(file)
        fun metadata(bytes: ByteArray) = buildJsonObject {
            put("sha256", bytes.sha256())
            put("size", bytes.size)
        }
        assertSame(LogoCatalog.Empty, cache.restore())
        val bytes = json.toByteArray()
        val first = cache.update(metadata(bytes)) { assertEquals(bytes.size, it); bytes }
        assertNotNull(first?.model("lab/model"))
        assertNull(cache.update(metadata(bytes)) { throw AssertionError("Unchanged index fetched") })
        val revised = json.replace("lab/model", "lab/new").toByteArray()
        assertNull(cache.update(metadata(revised)) { throw IOException("offline") })
        assertNull(cache.update(metadata(revised)) { ByteArray(it) })
        for (bad in listOf("{", json.replace("mark.svg", "../x.svg"), json.replace("mark.svg", "https://other.test/x"))) {
            val invalid = bad.toByteArray()
            assertNull(cache.update(metadata(invalid)) { invalid })
        }
        assertArrayEquals(bytes, file.readBytes())
        val reopened = LogoIndexCache(file)
        assertEquals(first?.model("lab/model"), reopened.restore().model("lab/model"))
        assertNull(reopened.update(metadata(bytes)) { throw AssertionError("Re-downloaded after restart") })
        assertEquals(first?.model("lab/model"), reopened.update(metadata(revised)) { revised }?.model("lab/new"))
        assertArrayEquals(revised, file.readBytes())
    }

    @Test fun largeAndMalformedOptionalManifestExtensionDoesNotBlockCatalog() = runTest {
        val files = atlasFiles()
        val header = files.getValue("manifest.json").decodeToString()
        val extended = header.dropLast(1) + ""","logo_files":{"logos.json":"${"x".repeat(150000)}"}}"""
        val release = atlasRelease(files + ("manifest.json" to extended.toByteArray()))
        assertEquals("Model", release.models.getValue("lab/model").name)
    }

    @Test fun rejectsErrorsAndMismatchedImageBytesBeforeDiskCache() {
        val data = "image".toByteArray()
        val request = Request.Builder().url("${ATLAS_BASE_URL}logos/models/x.svg?sha256=${data.sha256()}").build()
        for ((code, body) in listOf(200 to data, 200 to "invalid".toByteArray(), 404 to data)) {
            val client = logoClient(OkHttpClient()).newBuilder().addInterceptor {
                Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(code).message("test")
                    .body(body.toResponseBody()).build()
            }.build()
            val call = client.newCall(request)
            if (code == 200 && data.contentEquals(body)) {
                call.execute().use { assertArrayEquals(data, it.body.bytes()) }
            } else assertThrows(IOException::class.java) { call.execute() }
        }
    }
}
