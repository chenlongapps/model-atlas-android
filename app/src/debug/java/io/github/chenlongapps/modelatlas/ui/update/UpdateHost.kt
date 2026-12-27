package io.github.chenlongapps.modelatlas.ui.update

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.debug.DebugScaffold
import io.github.chenlongapps.modelatlas.ui.debug.DebugSection
import io.github.chenlongapps.modelatlas.ui.debug.DebugStatus
import io.github.chenlongapps.modelatlas.ui.theme.Layout
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import io.github.chenlongapps.modelatlas.update.*
import java.io.IOException
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import retrofit2.HttpException

// 正式清单要求正版本号；以 0 为比较基线，保留真实 SDK 和 ABI 约束。
internal fun Device.releaseBaseline() = updateTarget().copy(code = 0)

internal data class DebugCheck(
    val current: String = "",
    val checking: Boolean = false,
    val checkedAt: Instant? = null,
    val release: AppRelease? = null,
    val error: Int? = null,
    val detail: String = "",
    val download: DebugDownload = DebugDownload.Idle,
    val bytes: Long = 0,
) {
    val busy get() = checking || download == DebugDownload.Downloading || download == DebugDownload.Verifying
}

@HiltViewModel
internal class DebugUpdateViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: Lazy<AppUpdateRepository>,
    private val client: Lazy<OkHttpClient>,
) : ViewModel() {
    private val result = MutableStateFlow(DebugCheck())
    val state = result.asStateFlow()
    private var downloadJob: Job? = null

    fun download() {
        val snapshot = state.value
        val release = snapshot.release ?: return
        if (snapshot.busy || snapshot.download == DebugDownload.Saved) return
        result.value = snapshot.copy(download = DebugDownload.Downloading, bytes = 0)
        downloadJob = viewModelScope.launch {
            val outcome = try {
                withContext(Dispatchers.IO) {
                    val job = currentCoroutineContext().job
                    saveDebugApk(context, release, download = { file ->
                        repository.get().download(release, file) { bytes ->
                            result.update { if (job.isActive) it.copy(bytes = bytes) else it }
                        }
                    }, onVerifying = { result.update { it.copy(download = DebugDownload.Verifying) } })
                }
                DebugDownload.Saved
            } catch (e: CancellationException) {
                result.update { it.copy(download = DebugDownload.Idle, bytes = 0) }
                throw e
            } catch (_: IllegalArgumentException) {
                DebugDownload.Invalid
            } catch (_: Exception) {
                DebugDownload.Failed
            }
            result.update { it.copy(download = outcome) }
        }
    }

    fun cancelDownload() {
        if (state.value.download == DebugDownload.Downloading) downloadJob?.cancel()
    }

    fun check() {
        if (state.value.busy) return
        result.value = DebugCheck(current = state.value.current, checking = true)
        viewModelScope.launch(Dispatchers.IO) {
            var current = state.value.current
            // 仅记录检查清单时访问的主机名。
            var host: String? = null
            val outcome = try {
                val device = repository.get().device
                current = device.version
                val http = client.get().newBuilder().eventListener(object : okhttp3.EventListener() {
                    override fun callStart(call: okhttp3.Call) {
                        host = call.request().url.host
                    }

                    override fun dnsStart(call: okhttp3.Call, domainName: String) {
                        host = domainName
                    }

                    override fun requestHeadersEnd(call: okhttp3.Call, request: okhttp3.Request) {
                        host = request.url.host
                    }
                }).build()
                val release = PagesUpdateProvider(http, device.releaseBaseline()).latest()
                if (release == null) DebugCheck(error = R.string.debug_update_empty)
                else DebugCheck(release = release)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = when (e) {
                    is HttpException -> if (e.code() == 429 || e.response()?.headers()?.get("X-RateLimit-Remaining") == "0")
                        R.string.update_rate_limit else R.string.update_service_error
                    is IOException -> R.string.update_network_error
                    is IllegalArgumentException, is NoSuchElementException,
                    is java.time.format.DateTimeParseException -> R.string.update_metadata_error
                    else -> R.string.update_error
                }
                val reason = if (e is HttpException) "HTTP ${e.code()}" else e.javaClass.simpleName
                DebugCheck(error = error, detail = listOfNotNull(host, reason).joinToString("\n"))
            }
            result.value = outcome.copy(current = current, checkedAt = Instant.now())
        }
    }
}

@Composable
internal fun UpdateRoute(updates: AppUpdateManager, state: AppUpdateState, dismiss: () -> Unit) {
    AppUpdateDialog(
        state, dismiss, updates::later, { updates.checkNow() }, updates::download, updates::cancel,
        install = null, downloadLabel = R.string.debug_update_download,
        targetLabel = R.string.debug_update_latest,
    )
}

@Composable
internal fun DebugUpdateScreen(
    state: DebugCheck, check: () -> Unit, onBack: () -> Unit,
    download: () -> Unit, cancelDownload: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(locale).withZone(ZoneId.systemDefault())
    }
    DebugScaffold(stringResource(R.string.update_title), onBack, Modifier.testTag("debug-update-screen")) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Layout.SubpageContentPadding),
            verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
        ) {
            val release = state.release
            DebugSection {
                val status = when {
                    state.error != null -> state.error
                    release == null -> R.string.update_checking
                    else -> R.string.debug_update_verified
                }
                Text(stringResource(status), style = MaterialTheme.typography.titleMedium,
                    color = if (state.error == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                if (state.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.detail.isNotEmpty()) Text(state.detail, style = MaterialTheme.typography.bodySmall)
                state.checkedAt?.let {
                    Text(stringResource(R.string.debug_update_time, date.format(it)), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(check, Modifier.testTag("debug-update-check"), enabled = state.checkedAt != null && !state.busy) {
                    Text(stringResource(R.string.debug_update_retry))
                }
            }
            if (state.current.isNotBlank() || release != null) DebugSection {
                if (state.current.isNotBlank()) Text(stringResource(R.string.update_version, state.current))
                if (release != null) {
                    Text(stringResource(R.string.debug_update_latest, release.name), style = MaterialTheme.typography.titleSmall)
                    val size = Formatter.formatFileSize(LocalContext.current, release.size)
                    Text(listOfNotNull("APK · $size", release.published?.let { date.format(Instant.parse(it)) }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    when (state.download) {
                        DebugDownload.Downloading -> {
                            val progress = state.bytes.toFloat() / release.size
                            LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
                            Text(stringResource(R.string.update_progress, NumberFormat.getPercentInstance(locale).format(progress),
                                Formatter.formatFileSize(LocalContext.current, state.bytes), size))
                            TextButton(cancelDownload, Modifier.testTag("debug-update-cancel")) {
                                Text(stringResource(R.string.update_cancel))
                            }
                        }
                        DebugDownload.Verifying -> DebugStatus(stringResource(R.string.update_verifying))
                        DebugDownload.Saved -> DebugStatus(stringResource(R.string.update_saved))
                        else -> {
                            if (state.download == DebugDownload.Invalid) DebugStatus(stringResource(R.string.update_invalid), true)
                            if (state.download == DebugDownload.Failed) DebugStatus(stringResource(R.string.update_failed), true)
                            Button(download, Modifier.testTag("debug-update-download"), enabled = !state.busy) {
                                Text(stringResource(R.string.debug_update_download))
                            }
                        }
                    }
                }
            }
            if (!release?.notes.isNullOrBlank()) {
                Text(stringResource(R.string.update_notes), style = MaterialTheme.typography.titleMedium)
                Text(release.notes)
            }
        }
    }
}
