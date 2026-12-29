package io.github.chenlongapps.modelatlas.ui.debug

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import io.github.chenlongapps.modelatlas.ui.update.DebugCheck
import io.github.chenlongapps.modelatlas.ui.update.DebugUpdateScreen
import kotlinx.coroutines.delay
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
    update: DebugCheck = DebugCheck(),
    onCheckUpdate: () -> Unit = {},
    onDownloadUpdate: () -> Unit = {},
    onCancelDownload: () -> Unit = {},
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
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }
    val title = stringResource(R.string.debug_title)
    val statisticsNote = stringResource(
        if (uiState.statisticsError) R.string.debug_statistics_failed else R.string.debug_statistics_notice,
    )
    val diagnostics = (appRows + deviceRows + statisticsRows).joinToString("\n") { (label, value) -> "$label: $value" } +
        "\n$statisticsNote"

    val list = rememberLazyListState()
    var showUpdate by rememberSaveable { mutableStateOf(false) }
    if (showUpdate) {
        val back = { showUpdate = false }
        BackHandler(onBack = back)
        LaunchedEffect(Unit) {
            if (update.checkedAt == null && !update.checking) onCheckUpdate()
        }
        DebugUpdateScreen(update, onCheckUpdate, back, onDownloadUpdate, onCancelDownload)
        return
    }
    var motion by rememberSaveable { mutableStateOf<MotionPage?>(null) }
    motion?.let { page ->
        val back = { motion = if (page == MotionPage.MENU) null else MotionPage.MENU }
        BackHandler(onBack = back)
        MotionScreen(page, back) { motion = it }
        return
    }
    DebugScaffold(title, onBack, modifier.testTag("debug-screen"), action = {
        IconButton(onClick = {
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(title, diagnostics)))
                copied = true
            }
        }) {
            Icon(painterResource(if (copied) R.drawable.ic_check_circle else R.drawable.ic_content_copy),
                stringResource(if (copied) R.string.debug_copied else R.string.debug_copy),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }) { insets ->
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().testTag("debug-content"),
            contentPadding = insets,
            verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
        ) {
            item(key = "environment") {
                DebugExpandable(Modifier.testTag("debug-environment"), summary = {
                    Text("${info.versionName} (${info.versionCode})", style = MaterialTheme.typography.titleMedium)
                    Text("${info.model} · Android ${info.androidVersion} · API ${info.apiLevel}",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }) {
                    (appRows + deviceRows).forEach { (label, value) -> DebugInfoRow(label, value) }
                    Text(stringResource(R.string.debug_copy_notice), style = MaterialTheme.typography.bodySmall)
                }
            }
            item(key = "tools") {
                DebugSection(padded = false) {
                    DebugNavigationRow(stringResource(R.string.debug_database_entry), onOpenDatabase,
                        Modifier.testTag("debug-database-entry"), R.drawable.ic_database)
                    DebugNavigationRow(stringResource(R.string.debug_components_entry), onOpenComponents,
                        Modifier.testTag("debug-components-entry"), R.drawable.ic_modality)
                    DebugNavigationRow(stringResource(R.string.debug_motion), { motion = MotionPage.MENU },
                        Modifier.testTag("debug-motion-entry"), R.drawable.ic_video)
                    DebugNavigationRow(stringResource(R.string.update_title), { showUpdate = true },
                        Modifier.testTag("debug-update-entry"), R.drawable.ic_catalog_sync)
                }
            }
            item(key = "catalog") {
                DebugSection {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        DebugHeading(stringResource(R.string.debug_catalog))
                        TextButton(onClick = onReadStatistics, enabled = !uiState.busy) {
                            Text(stringResource(R.string.debug_read_statistics))
                        }
                    }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                        statisticsRows.forEach { (label, value) ->
                            Column(Modifier.padding(end = Spacing.ComponentGap)) {
                                Text(value, style = MaterialTheme.typography.titleLarge)
                                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    when {
                        uiState.isReading -> DebugStatus(stringResource(R.string.debug_statistics_reading))
                        uiState.statisticsError -> DebugStatus(stringResource(R.string.debug_statistics_failed), true)
                        uiState.statistics == null -> DebugStatus(stringResource(R.string.debug_statistics_not_read))
                    }
                    Text(stringResource(R.string.debug_statistics_notice), style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Text(stringResource(R.string.debug_refresh_notice), style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onRefresh, enabled = !uiState.busy, modifier = Modifier.testTag("debug-refresh")) {
                        Text(stringResource(R.string.debug_refresh))
                    }
                    if (uiState.isRefreshing) DebugStatus(stringResource(R.string.debug_refreshing))
                    uiState.refreshResult?.let {
                        DebugStatus(stringResource(it.messageResource()), it != DebugRefreshResult.UPDATED && it != DebugRefreshResult.UNCHANGED)
                    }
                }
            }
            item(key = "latency") {
                DebugSection {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        DebugHeading(stringResource(R.string.debug_latency_title))
                        TextButton(onClick = onMeasureLatency, enabled = !uiState.busy, modifier = Modifier.testTag("debug-latency-test")) {
                            Text(stringResource(R.string.debug_latency_test))
                        }
                    }
                    Text(stringResource(R.string.debug_latency_notice), style = MaterialTheme.typography.bodySmall)
                    if (uiState.isMeasuringLatency) DebugStatus(stringResource(R.string.debug_latency_testing))
                    uiState.latencyResults.forEach { result ->
                        key(result.target) { LatencyResultRows(result) }
                    }
                }
            }
        }
    }
}

private enum class MotionPage { MENU, LENS, CATALOG }

@Composable
private fun MotionScreen(page: MotionPage, back: () -> Unit, open: (MotionPage) -> Unit) {
    val title = when (page) {
        MotionPage.MENU -> R.string.debug_motion
        MotionPage.LENS -> R.string.debug_lens
        MotionPage.CATALOG -> R.string.debug_catalog_motion
    }
    DebugScaffold(stringResource(title), back) { insets ->
        when (page) {
            MotionPage.MENU -> LazyColumn(contentPadding = insets) {
                item {
                    DebugSection(padded = false) {
                        DebugNavigationRow(stringResource(R.string.debug_lens), { open(MotionPage.LENS) }, icon = R.drawable.ic_chip)
                        DebugNavigationRow(stringResource(R.string.debug_catalog_motion), { open(MotionPage.CATALOG) }, icon = R.drawable.ic_catalog)
                    }
                }
            }
            MotionPage.LENS -> Column(Modifier.padding(top = insets.calculateTopPadding())) { LensMotionLab() }
            MotionPage.CATALOG -> Column(Modifier.padding(top = insets.calculateTopPadding())) { CatalogMotionPreview() }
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
    DebugExpandable(Modifier.testTag("debug-latency-${result.target}"), summary = {
        Text(stringResource(result.target.labelResource()), style = MaterialTheme.typography.titleSmall)
        DebugStatus(status, result.error != null)
    }) {
        Text(result.target.hostLabel(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        phases.forEach { (label, ms) ->
            DebugInfoRow(label, ms?.let { stringResource(R.string.debug_latency_ms, it) } ?: "—")
        }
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

private fun DebugRefreshResult.messageResource(): Int = when (this) {
    DebugRefreshResult.UPDATED -> R.string.debug_updated
    DebugRefreshResult.UNCHANGED -> R.string.debug_unchanged
    DebugRefreshResult.NETWORK_ERROR -> R.string.debug_network_error
    DebugRefreshResult.SERVER_ERROR -> R.string.debug_server_error
    DebugRefreshResult.INVALID_DATA -> R.string.debug_invalid_data
    DebugRefreshResult.RATE_LIMITED -> R.string.debug_rate_limited
    DebugRefreshResult.STORAGE_ERROR -> R.string.debug_storage_error
}
