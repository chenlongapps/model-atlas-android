package io.github.chenlongapps.modelatlas.ui.debug

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.theme.Layout
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import kotlinx.coroutines.launch

internal data class DebugDeviceInfo(
    val versionName: String,
    val versionCode: Long,
    val applicationId: String,
    val debuggable: Boolean,
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val apiLevel: Int,
)

@Composable
internal fun DebugScreen(
    uiState: DebugUiState,
    info: DebugDeviceInfo,
    onReadStatistics: () -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDatabase: () -> Unit = {},
    onOpenComponents: () -> Unit = {},
    onMeasureLatency: () -> Unit = {},
) {
    val appRows = listOf(
        stringResource(R.string.debug_version_name) to info.versionName,
        stringResource(R.string.debug_version_code) to info.versionCode.toString(),
        "Application ID" to info.applicationId,
        stringResource(R.string.debug_build_type) to "Debug",
        stringResource(R.string.debug_debuggable) to stringResource(if (info.debuggable) R.string.debug_yes else R.string.debug_no),
    )
    val deviceRows = listOf(
        stringResource(R.string.debug_manufacturer) to info.manufacturer,
        stringResource(R.string.debug_model) to info.model,
        stringResource(R.string.debug_android_version) to info.androidVersion,
        stringResource(R.string.debug_api_level) to info.apiLevel.toString(),
    )
    val statisticsRows = uiState.statistics?.let {
        listOf(
            stringResource(R.string.debug_model_count) to it.models.toString(),
            stringResource(R.string.debug_provider_count) to it.providers.toString(),
            stringResource(R.string.debug_offering_count) to it.offerings.toString(),
        )
    }.orEmpty()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.debug_title)
    val statisticsNote = stringResource(
        if (uiState.statisticsError) R.string.debug_statistics_failed else R.string.debug_statistics_notice,
    )
    val diagnostics = (appRows + deviceRows + statisticsRows).joinToString("\n") { (label, value) -> "$label: $value" } +
        "\n$statisticsNote"

    Scaffold(
        modifier = modifier.testTag("debug-screen"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)) {
            Row(
                Modifier.fillMaxWidth().padding(Layout.SubpageHeaderPadding),
                horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_back))
                }
                Text(
                    title,
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("debug-content"),
                contentPadding = Layout.SubpageContentPadding,
                verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
            ) {
                item(key = "app") {
                    DebugSection(stringResource(R.string.debug_app_info)) { InfoRows(appRows) }
                }
                item(key = "device") {
                    DebugSection(stringResource(R.string.debug_device_info)) { InfoRows(deviceRows) }
                }
                item(key = "catalog") {
                    DebugSection(stringResource(R.string.debug_catalog)) {
                        Text(stringResource(R.string.debug_statistics_notice), style = MaterialTheme.typography.bodySmall)
                        InfoRows(statisticsRows)
                        if (uiState.statistics == null && !uiState.statisticsError && !uiState.isReading) {
                            StatusText(stringResource(R.string.debug_statistics_not_read))
                        }
                        if (uiState.isReading) StatusText(stringResource(R.string.debug_statistics_reading))
                        if (uiState.statisticsError) StatusText(stringResource(R.string.debug_statistics_failed), error = true)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                            OutlinedButton(onClick = onReadStatistics, enabled = !uiState.busy) {
                                Text(stringResource(R.string.debug_read_statistics))
                            }
                        }
                    }
                }
                item(key = "database") {
                    DebugSection(stringResource(R.string.debug_database_entry)) {
                        Text(stringResource(R.string.debug_database_entry_notice), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = onOpenDatabase, modifier = Modifier.testTag("debug-database-entry")) {
                            Text(stringResource(R.string.debug_database_entry))
                        }
                    }
                }
                item(key = "components") {
                    DebugSection(stringResource(R.string.debug_components_entry)) {
                        Text(stringResource(R.string.debug_components_entry_notice), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = onOpenComponents, modifier = Modifier.testTag("debug-components-entry")) {
                            Text(stringResource(R.string.debug_components_entry))
                        }
                    }
                }
                item(key = "refresh") {
                    DebugSection(stringResource(R.string.debug_data_tools)) {
                        Text(stringResource(R.string.debug_refresh_notice), style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                            Button(onClick = onRefresh, enabled = !uiState.busy, modifier = Modifier.testTag("debug-refresh")) {
                                Text(stringResource(R.string.debug_refresh))
                            }
                        }
                        if (uiState.isRefreshing) StatusText(stringResource(R.string.debug_refreshing))
                        uiState.refreshResult?.let {
                            StatusText(stringResource(it.messageResource()), error = it != DebugRefreshResult.UPDATED && it != DebugRefreshResult.UNCHANGED)
                        }
                    }
                }
                item(key = "latency") {
                    DebugSection(stringResource(R.string.debug_latency_title)) {
                        Text(stringResource(R.string.debug_latency_notice), style = MaterialTheme.typography.bodySmall)
                        if (uiState.latencyResults.isEmpty() && !uiState.isMeasuringLatency) {
                            StatusText(stringResource(R.string.debug_latency_not_tested))
                        }
                        uiState.latencyResults.forEach { result ->
                            LatencyResultRows(result)
                        }
                        if (uiState.isMeasuringLatency) {
                            StatusText(stringResource(R.string.debug_latency_testing))
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                            OutlinedButton(
                                onClick = onMeasureLatency,
                                enabled = !uiState.busy,
                                modifier = Modifier.testTag("debug-latency-test"),
                            ) {
                                Text(stringResource(R.string.debug_latency_test))
                            }
                        }
                    }
                }
                item(key = "copy") {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                        Text(stringResource(R.string.debug_copy_notice), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = {
                            scope.launch {
                                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(title, diagnostics)))
                                copied = true
                            }
                        }) { Text(stringResource(R.string.debug_copy)) }
                        if (copied) StatusText(stringResource(R.string.debug_copied))
                    }
                }
            }
        }
    }
}

@Composable
private fun LatencyResultRows(result: DebugLatencyResult) {
    val status = when {
        result.error == DebugLatencyError.HTTP && result.httpCode != null ->
            stringResource(R.string.debug_latency_http_error, result.httpCode)
        result.error != null -> stringResource(result.error.messageResource())
        result.httpCode != null && result.totalMs != null ->
            stringResource(R.string.debug_latency_responded, result.httpCode, result.totalMs)
        else -> stringResource(R.string.debug_latency_network)
    }
    val phases = listOf(
        stringResource(R.string.debug_latency_dns_phase) to result.dnsMs,
        stringResource(R.string.debug_latency_connect_phase) to result.connectMs,
        stringResource(R.string.debug_latency_tls_phase) to result.tlsMs,
        stringResource(R.string.debug_latency_wait_phase) to result.waitMs,
    )
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
        Text(
            stringResource(result.target.labelResource()),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            result.target.hostLabel(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        StatusText(status, error = result.error != null)
        InfoRows(phases.map { (label, ms) ->
            label to (ms?.let { stringResource(R.string.debug_latency_ms, it) } ?: "—")
        })
    }
}

private fun DebugLatencyTarget.labelResource(): Int = when (this) {
    DebugLatencyTarget.ATLAS -> R.string.debug_latency_target_atlas
    DebugLatencyTarget.MODELS_DEV -> R.string.debug_latency_target_models_dev
}

private fun DebugLatencyTarget.hostLabel(): String = when (this) {
    DebugLatencyTarget.ATLAS -> "chenlongapps.github.io/model-atlas-data/manifest.json"
    DebugLatencyTarget.MODELS_DEV -> "models.dev/api.json?type=all"
}

private fun DebugLatencyError.messageResource(): Int = when (this) {
    DebugLatencyError.DNS -> R.string.debug_latency_dns
    DebugLatencyError.TIMEOUT -> R.string.debug_latency_timeout
    DebugLatencyError.TLS -> R.string.debug_latency_tls
    DebugLatencyError.NETWORK -> R.string.debug_latency_network
    DebugLatencyError.HTTP -> R.string.debug_latency_network
}

@Composable
private fun DebugSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(Spacing.RoomyCardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            content()
        }
    }
}

@Composable
private fun InfoRows(rows: List<Pair<String, String>>) {
    rows.forEach { (label, value) ->
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun StatusText(text: String, error: Boolean = false) {
    Text(
        text,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun DebugRefreshResult.messageResource(): Int = when (this) {
    DebugRefreshResult.UPDATED -> R.string.debug_updated
    DebugRefreshResult.UNCHANGED -> R.string.debug_unchanged
    DebugRefreshResult.NETWORK_ERROR -> R.string.debug_network_error
    DebugRefreshResult.SERVER_ERROR -> R.string.debug_server_error
    DebugRefreshResult.INVALID_DATA -> R.string.debug_invalid_data
    DebugRefreshResult.RATE_LIMITED -> R.string.debug_rate_limited
    DebugRefreshResult.STORAGE_ERROR -> R.string.debug_storage_error
}
