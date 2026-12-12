package io.github.chenlongapps.modelatlas.ui.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlin.math.abs
import kotlinx.coroutines.launch

internal val assistantReleaseSpring = spring<Float>(dampingRatio = 0.32f, stiffness = 1000f, visibilityThreshold = 0.003f)
private val pressSpring = spring<Float>(dampingRatio = 1f, stiffness = 3600f, visibilityThreshold = 0.003f)
private val cancelSpring = spring<Float>(dampingRatio = 1f, stiffness = 1200f, visibilityThreshold = 0.003f)
private val lightReleaseSpring = spring<Float>(dampingRatio = 0.65f, stiffness = 1600f, visibilityThreshold = 0.003f)

// 同帧按下、松开也保留尚未完成的放大动量，不等待按下动画结束。
internal fun assistantReleaseVelocity(value: Float, depth: Float) =
    46f * (depth - value).coerceIn(0f, depth)

internal class AssistantButtonMotion {
    val interactions = MutableInteractionSource()
    val pressure = Animatable(0f)

    // 接近圆钮时随遮罩略微张开。正反方向共用同一条曲线，按住时以触摸为准。
    fun deformation(progress: Float): Float {
        val load = pressure.value
        val t = (progress / 0.18f).coerceIn(0f, 1f)
        val pulse = 4f * t * (1f - t)
        return (load + 0.22f * pulse * (1f - abs(load)).coerceAtLeast(0f)).coerceIn(-0.41f, 1f)
    }
}

internal fun assistantScaleX(load: Float) = 1f + load * 0.06f
internal fun assistantScaleY(load: Float) = 1f + load * 0.04f

@Composable
internal fun rememberAssistantButtonMotion(light: Boolean): AssistantButtonMotion {
    val motion = remember { AssistantButtonMotion() }
    val lightweight = rememberUpdatedState(light)
    LaunchedEffect(motion) {
        var active: PressInteraction.Press? = null
        var depth = 1f
        val pressure = motion.pressure
        motion.interactions.interactions.collect { event ->
            when {
                event is PressInteraction.Press -> {
                    active = event
                    val target = if (lightweight.value) 0.45f else 1f
                    depth = target
                    launch { pressure.animateTo(target, pressSpring) }
                }
                event is PressInteraction.Release && event.press === active -> {
                    active = null
                    val spec = if (depth < 1f) lightReleaseSpring else assistantReleaseSpring
                    val velocity = assistantReleaseVelocity(pressure.value, depth)
                    launch { pressure.animateTo(0f, spec, initialVelocity = velocity) }
                }
                event is PressInteraction.Cancel && event.press === active -> {
                    active = null
                    launch { pressure.animateTo(0f, cancelSpring, initialVelocity = 0f) }
                }
            }
        }
    }
    return motion
}
