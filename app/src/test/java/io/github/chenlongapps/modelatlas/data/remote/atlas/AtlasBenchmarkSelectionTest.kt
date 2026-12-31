package io.github.chenlongapps.modelatlas.data.remote.atlas

import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AtlasBenchmarkSelectionTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun publishedOrderIsRetainedWithoutChangingIds() {
        val ids = parseBenchmarkSelection(
            """["artificial-analysis-intelligence-index-v5.1.1","vals-index-v2.3","terminal-bench-v4.1","modeldial-coding","modeldial-writing"]"""
                .toByteArray(),
        )
        assertEquals(
            listOf(
                "artificial-analysis-intelligence-index-v5.1.1", "vals-index-v2.3",
                "terminal-bench-v4.1", "modeldial-coding", "modeldial-writing",
            ),
            ids,
        )
        assertEquals(emptyList<String>(), parseBenchmarkSelection("[]".toByteArray()))
    }

    @Test fun invalidSelectionIsRejectedAsAWhole() {
        listOf(
            "{}", "", "null", "\"id\"",
            """["a","a"]""",
            """["a",""]""",
            """["a","  "]""",
            """[1,2]""",
            """["a",{"id":"b"}]""",
            """["${"a".repeat(201)}"]""",
            (0..10_000).joinToString(",", "[", "]") { "\"id-$it\"" },
        ).forEach { payload ->
            try {
                parseBenchmarkSelection(payload.toByteArray())
                fail("Expected invalid selection: $payload")
            } catch (_: Exception) {
            }
        }
    }

    @Test fun cacheRestoresLastSuccessfulSelectionAndFallsBackToEmpty() {
        val file = File(temporaryFolder.newFolder(), "atlas-benchmark-selection.json")
        val cache = BenchmarkSelectionCache(file)
        assertEquals(emptyList<String>(), cache.restore())

        val bytes = """["terminal-bench-v4.1","modeldial-coding"]""".toByteArray()
        cache.save(bytes)
        assertEquals(listOf("terminal-bench-v4.1", "modeldial-coding"), BenchmarkSelectionCache(file).restore())

        file.writeBytes("[\"terminal-bench-v4.1\"".toByteArray())
        assertEquals(emptyList<String>(), BenchmarkSelectionCache(file).restore())
        assertFalse(File(file.parentFile, "${file.name}.tmp").exists())
    }

    @Test fun refreshKeepsLastSelectionOnFailureAndPersistsOnlyChanges() = runTest {
        val file = File(temporaryFolder.newFolder(), "atlas-benchmark-selection.json")
        val cache = BenchmarkSelectionCache(file)
        var payload: ByteArray? = null
        var failure: Exception? = null
        val source = BenchmarkSelectionSource(cache) { failure?.let { throw it } ?: payload!! }

        assertNull(source.refresh(emptyList()))
        assertEquals(emptyList<String>(), source.restore())

        payload = """["terminal-bench-v4.1"]""".toByteArray()
        assertEquals(listOf("terminal-bench-v4.1"), source.refresh(emptyList()))
        assertEquals(listOf("terminal-bench-v4.1"), source.restore())

        // 内容未变不重写；后续下载或解析失败均保留上次成功列表。
        file.delete()
        assertNull(source.refresh(listOf("terminal-bench-v4.1")))
        assertFalse(file.exists())
        failure = java.io.IOException("offline")
        assertNull(source.refresh(emptyList()))
        payload = "{\"not\":\"a list\"}".toByteArray()
        failure = null
        assertNull(source.refresh(emptyList()))
    }
}
