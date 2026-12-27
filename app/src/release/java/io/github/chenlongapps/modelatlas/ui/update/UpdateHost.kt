package io.github.chenlongapps.modelatlas.ui.update

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import io.github.chenlongapps.modelatlas.update.ApkInstaller
import io.github.chenlongapps.modelatlas.update.AppUpdateManager
import io.github.chenlongapps.modelatlas.update.AppUpdateState
import io.github.chenlongapps.modelatlas.update.Stage

@Composable
internal fun UpdateRoute(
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
