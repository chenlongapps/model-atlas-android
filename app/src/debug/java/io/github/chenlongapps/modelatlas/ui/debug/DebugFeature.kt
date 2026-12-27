package io.github.chenlongapps.modelatlas.ui.debug

import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.content.pm.PackageInfoCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.model.ModelInfoBadge
import io.github.chenlongapps.modelatlas.ui.modellist.ModelListViewModel
import io.github.chenlongapps.modelatlas.ui.settings.SettingsActionEntry
import io.github.chenlongapps.modelatlas.ui.update.DebugUpdateViewModel

internal object DebugFeature {
    val settingsEntry: SettingsActionEntry? = SettingsActionEntry(
        R.string.debug_settings_label, R.drawable.ic_debug, "settings-debug",
    )

    /** 模型页标题旁的构建标识，只有 Debug 包含标签与文案。 */
    @Composable
    fun TitleBadge() {
        ModelInfoBadge(
            text = stringResource(R.string.debug_build_tag),
            modifier = Modifier.testTag("debug-build-tag"),
        )
    }

    @Composable
    fun Content(
        isVisible: Boolean,
        onBack: () -> Unit,
        onOpenDatabase: () -> Unit,
        onOpenComponents: () -> Unit,
    ) {
        val viewModel: DebugViewModel = hiltViewModel()
        val updateModel: DebugUpdateViewModel = hiltViewModel()
        val update by updateModel.state.collectAsStateWithLifecycle()
        val catalogViewModel: ModelListViewModel = hiltViewModel()
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val info = remember(context) {
            val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
            DebugDeviceInfo(
                versionName = pkg.versionName.orEmpty(),
                versionCode = PackageInfoCompat.getLongVersionCode(pkg),
                applicationId = context.packageName,
                debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
                manufacturer = Build.MANUFACTURER,
                model = Build.MODEL,
                androidVersion = Build.VERSION.RELEASE,
                apiLevel = Build.VERSION.SDK_INT,
            )
        }
        // 只在调试页可见时读取本地统计，不自动联网。
        LaunchedEffect(viewModel, isVisible) { if (isVisible) viewModel.readStatistics() }
        DebugScreen(
            state, info, viewModel::readStatistics,
            onRefresh = { viewModel.refresh(onRefreshed = catalogViewModel::onCatalogRefreshedExternally) },
            onBack = onBack,
            onOpenDatabase = onOpenDatabase,
            onOpenComponents = onOpenComponents,
            onMeasureLatency = viewModel::measureLatency,
            update = update,
            onCheckUpdate = updateModel::check,
            onDownloadUpdate = updateModel::download,
            onCancelDownload = updateModel::cancelDownload,
        )
    }

    @Composable
    fun DatabaseContent(onClose: () -> Unit) {
        val viewModel: DebugDatabaseViewModel = hiltViewModel()
        val catalogViewModel: ModelListViewModel = hiltViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        LaunchedEffect(viewModel) { if (viewModel.state.value.overview == null) viewModel.loadOverview() }
        val back = { if (viewModel.back()) onClose() }
        val backState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
        NavigationBackHandler(state = backState, isBackEnabled = true, onBackCompleted = back)
        DebugDatabaseScreen(state, DatabaseActions(
            back = back,
            openTable = viewModel::openTable,
            search = viewModel::search,
            page = { viewModel.loadPage(it) },
            openRow = viewModel::openRow,
            create = viewModel::create,
            edit = viewModel::edit,
            change = viewModel::change,
            save = { viewModel.save(catalogViewModel::onCatalogMutatedExternally) },
            requestDelete = viewModel::requestDelete,
            dismissDelete = viewModel::dismissDelete,
            delete = { viewModel.delete(catalogViewModel::onCatalogMutatedExternally) },
            dismissDiscard = viewModel::dismissDiscard,
            discard = viewModel::discard,
            retry = viewModel::retry,
        ))
    }

    @Composable
    fun ComponentsContent(onClose: () -> Unit) {
        DebugComponentsRoute(onBack = onClose)
    }
}

@Composable
internal fun DebugComponentsRoute(
    onBack: () -> Unit,
    viewModel: DebugComponentsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.load() }
    val backState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
    NavigationBackHandler(state = backState, isBackEnabled = true, onBackCompleted = onBack)
    DebugComponentsScreen(state, onBack = onBack, onRetry = viewModel::load)
}
