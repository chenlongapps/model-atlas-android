package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

internal object CatalogMotion {
    const val Fast = 120
    const val Standard = 200
    const val Emphasized = 280
    const val FadeIn = 160
    const val FadeOut = 180
    const val Stagger = 16
    const val SubtleScale = .98f
    val RevealDistance = 8.dp
    val placement = spring<IntOffset>(dampingRatio = .88f, stiffness = 380f)
    val favorite = spring<Float>(dampingRatio = .78f, stiffness = 520f)
    val resize = tween<IntSize>(Standard)
    val exit = tween<Float>(FadeOut)
}
