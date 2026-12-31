package io.github.chenlongapps.modelatlas.ui.transition

import androidx.compose.animation.SharedTransitionScope.SharedContentState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.roundToIntSize
import androidx.compose.ui.unit.toSize

/**
 * 配合 sharedBounds 的 RemeasureToBounds，保持身份内容按原宽排版、等比缩放。
 * Compose 1.13.1 的 scaleToBounds 只在已匹配的预布局中记录尺寸。详情在惰性列表
 * 子组合中加入时，来源可能已完成预布局，首次匹配的绘制会用到无效尺寸。
 * 因此从未匹配时就记录约束，并直接使用本次测量的内容尺寸。
 */
@Composable
internal fun Modifier.scaleSharedIdentity(
    state: SharedContentState,
    contentScale: ContentScale = ContentScale.FillWidth,
    alignment: Alignment = Alignment.Center,
): Modifier = then(remember(state, contentScale, alignment) {
    var original: Constraints? = null
    Modifier.layout { measurable, constraints ->
        if (isLookingAhead) original = constraints
        val content = measurable.measure(if (state.isMatchFound) original ?: constraints else constraints)
        val natural = IntSize(content.width, content.height)
        val size = constraints.constrain(natural)
        layout(size.width, size.height) {
            if (size == natural || content.width == 0 || content.height == 0) {
                content.place(0, 0)
            } else {
                val scale = contentScale.computeScaleFactor(natural.toSize(), size.toSize()).scaleX
                val scaled = (natural.toSize() * scale).roundToIntSize()
                val offset = alignment.align(scaled, size, layoutDirection)
                content.placeWithLayer(offset) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                }
            }
        }
    }
})
