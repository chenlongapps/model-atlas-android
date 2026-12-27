package io.github.chenlongapps.modelatlas.ui.update

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.update.ApkInstaller
import io.github.chenlongapps.modelatlas.update.AppUpdateManager
import io.github.chenlongapps.modelatlas.update.AppUpdateState
import io.github.chenlongapps.modelatlas.update.Stage
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

@HiltViewModel
internal class AppUpdateViewModel @Inject constructor(val updates: AppUpdateManager) : ViewModel()

@Composable
internal fun UpdateHost(firstDraw: State<Boolean>, content: @Composable () -> Unit) {
    val updates = hiltViewModel<AppUpdateViewModel>().updates
    val state = updates.state.collectAsStateWithLifecycle()
    var show by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(updates) {
        snapshotFlow { firstDraw.value }.first { it }
        delay(1500)
        updates.start()
    }
    val entry = remember(updates, state) {
        val row = derivedStateOf(structuralEqualityPolicy()) {
            with(state.value) { UpdateRow(R.string.update_title, stage.label, current, badge) }
        }
        UpdateEntry(row) {
            show = true
            if (state.value.release == null) updates.checkNow()
        }
    }
    CompositionLocalProvider(LocalUpdate provides entry, content = content)
    if (show) UpdateRoute(updates, state.value) { show = false }
}

@Composable
private fun UpdateRoute(
    updates: AppUpdateManager,
    state: AppUpdateState,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    val installer = remember(context) { ApkInstaller(context) }
    var launching by rememberSaveable { mutableStateOf(false) }
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        launching = false
    }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var returned by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        returned = true
    }
    // 授权期间进程重建时，等同一安装包重新校验完成再继续。
    LaunchedEffect(returned, state.stage, state.release) {
        if (!returned || state.stage in setOf(Stage.Idle, Stage.Checking, Stage.Verifying)) {
            return@LaunchedEffect
        }
        returned = false
        launching = pending != null && pending == state.release?.sha256 &&
            installer.launch(updates, null, system::launch)
        pending = null
    }
    AppUpdateDialog(
        state, dismiss,
        later = updates::later,
        check = { updates.checkNow() }, download = updates::download, cancel = updates::cancel,
        install = {
            if (!launching) {
                launching = installer.launch(updates, {
                    pending = state.release?.sha256
                    permission.launch(it)
                }, system::launch)
            }
        },
    )
}
