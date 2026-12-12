package io.github.chenlongapps.modelatlas.ui.startup

import android.animation.ValueAnimator
import android.window.SplashScreen
import android.window.SplashScreenView
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.util.lerp

internal val LocalStartup = compositionLocalOf<StartupTransition?> { null }

internal enum class StartupPhase { SystemSplash, InitialSnapshot, ContentEntrance, ContentReady }

internal fun catalogPhase(loading: Boolean, entering: Boolean) = when {
    loading -> StartupPhase.InitialSnapshot
    entering -> StartupPhase.ContentEntrance
    else -> StartupPhase.ContentReady
}

internal class StartupTransition(screen: SplashScreen? = null) {
    private var splash: SplashScreenView? = null
    private val clock = Animatable(0f)
    private var visibleCards = 0
    private var phase by mutableStateOf(
        if (screen == null) StartupPhase.ContentEntrance else StartupPhase.SystemSplash,
    )
    private val finished get() = phase == StartupPhase.ContentReady
    val active get() = phase == StartupPhase.ContentEntrance

    init {
        screen?.setOnExitAnimationListener { view ->
            screen.clearOnExitAnimationListener()
            if (finished || !ValueAnimator.areAnimatorsEnabled()) {
                view.remove()
                finish()
            } else {
                splash = view
                // 仅在系统将不透明开屏交给应用后挂载入场图层。无开屏时直接显示首页。
                phase = StartupPhase.ContentEntrance
            }
        }
    }

    @Composable
    fun Play(list: LazyListState) {
        LaunchedEffect(this, list) {
            try {
                // 固定首屏槽位，骨架替换成真实数据时沿用同一进度。
                visibleCards = list.layoutInfo.visibleItemsInfo.count {
                    it.contentType == CatalogCard
                }.takeIf { it > 0 } ?: InitialCardSlots
                clock.animateTo(StartupMotion.End.toFloat(), StartupMotion.clock) {
                    splash?.let { view ->
                        val progress = StartupMotion.exit(value)
                        view.iconView?.apply {
                            scaleX = lerp(1f, StartupMotion.LogoScale, progress)
                            scaleY = scaleX
                        }
                        view.alpha = 1f - progress
                        if (value >= StartupMotion.LogoEnd) removeSplash()
                    }
                }
            } finally {
                finish()
            }
        }
    }

    private fun removeSplash() {
        splash?.remove()
        splash = null
    }

    fun finish() {
        phase = StartupPhase.ContentReady
        removeSplash()
    }

    fun cardHasEntered(index: Int): Boolean =
        index >= visibleCards || StartupMotion.card.progress(clock.value, index) > 0f

    fun layer(entrance: StartupMotion.Entrance, index: Int = 0): Modifier = Modifier.graphicsLayer {
        val ms = clock.value
        if (finished || (entrance === StartupMotion.card && ms > 0f && index >= visibleCards)) {
            return@graphicsLayer
        }
        alpha = entrance.progress(ms, index)
        val position = if (entrance === StartupMotion.navigation) StartupMotion.navigationLift(ms) else alpha
        translationY = entrance.offset.toPx() * (1f - position)
        scaleX = lerp(StartupMotion.InitialScale, 1f, position)
        scaleY = scaleX
    }

    companion object {
        // 延迟骨架期间还没有可测量的卡片，给随后出现的首屏保留同一时间轴。
        const val InitialCardSlots = 6
        const val CatalogCard = "catalog-card"
        private var firstActivity = true

        fun install(screen: SplashScreen, restored: Boolean): StartupTransition? {
            if (!firstActivity) return null
            firstActivity = false
            return if (restored || !ValueAnimator.areAnimatorsEnabled()) null else StartupTransition(screen)
        }
    }
}

internal fun Modifier.startup(
    transition: StartupTransition?,
    entrance: StartupMotion.Entrance,
    index: Int = 0,
): Modifier = if (transition == null) this else then(transition.layer(entrance, index))
