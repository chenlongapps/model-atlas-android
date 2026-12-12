package io.github.chenlongapps.modelatlas.ui.debug

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugLatencyProberTest {
    private fun prober() = OkHttpDebugLatencyProber(OkHttpClient(), Dispatchers.IO)

    @Test fun returnsHttpCodeAndConnectPhasesOverPlainHttp() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().code(200).body("manifest").build())
            server.start()
            val result = prober().probeUrl(DebugLatencyTarget.ATLAS, server.url("/manifest.json").toString())
            assertEquals(200, result.httpCode)
            assertNull(result.error)
            assertNotNull("connect phase", result.connectMs)
            assertNotNull("total phase", result.totalMs)
            assertTrue(result.totalMs!! >= 0)
            // 明文 HTTP 没有 TLS 阶段，应为缺失而非 0。
            assertNull(result.tlsMs)
            assertEquals("/manifest.json", server.takeRequest().url.encodedPath)
        }
    }

    @Test fun serverErrorKeepsHttpCodeAndMapsToHttpError() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().code(503).build())
            server.start()
            val result = prober().probeUrl(DebugLatencyTarget.MODELS_DEV, server.url("/api.json").toString())
            assertEquals(503, result.httpCode)
            assertEquals(DebugLatencyError.HTTP, result.error)
            assertNotNull(result.totalMs)
        }
    }

    @Test fun slowHeadersExceedingCallTimeoutMapsToTimeoutWithPartialPhases() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().code(200).headersDelay(2, TimeUnit.SECONDS).build())
            server.start()
            val result = prober().probeUrl(
                DebugLatencyTarget.ATLAS,
                server.url("/manifest.json").toString(),
                callTimeoutMs = 300,
            )
            assertEquals(DebugLatencyError.TIMEOUT, result.error)
            assertNull(result.httpCode)
            // 超时前已建立连接，等待阶段尚未到响应头。
            assertNotNull("connect phase before timeout", result.connectMs)
            assertNull(result.waitMs)
            assertNull(result.totalMs)
        }
    }

    @Test fun cancellationCancelsProbeInsteadOfReturningResult() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().code(200).headersDelay(5, TimeUnit.SECONDS).build())
            server.start()
            val deferred = async {
                prober().probeUrl(DebugLatencyTarget.ATLAS, server.url("/manifest.json").toString())
            }
            deferred.cancelAndJoin()
            assertTrue(deferred.isCancelled)
        }
    }
}
