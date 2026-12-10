package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.components.BrandLogoShape
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Layout
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

private val SkeletonTextShape = RoundedCornerShape(4.dp)

/** 分页器保留页面组合时，隐藏页不应继续运行装饰动画。 */
internal val LocalModelListVisible = staticCompositionLocalOf { true }

/** 整个骨架列表共用一个时钟；动画值只在绘制阶段读取，不逐帧重组卡片。 */
@Composable
internal fun rememberModelSkeletonShimmer(isLoading: Boolean): State<Float> {
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (!isLoading || !LocalModelListVisible.current || LocalInspectionMode.current ||
        !lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    ) {
        return rememberUpdatedState(-1f)
    }
    // InfiniteTransition 遵循系统 MotionDurationScale；关闭动画时保留静态占位。
    return rememberInfiniteTransition(label = "model-skeleton").animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmer-progress",
    )
}

@Composable
internal fun ModelCardSkeleton(
    shimmerProgress: State<Float>,
    index: Int,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val loadingLabel = stringResource(R.string.model_list_loading)
    val density = LocalDensity.current
    val titleHeight = with(density) { MaterialTheme.typography.titleMedium.lineHeight.toDp() }
    val labHeight = with(density) { MaterialTheme.typography.bodyMedium.lineHeight.toDp() }
    val metricHeight = with(density) { MaterialTheme.typography.bodySmall.lineHeight.toDp() }
        .coerceAtLeast(Dimensions.CompactIcon)
    Card(
        modifier = modifier.fillMaxWidth().testTag("model-skeleton:$index")
            .clearAndSetSemantics {
                // 整组骨架只提供一个加载节点，不将占位形状当成模型或操作朗读。
                if (index == 0) {
                    contentDescription = loadingLabel
                    liveRegion = LiveRegionMode.Polite
                    progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                }
            },
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Column(
            modifier = Modifier.padding(Layout.CatalogCardPadding),
            verticalArrangement = Arrangement.spacedBy(Spacing.CardSectionGap),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap)) {
                SkeletonBlock(shimmerProgress, Modifier.size(Dimensions.BrandLogo), shape = BrandLogoShape)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(Spacing.TextGap),
                ) {
                    SkeletonBlock(shimmerProgress, Modifier.fillMaxWidth(0.9f).height(titleHeight))
                    SkeletonBlock(shimmerProgress, Modifier.fillMaxWidth(0.65f).height(labHeight))
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
                verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
            ) {
                listOf(88.dp, 64.dp, 56.dp).forEach { width ->
                    SkeletonBlock(shimmerProgress, Modifier.width(width).height(metricHeight))
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
                verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonModalityGroup(shimmerProgress)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SkeletonBlock(shimmerProgress, Modifier.size(Dimensions.SmallIcon))
                    SkeletonModalityGroup(shimmerProgress)
                }
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
                verticalArrangement = Arrangement.spacedBy(Spacing.TextGap),
            ) {
                listOf(64.dp, 64.dp, 112.dp).forEach { width ->
                    SkeletonBlock(shimmerProgress, Modifier.width(width).height(titleHeight))
                }
            }
        }
    }
}

@Composable
private fun SkeletonModalityGroup(shimmerProgress: State<Float>) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
        repeat(2) {
            Box(
                Modifier.modelSkeletonPlaceholder(shimmerProgress, MaterialTheme.shapes.small)
                    .padding(Layout.BadgePadding),
            ) {
                Spacer(Modifier.size(Dimensions.CompactIcon))
            }
        }
    }
}

@Composable
private fun SkeletonBlock(
    shimmerProgress: State<Float>,
    modifier: Modifier,
    shape: Shape = SkeletonTextShape,
) {
    Box(modifier.modelSkeletonPlaceholder(shimmerProgress, shape))
}

/** 保留真实控件的测量结果，仅以占位轮廓替代绘制和读屏语义。调用方仍须禁用交互。 */
@Composable
internal fun Modifier.modelSkeletonPlaceholder(
    shimmerProgress: State<Float>?,
    shape: Shape,
): Modifier {
    if (shimmerProgress == null) return this
    val colors = MaterialTheme.colorScheme
    val baseColor = colors.onSurface.copy(alpha = 0.08f)
    val highlightColor = colors.onSurface.copy(alpha = 0.16f)
    return clearAndSetSemantics {}.drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawWithContent {
            val progress = shimmerProgress.value
            if (progress < 0f) {
                drawOutline(outline, color = baseColor)
            } else {
                val offset = size.width * progress
                drawOutline(
                    outline = outline,
                    brush = Brush.linearGradient(
                        colors = listOf(baseColor, highlightColor, baseColor),
                        start = Offset(offset - size.width, 0f),
                        end = Offset(offset, size.height),
                    ),
                )
            }
        }
    }
}
