package io.github.chenlongapps.modelatlas

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.github.chenlongapps.modelatlas.data.remote.atlas.AtlasLogoStore
import io.github.chenlongapps.modelatlas.ui.ModelAtlasApp
import io.github.chenlongapps.modelatlas.ui.components.LocalLogoCatalog
import io.github.chenlongapps.modelatlas.ui.modellist.ModelListViewModel
import io.github.chenlongapps.modelatlas.ui.startup.LocalStartup
import io.github.chenlongapps.modelatlas.ui.startup.StartupTransition
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import io.github.chenlongapps.modelatlas.ui.settings.AppearanceScreen
import io.github.chenlongapps.modelatlas.ui.settings.AppearanceViewModel
import javax.inject.Inject

private const val LARGE_SCREEN_SMALLEST_WIDTH_DP = 600

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var logos: AtlasLogoStore
    private val appearance: AppearanceViewModel by viewModels()
    private var startup: StartupTransition? = null
    private var lastOrientationRequest: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startup = StartupTransition.install(splashScreen, restored = savedInstanceState != null)
        updateRequestedOrientation(resources.configuration, isInMultiWindowMode)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        // 平台启动画面保留到主题首次组合完成；偏好首读由 ViewModel 限时 1.5 秒。
        var readyToDraw = false
        val root = window.decorView
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!readyToDraw) return false
                root.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
        // 主题首读和目录首读并行，首帧条件仍只依赖主题。
        val appearanceState = appearance.uiState
        val catalog = viewModels<ModelListViewModel>().value
        setContent {
            val state by appearanceState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val dark = state.appearance.mode.isDark(systemDark)
            ModelAtlasTheme(appearance = state.appearance) {
                val background = MaterialTheme.colorScheme.surfaceContainerLowest.toArgb()
                SideEffect {
                    val bars = WindowCompat.getInsetsController(window, window.decorView)
                    bars.isAppearanceLightStatusBars = !dark
                    bars.isAppearanceLightNavigationBars = !dark
                    window.setBackgroundDrawable(background.toDrawable())
                    readyToDraw = state.startupComplete
                }
                LaunchedEffect(state.hasReadError, state.hasWriteError) {
                    val message = when {
                        state.hasReadError -> R.string.appearance_read_error
                        state.hasWriteError -> R.string.appearance_write_error
                        else -> null
                    }
                    message?.let { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show() }
                }
                if (state.startupComplete) {
                    val logoCatalog by logos.catalog.collectAsStateWithLifecycle()
                    CompositionLocalProvider(
                        LocalLogoCatalog provides logoCatalog,
                        LocalStartup provides startup?.takeIf { it.active },
                    ) {
                        ModelAtlasApp(
                            modelListViewModel = catalog,
                            navigationAutoHideEnabled = state.appearance.navigationAutoHideEnabled,
                            themeMode = state.appearance.mode,
                            onNavigationAutoHideChange = appearance::setNavigationAutoHideEnabled,
                            settingsEditable = state.canEdit,
                            settingsReadError = state.hasReadError,
                            onRetrySettings = appearance::retry,
                            appearanceContent = { onBack ->
                                AppearanceScreen(
                                    uiState = state,
                                    onBack = onBack,
                                    onMode = appearance::setMode,
                                    onSystemColors = appearance::useSystemColors,
                                    onPreset = appearance::selectPreset,
                                    onRestoreCustom = appearance::restoreCustomColor,
                                    onHue = appearance::setHue,
                                    onFlush = appearance::flushPending,
                                    onRetry = appearance::retry,
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateRequestedOrientation(newConfig, isInMultiWindowMode)
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        updateRequestedOrientation(newConfig, isInMultiWindowMode)
    }

    private fun updateRequestedOrientation(configuration: Configuration, inMultiWindow: Boolean) {
        val smallestWidthDp = configuration.smallestScreenWidthDp
        val orientation = if (!inMultiWindow && smallestWidthDp in 1 until LARGE_SCREEN_SMALLEST_WIDTH_DP) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        // 大屏上的系统返回值可能已忽略旧请求，仍需显式解除竖屏锁定。
        if (lastOrientationRequest == orientation) return
        requestedOrientation = orientation
        lastOrientationRequest = orientation
    }

    override fun onPause() {
        startup?.finish()
        appearance.flushPending()
        super.onPause()
    }
}
