package io.github.chenlongapps.modelatlas.ui.navigation

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.abs

/** 胶囊接住一片跟随透镜的光；按住时在透镜中心扩散。 */
internal fun Modifier.navigationPressLight(
    tabs: NavigationTabGeometry,
    motion: NavigationLensMotion,
): Modifier = clip(CircleShape).drawWithCache {
    val radius = size.height * 1.5f
    val brush = Brush.radialGradient(
        0f to Color.White,
        0.5f to Color.White,
        1f to Color.Transparent,
        center = Offset.Zero,
        radius = radius,
    )
    onDrawBehind {
        val progress = motion.press.coerceIn(0f, 1f)
        if (progress > 0f) {
            val x = tabs.logicalX(tabs.center(motion.position))
            drawRect(Color.White, alpha = 0.08f * progress, blendMode = BlendMode.Plus)
            translate(x, center.y) {
                drawCircle(brush, radius, Offset.Zero, alpha = 0.15f * progress, blendMode = BlendMode.Plus)
            }
        }
    }
}

/**
 * 透镜只负责前景与光学；位置、宽度和高度由 [NavigationLensMotion] 在布局阶段给出。
 * 形状每帧按前后边缘差轻微改变后沿圆角，前沿保持完整胶囊，拖尾因此不是刚性平移。
 */
@Composable
internal fun Modifier.navigationLens(
    backdrop: Backdrop?,
    motion: NavigationLensMotion,
    direction: Float,
    surfaceInk: Color,
    fallbackColor: Color,
): Modifier = if (backdrop == null) {
    drawBehind {
        val outline = motion.lensShape(direction).createOutline(size, layoutDirection, this)
        drawOutline(outline, fallbackColor)
    }
} else {
    then(remember(backdrop, motion, direction, surfaceInk) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { motion.lensShape(direction) },
            effects = {
                val progress = motion.press.coerceIn(0f, 1f)
                val speed = (abs(motion.velocity) / 3.5f).coerceIn(0f, 1f)
                lens(
                    (5f + 5f * progress + 0.6f * speed).dp.toPx()
                        .coerceAtMost(size.minDimension * 0.45f),
                    (8f + 6f * progress + 1.4f * speed).dp.toPx(),
                    chromaticAberration = true,
                )
            },
            highlight = {
                val speed = (abs(motion.velocity) / 4f).coerceIn(0f, 1f)
                Highlight.Default.copy(
                    alpha = (0.45f + 0.55f * motion.press.coerceIn(0f, 1f) + 0.08f * speed)
                        .coerceIn(0f, 1f),
                )
            },
            shadow = {
                Shadow(radius = 12.dp, alpha = 0.2f + 0.5f * motion.press.coerceIn(0f, 1f))
            },
            innerShadow = {
                // 按压时保留一点边缘深度，但不要变成黑色实心圆。
                InnerShadow(radius = 8.dp, alpha = 0.35f * motion.press.coerceIn(0f, 1f))
            },
            onDrawSurface = {
                val progress = motion.press.coerceIn(0f, 1f)
                val speed = (abs(motion.velocity) / 4f).coerceIn(0f, 1f)
                drawRect(surfaceInk, alpha = 0.10f * (1f - progress) + 0.03f * progress)
                drawRect(Color.White, alpha = 0.10f * progress + 0.03f * speed)
            },
        )
    })
}
