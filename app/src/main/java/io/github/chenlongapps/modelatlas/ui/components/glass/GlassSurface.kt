package io.github.chenlongapps.modelatlas.ui.components.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy

internal data class GlassStyle(
    val blurRadius: Dp = 4.dp,
    val lens: Lens? = Lens(16.dp, 32.dp),
    val vibrancy: Boolean = true,
    val tintAlpha: Float = 0.5f,
) {
    data class Lens(
        val refractionHeight: Dp,
        val refractionAmount: Dp,
        val chromaticAberration: Boolean = true,
    )

    companion object {
        val Standard = GlassStyle()
        // 光学参数不变，通过更实的着色弱化背后内容。
        val Subtle = Standard.copy(tintAlpha = 0.72f)
        val BottomBar = Standard.copy(lens = Lens(24.dp, 24.dp, chromaticAberration = false))
    }
}

/** 悬浮操作与选择器共用的高对比度底板，按钮自身保留 Material 点击和切换语义。 */
@Composable
internal fun Modifier.glassControl(backdrop: Backdrop?, shape: Shape = CircleShape): Modifier =
    glassSurface(backdrop, shape, GlassStyle.Subtle, tint = MaterialTheme.colorScheme.surfaceContainer)

/** 仅负责裁剪和绘制。无采样源或不支持特效时使用不透明的主题底色。 */
@Composable
internal fun Modifier.glassSurface(
    backdrop: Backdrop?,
    shape: Shape,
    style: GlassStyle = GlassStyle.Standard,
    tint: Color = MaterialTheme.colorScheme.background,
    fallbackColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    tintAnimationSpec: AnimationSpec<Color>? = null,
    /** 按压 0..1；读取应发生在绘制阶段，例如直接引用动效状态。 */
    lensLift: () -> Float = { 0f },
    surfaceLift: () -> Float = { 0f },
): Modifier {
    val currentLensLift = rememberUpdatedState(lensLift)
    val currentSurfaceLift = rememberUpdatedState(surfaceLift)
    if (backdrop == null || !glassEffectsAvailable()) {
        val fallback by glassTint(fallbackColor.copy(alpha = 1f), tintAnimationSpec)
        return clip(shape).drawBehind {
            drawRect(fallback)
            val lift = currentSurfaceLift.value().coerceIn(0f, 1f)
            if (lift > 0f) drawRect(Color.White, alpha = 0.08f * lift)
        }
    }
    // 着色在绘制阶段更新；切换底栏模式或发送状态不必重新配置折射和模糊。
    val overlay by glassTint(tint.copy(alpha = style.tintAlpha), tintAnimationSpec)
    val blurRadius = style.blurRadius
    // Backdrop 2.0 的 lens 不接受任意 Shape；其它形状保留裁剪、模糊和着色。
    val refraction = style.lens?.takeIf { shape is RoundedCornerShape || shape is AbsoluteRoundedCornerShape }
    val vibrant = style.vibrancy
    return then(remember(backdrop, shape, blurRadius, refraction, vibrant) {
        Modifier.clip(shape).drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                if (vibrant) vibrancy()
                blur(blurRadius.toPx())
                if (refraction != null) {
                    val lift = currentLensLift.value().coerceIn(0f, 1f)
                    lens(
                        // Keep the 2.0.0 shader's active band clear of the capsule's medial axis.
                        refraction.refractionHeight.toPx().coerceAtMost(size.minDimension * 0.45f) * (1f - 0.16f * lift),
                        refraction.refractionAmount.toPx() * (1f + 0.22f * lift),
                        chromaticAberration = refraction.chromaticAberration,
                    )
                }
            },
            onDrawSurface = {
                drawRect(overlay)
                val edge = currentLensLift.value().coerceIn(0f, 1f)
                if (edge > 0f) {
                    val width = (0.5f + 0.5f * edge).dp.toPx()
                    drawCircle(Color.White, size.minDimension / 2f - width, alpha = 0.32f * edge, style = Stroke(width))
                }
                val lift = currentSurfaceLift.value().coerceIn(0f, 1f)
                if (lift > 0f) drawRect(Color.White, alpha = 0.08f * lift)
            },
        )
    })
}

@Composable
private fun glassTint(target: Color, animationSpec: AnimationSpec<Color>?) =
    if (animationSpec != null) animateColorAsState(target, animationSpec, label = "Glass tint") else rememberUpdatedState(target)

@Composable
internal fun GlassSurface(
    backdrop: Backdrop?,
    shape: Shape,
    modifier: Modifier = Modifier,
    style: GlassStyle = GlassStyle.Standard,
    tint: Color = MaterialTheme.colorScheme.background,
    fallbackColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.glassSurface(backdrop, shape, style, tint, fallbackColor),
        contentAlignment = contentAlignment,
        content = content,
    )
}
