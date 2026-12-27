package io.github.chenlongapps.modelatlas.ui.update

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import io.github.chenlongapps.modelatlas.update.*
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import retrofit2.HttpException

// 正式清单要求正版本号；以 0 为比较基线，保留真实 SDK 和 ABI 约束。
internal fun Device.releaseBaseline() = copy(packageName = packageName.removeSuffix(".debug"), code = 0)

internal data class DebugCheck(
    val current: String = "",
    val checking: Boolean = false,
    val checkedAt: Instant? = null,
    val release: AppRelease? = null,
    val error: Int? = null,
    val detail: String = "",
) {
    val summary get() = when {
        checking -> R.string.update_checking
        error != null -> R.string.update_error
        release == null -> R.string.debug_update_check
        else -> R.string.debug_update_ok
    }
}

@HiltViewModel
internal class DebugUpdateViewModel @Inject constructor(
    private val repository: Lazy<AppUpdateRepository>,
    private val client: Lazy<OkHttpClient>,
) : ViewModel() {
    private val result = MutableStateFlow(DebugCheck())
    val state = result.asStateFlow()

    fun check() {
        if (state.value.checking) return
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
internal fun UpdateHost(firstDraw: State<Boolean>, content: @Composable () -> Unit) {
    val model = hiltViewModel<DebugUpdateViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    var show by rememberSaveable { mutableStateOf(false) }
    val entry = remember(model) {
        val row = derivedStateOf(structuralEqualityPolicy()) {
            UpdateRow(R.string.debug_update_title, state.summary, state.current)
        }
        UpdateEntry(row) { show = true }
    }
    CompositionLocalProvider(LocalUpdate provides entry, content = content)
    if (show) {
        LaunchedEffect(model) {
            if (model.state.value.checkedAt == null) model.check()
        }
        DebugUpdateDialog(state, model::check) { show = false }
    }
}

@Composable
internal fun DebugUpdateDialog(state: DebugCheck, check: () -> Unit, close: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(locale).withZone(ZoneId.systemDefault())
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.debug_update_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                val release = state.release
                val status = when {
                    state.error != null -> state.error
                    release == null -> R.string.update_checking
                    else -> R.string.debug_update_verified
                }
                Text(stringResource(status), color = if (state.error == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                if (state.detail.isNotEmpty()) Text(state.detail)
                if (state.current.isNotBlank()) Text(stringResource(R.string.update_version, state.current))
                if (release != null) {
                    Text(stringResource(R.string.debug_update_latest, release.name))
                    val size = Formatter.formatFileSize(LocalContext.current, release.size)
                    Text(listOfNotNull("APK · $size", release.published?.let { date.format(Instant.parse(it)) }).joinToString(" · "))
                }
                state.checkedAt?.let { Text(stringResource(R.string.debug_update_time, date.format(it))) }
                if (!release?.notes.isNullOrBlank()) {
                    HorizontalDivider()
                    Text(stringResource(R.string.update_notes), style = MaterialTheme.typography.titleMedium)
                    Text(release.notes)
                }
            }
        },
        confirmButton = {
            TextButton(check, Modifier.testTag("debug-update-check"), enabled = state.checkedAt != null && !state.checking) {
                Text(stringResource(R.string.debug_update_retry))
            }
        },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.close)) } },
    )
}
