package io.github.chenlongapps.modelatlas.ui.navigation

import io.github.chenlongapps.modelatlas.ui.update.LocalUpdate
import io.github.chenlongapps.modelatlas.ui.update.updateBadge
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

internal val NavigationCapsuleInset = Spacing.ExtraSmall

internal data class GlassNavigationItem(
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    @param:DrawableRes val selectedIcon: Int,
    val tag: String,
) {
    companion object {
        val Models = GlassNavigationItem(R.string.nav_models, R.drawable.ic_nav_models_outline, R.drawable.ic_nav_models, "nav-models")
        val Benchmarks = GlassNavigationItem(R.string.nav_benchmarks, R.drawable.ic_nav_benchmarks_outline, R.drawable.ic_nav_benchmarks, "nav-benchmarks")
        val Favorites = GlassNavigationItem(R.string.nav_favorites, R.drawable.ic_favorite, R.drawable.ic_favorite_filled, "nav-favorites")
        val Compare = GlassNavigationItem(R.string.nav_compare, R.drawable.ic_compare, R.drawable.ic_compare_filled, "nav-compare")
        val Settings = GlassNavigationItem(R.string.nav_settings, R.drawable.ic_settings, R.drawable.ic_settings_filled, "nav-settings")
    }
}

/** The shared capsule supplies its existing material; the lens adds only foreground and optics. */
@Composable
internal fun NavigationCapsuleContent(
    pagerState: PagerState,
    motion: NavigationLensMotion,
    backdrop: Backdrop?,
    materialBackdrop: LayerBackdrop?,
    layers: NavigationLensLayers,
    onNavigate: suspend (Int) -> Unit,
    onModelsDoubleClick: () -> Unit,
    items: List<GlassNavigationItem>,
    minHeight: Dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val tick by rememberUpdatedState { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    val navigate by rememberUpdatedState(onNavigate)
    val spacing = if (items.size >= 5) 2.dp else 4.dp
    val spacingPx = with(density) { spacing.roundToPx().toFloat() }
    val geometry = remember(spacingPx, items.size, isRtl) {
        { width: Int -> NavigationTabGeometry(width.toFloat(), spacingPx, items.size, isRtl) }
    }
    val glass = backdrop != null && materialBackdrop != null
    val inkBackdrop = if (glass) rememberLayerBackdrop() else null
    val lightBackdrop = if (glass) rememberLayerBackdrop() else null
    val lensBackdrop = if (backdrop != null && materialBackdrop != null && inkBackdrop != null && lightBackdrop != null) {
        // 顺序与屏幕一致。页面补足浮出胶囊的部分，底板和光场各只回放一次。
        rememberCombinedBackdrop(backdrop, materialBackdrop, lightBackdrop, inkBackdrop)
    } else null

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val inset = with(density) { NavigationCapsuleInset.roundToPx() }
        val tabs = geometry((constraints.maxWidth - 2 * inset).coerceAtLeast(0))
        val tabInset = Modifier.padding(horizontal = NavigationCapsuleInset)
        val preferredLabelPadding = when {
            items.size >= 5 -> 2.dp
            items.size >= 4 -> 8.dp
            else -> 12.dp
        }
        val labelPadding = minOf(
            preferredLabelPadding,
            ((with(density) { tabs.itemWidth.toDp() } - Dimensions.MinTouchTarget) / 2).coerceAtLeast(0.dp),
        )
        val selected = pagerState.currentPage
        // 无玻璃时文字颜色跟随透镜预览；有玻璃时由透镜覆盖区自然着色，不额外翻转。
        val fallbackSelected = if (lensBackdrop == null) motion.visualSelected else selected
        val contentColor: (Int) -> Color = { index ->
            if (lensBackdrop == null && index == fallbackSelected) colors.onSecondaryContainer else colors.onSurface
        }
        val indicator: @Composable () -> Unit = {
            Box(Modifier.matchParentSize()) {
                NavigationLensIndicator(
                    tabs = tabs,
                    motion = motion,
                    backdrop = lensBackdrop,
                    layers = layers,
                    surfaceInk = colors.onSurface,
                    fallbackColor = colors.secondaryContainer,
                    modifier = Modifier.testTag("nav-indicator"),
                )
            }
        }
        if (lensBackdrop == null) indicator()
        else if (lightBackdrop != null) {
            Box(
                Modifier.matchParentSize().layerBackdrop(lightBackdrop)
                    .navigationPressLight(tabs, motion, layers.light),
            )
        }

        NavigationTabs(
            items, selected, spacing, minHeight, labelPadding,
            modifier = Modifier.fillMaxWidth().then(tabInset)
                .then(if (layers.ink) Modifier else Modifier.graphicsLayer { alpha = 0f })
                .selectableGroup().then(
                    if (enabled) Modifier.dragNavigationLens(motion, geometry, { tick() }) { motion.release(navigate) }
                    else Modifier,
                ),
            color = contentColor,
            iconTint = contentColor,
            filledIconTint = contentColor,
            motion = motion,
            enabled = enabled,
            onModelsDoubleClick = onModelsDoubleClick,
            onSelect = { index ->
                if (motion.select(index, navigate)) tick()
            },
        )
        if (inkBackdrop != null) {
            // Record the themed ink independently: no input or accessibility nodes in this row.
            NavigationTabs(
                items, selected, spacing, minHeight, labelPadding,
                modifier = Modifier.matchParentSize().then(tabInset)
                    .clearAndSetSemantics {}
                    .graphicsLayer { alpha = 0f }
                    .layerBackdrop(inkBackdrop),
                color = { colors.primary },
                iconTint = { colors.primary },
                filledIconTint = { colors.primary },
                motion = motion,
            )
            indicator()
        }
        layers.overlay?.invoke(this, motion, tabs)
    }
}

/**
 * 透镜本体：外层参与 Box 测量，内部按弹簧几何放置一个可变宽高的玻璃节点。
 * 测试标签挂在真正的透镜节点上，因此拖动中间帧读取到的就是透镜实际边界。
 */
@Composable
private fun NavigationLensIndicator(
    tabs: NavigationTabGeometry,
    motion: NavigationLensMotion,
    backdrop: Backdrop?,
    layers: NavigationLensLayers,
    surfaceInk: Color,
    fallbackColor: Color,
    modifier: Modifier = Modifier,
) {
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            Box(
                modifier
                    .fillMaxSize()
                    .navigationLens(backdrop, motion, tabs.direction, surfaceInk, fallbackColor, layers),
            )
        },
    ) { measurables, constraints ->
        val frame = motion.frame(tabs, constraints.maxHeight, NavigationCapsuleInset.roundToPx())
        val placeable = measurables.first().measure(Constraints.fixed(frame.width, frame.height))
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable.place(frame.left, frame.top)
        }
    }
}

@Composable
private fun NavigationIcon(
    @DrawableRes outline: Int,
    @DrawableRes filled: Int,
    tint: Color,
    filledTint: Color,
    fill: () -> Float,
    modifier: Modifier = Modifier,
) {
    val outlinePainter = painterResource(outline)
    val filledPainter = painterResource(filled)
    val outlineFilter = remember(tint) { ColorFilter.tint(tint) }
    val filledFilter = remember(filledTint) { ColorFilter.tint(filledTint) }
    Canvas(modifier) {
        val progress = fill().coerceIn(0f, 1f)
        if (progress < 1f) {
            with(outlinePainter) { draw(size, alpha = 1f - progress, colorFilter = outlineFilter) }
        }
        if (progress > 0f) {
            with(filledPainter) { draw(size, alpha = progress, colorFilter = filledFilter) }
        }
    }
}

@Composable
private fun NavigationTabs(
    items: List<GlassNavigationItem>,
    selected: Int,
    spacing: Dp,
    minHeight: Dp,
    labelPadding: Dp,
    modifier: Modifier,
    color: (Int) -> Color,
    iconTint: (Int) -> Color,
    filledIconTint: (Int) -> Color,
    motion: NavigationLensMotion,
    enabled: Boolean = false,
    onModelsDoubleClick: () -> Unit = {},
    onSelect: ((Int) -> Unit)? = null,
) {
    val modelsAction = if (onSelect != null && enabled) stringResource(R.string.model_list_scroll_to_top) else null
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            val isSelected = selected == index
            val tabModifier = if (onSelect == null) Modifier else Modifier
                .testTag(item.tag)
                .semantics {
                    if (modelsAction != null && item == GlassNavigationItem.Models) {
                        customActions = listOf(CustomAccessibilityAction(modelsAction) {
                            onModelsDoubleClick()
                            true
                        })
                    }
                }
                .selectable(
                    enabled = enabled,
                    selected = isSelected,
                    role = Role.Tab,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { onSelect(index) },
                )
            val contentColor = color(index)
            NavigationItemContent(
                label = stringResource(item.label),
                color = contentColor,
                modifier = Modifier.weight(1f).then(tabModifier)
                    .heightIn(min = minHeight)
                    .padding(horizontal = labelPadding),
            ) { iconModifier ->
                NavigationIcon(
                    outline = item.icon,
                    filled = item.selectedIcon,
                    tint = iconTint(index),
                    filledTint = filledIconTint(index),
                    fill = { motion.fill(index) },
                    modifier = iconModifier.updateBadge(item == GlassNavigationItem.Settings && LocalUpdate.current?.badge?.value == true),
                )
            }
        }
    }
}

@Composable
internal fun NavigationItemContent(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    icon: @Composable (Modifier) -> Unit,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.TextGap, Alignment.CenterVertically),
    ) {
        // 高度受限时优先分配给可换行的标签。
        icon(Modifier.weight(1f, fill = false).size(Dimensions.Icon))
        Text(
            label,
            modifier = Modifier.fillMaxWidth(),
            color = color,
            // 两个全角字在紧凑槽位也能共用同一字号，不额外占用字间宽度。
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.sp),
            textAlign = TextAlign.Center,
        )
    }
}

/** 只观察触摸，不消费事件或等待双击后才执行单击，保留 selectable 与父级拖动的响应。 */
internal suspend fun PointerInputScope.detectModelsDoubleClicks(
    modelsRange: (Float) -> ClosedFloatingPointRange<Float>,
    onDoubleClick: () -> Unit,
) {
    var previousUpTime: Long? = null
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val modelRange = modelsRange(size.width.toFloat())
        val interval = previousUpTime?.let { down.uptimeMillis - it }
        val isDoubleClick = interval != null &&
            interval in viewConfiguration.doubleTapMinTimeMillis..viewConfiguration.doubleTapTimeoutMillis
        var validTap = down.position.x in modelRange
        var upTime = down.uptimeMillis
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null) {
                validTap = false
                break
            }
            if (event.changes.size != 1 ||
                (change.position - down.position).getDistance() > viewConfiguration.touchSlop ||
                change.position.x !in modelRange ||
                change.position.y !in 0f..size.height.toFloat()
            ) {
                validTap = false
            }
            upTime = change.uptimeMillis
        } while (change.pressed)
        validTap = validTap && upTime - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis
        previousUpTime = if (validTap && !isDoubleClick) upTime else null
        if (validTap && isDoubleClick) onDoubleClick()
    }
}
