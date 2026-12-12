package io.github.chenlongapps.modelatlas.ui.debug

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.chenlongapps.modelatlas.data.remote.atlas.ATLAS_BASE_URL
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response

internal enum class DebugLatencyTarget {
    ATLAS, MODELS_DEV,
}

internal enum class DebugLatencyError {
    DNS, TIMEOUT, TLS, NETWORK, HTTP,
}

internal data class DebugLatencyResult(
    val target: DebugLatencyTarget,
    val httpCode: Int? = null,
    val dnsMs: Long? = null,
    val connectMs: Long? = null,
    val tlsMs: Long? = null,
    val waitMs: Long? = null,
    val totalMs: Long? = null,
    val error: DebugLatencyError? = null,
)

internal interface DebugLatencyProber {
    suspend fun probe(target: DebugLatencyTarget): DebugLatencyResult
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class DebugLatencyBindings {
    @Binds
    @Singleton
    abstract fun bindLatencyProber(prober: OkHttpDebugLatencyProber): DebugLatencyProber
}

/**
 * 只测到响应头：DNS、TCP、TLS 与等待响应等分阶段耗时取自 OkHttp EventListener，
 * 响应头到达即关 body，不下载完整数据。错误只分类，不回传异常信息。
 */
@Singleton
internal class OkHttpDebugLatencyProber @Inject constructor(
    private val client: OkHttpClient,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
) : DebugLatencyProber {
    override suspend fun probe(target: DebugLatencyTarget): DebugLatencyResult {
        val url = when (target) {
            DebugLatencyTarget.ATLAS -> ATLAS_BASE_URL + "manifest.json"
            DebugLatencyTarget.MODELS_DEV -> "https://models.dev/api.json?type=all"
        }
        return probeUrl(target, url)
    }

    internal suspend fun probeUrl(target: DebugLatencyTarget, url: String, callTimeoutMs: Long = DEFAULT_CALL_TIMEOUT_MS): DebugLatencyResult =
        withContext(dispatcher) {
            val tracker = PhaseTracker()
            val probeClient = client.newBuilder()
                .connectionPool(ConnectionPool())
                .eventListenerFactory { tracker }
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .writeTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
                .build()
            suspendCancellableCoroutine { continuation ->
                val call = probeClient.newCall(Request.Builder().url(url).build())
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (!continuation.isActive) return
                        continuation.resume(tracker.result(target, error = e.toLatencyError()))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (!continuation.isActive) {
                            response.close()
                            return
                        }
                        val code = response.code
                        // 只等响应头，不读 body。
                        response.close()
                        continuation.resume(
                            tracker.result(
                                target,
                                httpCode = code,
                                error = if (code >= 400) DebugLatencyError.HTTP else null,
                            ),
                        )
                    }
                })
            }
        }

    private fun IOException.toLatencyError(): DebugLatencyError = when (this) {
        is UnknownHostException -> DebugLatencyError.DNS
        is SocketTimeoutException -> DebugLatencyError.TIMEOUT
        // OkHttp 的 callTimeout 抛 InterruptedIOException（SocketTimeoutException 的父类）。
        is InterruptedIOException -> DebugLatencyError.TIMEOUT
        is SSLException -> DebugLatencyError.TLS
        else -> DebugLatencyError.NETWORK
    }

    private class PhaseTracker : EventListener() {
        private var callStartNanos: Long? = null
        private var dnsStartNanos: Long? = null
        private var dnsEndNanos: Long? = null
        private var connectStartNanos: Long? = null
        private var secureStartNanos: Long? = null
        private var secureEndNanos: Long? = null
        private var connectEndNanos: Long? = null
        private var headersEndNanos: Long? = null

        override fun callStart(call: Call) {
            callStartNanos = System.nanoTime()
        }

        override fun dnsStart(call: Call, domainName: String) {
            if (dnsStartNanos == null) dnsStartNanos = System.nanoTime()
        }

        override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<java.net.InetAddress>) {
            dnsEndNanos = System.nanoTime()
        }

        override fun connectStart(call: Call, inetSocketAddress: java.net.InetSocketAddress, proxy: java.net.Proxy) {
            if (connectStartNanos == null) connectStartNanos = System.nanoTime()
        }

        override fun secureConnectStart(call: Call) {
            if (secureStartNanos == null) secureStartNanos = System.nanoTime()
        }

        override fun secureConnectEnd(call: Call, handshake: okhttp3.Handshake?) {
            secureEndNanos = System.nanoTime()
        }

        override fun connectEnd(
            call: Call,
            inetSocketAddress: java.net.InetSocketAddress,
            proxy: java.net.Proxy,
            protocol: Protocol?,
        ) {
            connectEndNanos = System.nanoTime()
        }

        override fun responseHeadersEnd(call: Call, response: Response) {
            headersEndNanos = System.nanoTime()
        }

        fun result(target: DebugLatencyTarget, httpCode: Int? = null, error: DebugLatencyError? = null): DebugLatencyResult {
            val tcpEnd = secureStartNanos ?: connectEndNanos
            return DebugLatencyResult(
                target = target,
                httpCode = httpCode,
                dnsMs = elapsedMs(dnsStartNanos, dnsEndNanos),
                connectMs = elapsedMs(connectStartNanos, tcpEnd),
                tlsMs = elapsedMs(secureStartNanos, secureEndNanos),
                waitMs = elapsedMs(connectEndNanos, headersEndNanos),
                totalMs = elapsedMs(callStartNanos, headersEndNanos),
                error = error,
            )
        }

        private fun elapsedMs(startNanos: Long?, endNanos: Long?): Long? {
            if (startNanos == null || endNanos == null) return null
            return TimeUnit.NANOSECONDS.toMillis(endNanos - startNanos).coerceAtLeast(0)
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000L
        const val READ_TIMEOUT_MS = 10_000L
        const val DEFAULT_CALL_TIMEOUT_MS = 15_000L
    }
}
