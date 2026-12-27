package io.github.chenlongapps.modelatlas.ui.update

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.update.AppUpdateManager
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

@HiltViewModel
internal class AppUpdateViewModel @Inject constructor(val updates: AppUpdateManager) : ViewModel()

@Composable
internal fun UpdateHost(
    firstDraw: State<Boolean>,
    updates: AppUpdateManager = hiltViewModel<AppUpdateViewModel>().updates,
    content: @Composable () -> Unit,
) {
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
