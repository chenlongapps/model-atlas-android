package io.github.chenlongapps.modelatlas.ui.navigation

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.runtimeShaderEffect
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.roundToInt
import kotlin.math.tanh

internal data class NavigationLensLayers(
    val plate: Boolean = true,
    val light: Boolean = true,
    val ink: Boolean = true,
    val refraction: Boolean = true,
    val rim: Boolean = true,
    val shadow: Boolean = true,
    val overlay: (@Composable BoxScope.(NavigationLensMotion, NavigationTabGeometry) -> Unit)? = null,
)

/** 标签在内缩坐标系中，光场、取样和透镜布局都用完整底板坐标。只在此处取整。 */
internal fun NavigationLensMotion.frame(tabs: NavigationTabGeometry, height: Int, inset: Int): IntRect {
    val lens = geometry(tabs, (height - 2 * inset).coerceAtLeast(1).toFloat())
    val w = lens.width.roundToInt().coerceAtLeast(1)
    val h = lens.height.roundToInt().coerceAtLeast(1)
    val left = inset + lens.left.roundToInt()
    val top = ((height - h) / 2f).roundToInt()
    return IntRect(left, top, left + w, top + h)
}

internal const val LightRadiusFactor = 1.24f
internal const val SamplePadding = 2

/** 光场只在完整底板处裁一次。使用源上合成，离屏透明层与直接绘制的结果一致。 */
internal fun Modifier.navigationPressLight(
    tabs: NavigationTabGeometry,
    motion: NavigationLensMotion,
    visible: Boolean,
): Modifier = clip(CircleShape).drawWithCache {
    val radius = size.height.coerceAtLeast(1f)
    val brush = Brush.radialGradient(
        0f to Color.White,
        0.38f to Color.White.copy(alpha = 0.86f),
        0.72f to Color.White.copy(alpha = 0.26f),
        1f to Color.Transparent,
        center = Offset.Zero,
        radius = radius,
    )
    onDrawBehind {
        val activity = motion.optics.activity
        if (visible && activity > 0f) {
            val frame = motion.frame(tabs, size.height.roundToInt(), NavigationCapsuleInset.roundToPx())
            withTransform({
                translate(frame.left + frame.width / 2f, frame.top + frame.height / 2f)
                scale(frame.width * LightRadiusFactor / radius, frame.height * LightRadiusFactor / radius, Offset.Zero)
            }) {
                drawCircle(brush, radius, Offset.Zero, alpha = 0.17f * activity)
            }
        }
    }
}

@Composable
internal fun Modifier.navigationLens(
    backdrop: Backdrop?,
    motion: NavigationLensMotion,
    direction: Float,
    surfaceInk: Color,
    fallbackColor: Color,
    layers: NavigationLensLayers,
): Modifier = if (backdrop == null) {
    drawBehind {
        val outline = motion.lensShape(direction).createOutline(size, layoutDirection, this)
        drawOutline(outline, fallbackColor)
    }
} else {
    then(remember(backdrop, motion, direction, surfaceInk, layers) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { motion.lensShape(direction) },
            effects = {
                if (layers.refraction && size.isSpecified && size.minDimension > 0f) {
                    val optics = motion.optics
                    val outline = motion.lensShape(direction)
                    val left = outline.topStart.toPx(size, this)
                    val right = outline.topEnd.toPx(size, this)
                    val band = optics.band.dp.toPx().coerceAtMost(size.minDimension * 0.32f)
                    val amount = optics.displacement.dp.toPx().coerceAtMost(band * 0.52f)
                    padding = SamplePadding.toFloat()
                    runtimeShaderEffect("NavigationRim", NavigationRefraction, "content") {
                        setFloatUniform("extent", size.width / 2f, size.height / 2f)
                        setFloatUniform("radii", left, right)
                        setFloatUniform("margin", padding)
                        setFloatUniform("band", band)
                        setFloatUniform("amount", amount)
                        setFloatUniform("activity", optics.activity)
                        setFloatUniform("drift", tanh(motion.velocity * direction / 6f))
                    }
                }
            },
            highlight = {
                if (!layers.rim) null else {
                    val angle = 45f + 24f * tanh(motion.velocity * direction / 6f)
                    Highlight(alpha = motion.optics.highlight, style = HighlightStyle.Default(angle = angle))
                }
            },
            shadow = {
                if (layers.shadow) Shadow(radius = 12.dp, alpha = 0.2f + 0.28f * motion.optics.activity) else null
            },
            innerShadow = {
                if (layers.shadow) InnerShadow(radius = 5.dp, alpha = 0.32f * motion.optics.activity) else null
            },
            onDrawBackdrop = { draw -> if (layers.refraction) draw() },
            onDrawSurface = {
                if (layers.refraction) drawRect(surfaceInk, alpha = motion.optics.tint)
            },
        )
    })
}

// 在透镜局部坐标中按实际左右半径求法线。边缘向内取样，中心原样透传；
// 色差独立限幅，避免把高对比文字按整个折射距离分离成彩色副本。
// 光从斜上方入射。弧面两极聚光、侧面略收暗，与外圈反光一起随运动偏转。
private const val NavigationRefraction = """
uniform shader content;
uniform float2 extent;
uniform float2 radii;
uniform float margin;
uniform float band;
uniform float amount;
uniform float activity;
uniform float drift;

half4 main(float2 xy) {
    float2 p = xy - margin - extent;
    float r = p.x < 0.0 ? radii.x : radii.y;
    float2 q = abs(p) - extent + r;
    float2 corner = max(q, 0.0);
    float d = length(corner) + min(max(q.x, q.y), 0.0) - r;
    if (d <= -band) return content.eval(xy);
    float2 n = sign(p) * corner / max(length(corner), 0.001);
    float t = smoothstep(-band, 0.0, d);
    float2 uv = xy - n * amount * t;
    half4 pixel = content.eval(uv);
    if (activity > 0.0) {
        float2 split = n * (0.32 * activity * t);
        pixel.r = content.eval(uv + split).r;
        pixel.b = content.eval(uv - split).b;
        float facing = dot(n, normalize(float2(0.62 - 0.52 * drift, 1.0)));
        float focus = facing * facing;
        float rim = activity * t * t;
        pixel.rgb *= 1.0 - 0.11 * rim * (1.0 - focus);
        pixel.rgb = mix(pixel.rgb, half3(pixel.a), 0.21 * rim * focus * focus);
    }
    return pixel;
}
"""
