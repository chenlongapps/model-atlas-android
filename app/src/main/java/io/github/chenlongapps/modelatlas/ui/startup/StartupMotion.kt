package io.github.chenlongapps.modelatlas.ui.startup

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.dp

internal object StartupMotion {
    const val LogoScale = 1.15f
    const val InitialScale = 0.98f
    const val LogoEnd = 220
    const val CardStagger = 30
    const val LastCardDelay = 100
    val title = Entrance(60, 280, 12)
    val controls = Entrance(100, 280, 14)
    val card = Entrance(140, 300, 18)
    val navigation = Entrance(120, 350, 16)
    val End = card.start + LastCardDelay + card.duration
    val clock = tween<Float>(End, easing = LinearEasing)
    private val lift = TargetBasedAnimation(
        animationSpec = spring<Float>(dampingRatio = 0.82f, stiffness = 330f, visibilityThreshold = 0.0001f),
        typeConverter = Float.VectorConverter,
        initialValue = 0f,
        targetValue = 1f,
    )

    fun exit(ms: Float) = LinearOutSlowInEasing.transform((ms / LogoEnd).coerceIn(0f, 1f))

    fun navigationLift(ms: Float): Float {
        val elapsed = ms - navigation.start
        return when {
            elapsed <= 0 -> 0f
            elapsed >= navigation.duration -> 1f
            else -> lift.getValueFromNanos((elapsed * 1_000_000).toLong())
        }
    }

    class Entrance(val start: Int, val duration: Int, offsetDp: Int) {
        val offset = offsetDp.dp

        fun progress(ms: Float, index: Int = 0): Float {
            val delay = (index * CardStagger).coerceAtMost(LastCardDelay)
            return LinearOutSlowInEasing.transform(((ms - start - delay) / duration).coerceIn(0f, 1f))
        }
    }
}
