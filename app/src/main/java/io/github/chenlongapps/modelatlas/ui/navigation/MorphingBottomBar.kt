package io.github.chenlongapps.modelatlas.ui.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.chat.ChatUiState
import io.github.chenlongapps.modelatlas.ui.components.glass.GlassStyle
import io.github.chenlongapps.modelatlas.ui.components.glass.glassEffectsAvailable
import io.github.chenlongapps.modelatlas.ui.components.glass.glassSurface
import io.github.chenlongapps.modelatlas.ui.preview.AtlasComponentPreview
import io.github.chenlongapps.modelatlas.ui.preview.AtlasPreviewTheme
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import kotlin.math.abs

/** 底栏由当前导航路由决定形态，不维护独立的开关状态。 */
internal enum class BottomBarMode { Navigation, Chat }

private val composerGlassStyle = GlassStyle.BottomBar.copy(tintAlpha = 0.7f)
private val actionGlassStyle = GlassStyle.BottomBar.copy(tintAlpha = 0.9f)
private val darkNavigationGlassStyle = GlassStyle.BottomBar.copy(tintAlpha = 0.68f)
private const val AssistantActionDurationMillis = 180
private const val BarPressScale = 0.03f
private val ExpandedSendDiameter = 36.dp
private val capsuleTintAnimation = tween<Color>(220)
private val actionTintAnimation = tween<Color>(AssistantActionDurationMillis)

private fun navigationGlassStyle(surface: Color): GlassStyle =
    if (surface.luminance() < 0.5f) darkNavigationGlassStyle else GlassStyle.BottomBar

/**
 * 主界面与助手共用玻璃底板与操作按钮。路由切换时过渡内容；聊天内只改变几何布局。
 */
@Composable
internal fun MorphingBottomBar(
    mode: BottomBarMode,
    pagerState: PagerState,
    items: List<GlassNavigationItem>,
    backdrop: Backdrop?,
    chatState: State<ChatUiState>,
    onNavigate: suspend (Int) -> Unit,
    onModelsDoubleClick: () -> Unit,
    onToggleChat: () -> Unit,
    onChatInput: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    navigationEnabled: Boolean = true,
    revealProgress: () -> Float = { 0f },
    onActionAnchor: ((AssistantRevealAnchor) -> Unit)? = null,
    onNavigationHeight: ((Dp) -> Unit)? = null,
    lensSpec: NavigationLensSpec = NavigationLensSpec(),
    lensLayers: NavigationLensLayers = NavigationLensLayers(),
    frameDelta: (suspend () -> Float)? = null,
) {
    require(items.isNotEmpty())
    val spacing = if (items.size >= 5) 2.dp else 4.dp
    val layoutDirection = LocalLayoutDirection.current
    val isRtl = layoutDirection == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val lensMotion = remember(pagerState, scope, lensSpec) { NavigationLensMotion(pagerState, scope, lensSpec) }
    LaunchedEffect(lensMotion) { lensMotion.followPagerGestures() }
    val view = LocalView.current
    LaunchedEffect(lensMotion, frameDelta, view) {
        val refreshHz = view.display?.refreshRate?.takeIf { it > 0f } ?: 60f
        lensMotion.run(1f / refreshHz, frameDelta)
    }
    val modelsDoubleClick by rememberUpdatedState {
        lensMotion.select(0, onNavigate)
        onModelsDoubleClick()
    }
    val colors = MaterialTheme.colorScheme
    val chatOpen = mode == BottomBarMode.Chat
    val transition = updateTransition(mode, label = "Bottom bar mode")
    val glassBackdrop = if (glassEffectsAvailable()) backdrop else null
    val plateBackdrop = if (glassBackdrop != null &&
        (mode == BottomBarMode.Navigation || transition.currentState == BottomBarMode.Navigation)
    ) rememberLayerBackdrop() else null
    // A retained display list lets the lens replay the plate's already-filtered pixels.
    val plateCapture = if (plateBackdrop != null) Modifier.layerBackdrop(plateBackdrop).graphicsLayer() else Modifier
    val capsuleSurface = if (chatOpen) colors.surfaceContainerHigh else colors.surfaceContainer
    val density = LocalDensity.current
    // 记住导航内容的实测高度，让输入胶囊在默认字号下与导航胶囊完全同高。
    var navigationContentHeight by rememberSaveable { mutableFloatStateOf(0f) }

    BoxWithConstraints(
        modifier.testTag("glass-navigation")
            .graphicsLayer {
                val scale = 1f + BarPressScale * lensMotion.barLift
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0.5f, 1f)
            },
    ) {
        val gap = Spacing.ComponentGap
        val capsuleMinWidth = (Dimensions.MinTouchTarget + spacing) * items.size -
            spacing + NavigationCapsuleInset * 2
        val aiSize = (maxWidth - gap - capsuleMinWidth).coerceIn(Dimensions.MinTouchTarget, 64.dp)
        val compactWidth = (maxWidth - aiSize - gap).coerceAtLeast(0.dp)
        val navigationHeight = maxOf(aiSize, navigationContentHeight.dp)
        // The target shrinks around its center before translating into the plate.
        val expandedActionEndInset = ComposerActionInset + (aiSize - Dimensions.MinTouchTarget) / 2
        val navigationAligned = !chatOpen && transition.currentState == BottomBarMode.Navigation
        val fieldFocused = remember { mutableStateOf(false) }
        val textStyle = chatComposerTextStyle()
        val multilineDraft = chatOpen && hasMultilineChatDraft(chatState, compactWidth, textStyle)
        val morph = rememberChatComposerMorph(chatOpen && enabled, fieldFocused, multilineDraft)
        val plateShape = rememberChatComposerShape(morph)
        if (onNavigationHeight != null && navigationContentHeight > 0f) {
            SideEffect { onNavigationHeight(navigationHeight) }
        }
        Layout(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(mode, layoutDirection, items.size, spacing, aiSize, enabled, navigationEnabled) {
                    if (!enabled || !navigationEnabled || mode != BottomBarMode.Navigation) return@pointerInput
                    detectModelsDoubleClicks({ width ->
                        navigationModelsRange(
                            width, aiSize.toPx(), gap.toPx(), NavigationCapsuleInset.toPx(), spacing.toPx(), items.size, isRtl,
                        )
                    }) { modelsDoubleClick() }
                },
            content = {
                Spacer(
                    Modifier.testTag("glass-navigation-capsule")
                        .then(if (lensLayers.plate) Modifier else Modifier.graphicsLayer { alpha = 0f })
                        .then(plateCapture)
                        .glassSurface(
                            backdrop = glassBackdrop,
                            shape = plateShape,
                            style = if (chatOpen) composerGlassStyle else navigationGlassStyle(colors.surface),
                            tint = if (chatOpen) capsuleSurface else colors.surface,
                            fallbackColor = capsuleSurface,
                            tintAnimationSpec = capsuleTintAnimation,
                            surfaceLift = { lensMotion.barLift },
                        ),
                )
                transition.AnimatedContent(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.CenterStart,
                    transitionSpec = {
                        (fadeIn(tween(durationMillis = 220, delayMillis = 40)) togetherWith fadeOut(tween(durationMillis = 140)))
                            .using(SizeTransform(clip = false, sizeAnimationSpec = { _, _ -> tween(durationMillis = 220) }))
                    },
                ) { target ->
                    // 退出端立即停用交互与读屏，动画期间只有目标形态可操作。
                    val interactive = enabled && mode == target &&
                        (target == BottomBarMode.Chat || navigationEnabled)
                    when (target) {
                        BottomBarMode.Navigation -> Box(Modifier.fillMaxWidth()) {
                            NavigationCapsuleContent(
                                pagerState = pagerState,
                                motion = lensMotion,
                                layers = lensLayers,
                                backdrop = glassBackdrop,
                                materialBackdrop = plateBackdrop,
                                onNavigate = onNavigate,
                                onModelsDoubleClick = { modelsDoubleClick() },
                                items = items,
                                minHeight = aiSize,
                                enabled = interactive,
                                modifier = Modifier.width(compactWidth)
                                    .interactionGate(interactive)
                                    .navigationBarPress(interactive, lensMotion)
                                    .onSizeChanged { navigationContentHeight = with(density) { it.height.toDp().value } },
                            )
                        }
                        BottomBarMode.Chat -> ChatComposerContent(
                            chatState = chatState,
                            enabled = interactive,
                            onInput = onChatInput,
                            onFocusChanged = { fieldFocused.value = it },
                            textStyle = textStyle,
                            morph = morph,
                            expandedActionEndInset = expandedActionEndInset,
                            navigationHeight = navigationHeight,
                            modifier = Modifier.interactionGate(interactive),
                        )
                    }
                }
                Box(contentAlignment = Alignment.Center) {
                    AssistantActionButton(
                        chatOpen = chatOpen,
                        chatState = chatState,
                        slotSize = aiSize,
                        morph = morph,
                        backdrop = glassBackdrop,
                        barLift = { lensMotion.barLift },
                        revealProgress = revealProgress,
                        onActionAnchor = onActionAnchor,
                        enabled = enabled,
                        onToggleChat = onToggleChat,
                        onSend = onSend,
                        onStop = onStop,
                    )
                }
            },
        ) { (plate, content, action), constraints ->
            val fraction = morph.value
            val width = constraints.maxWidth
            val plateWidth = lerp(compactWidth.roundToPx().coerceAtMost(width), width, fraction)
            val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
            val capsule = content.measure(childConstraints.copy(minWidth = plateWidth, maxWidth = plateWidth))
            val slotSize = lerp(aiSize.roundToPx(), Dimensions.MinTouchTarget.roundToPx(), fraction)
            val actionSlot = action.measure(childConstraints.constrain(Constraints.fixed(slotSize, slotSize)))
            val height = constraints.constrainHeight(maxOf(capsule.height, actionSlot.height))
            val glass = plate.measure(Constraints.fixed(plateWidth, capsule.height))
            val actionEndInset = lerp(0, expandedActionEndInset.roundToPx(), fraction)
            val actionBottom = if (navigationAligned) {
                (height - actionSlot.height) / 2
            } else {
                val compactInset = ((navigationHeight.roundToPx() - aiSize.roundToPx()) / 2).coerceAtLeast(0)
                lerp(compactInset, ComposerVerticalPadding.roundToPx(), fraction)
                    .coerceIn(0, height - actionSlot.height)
            }
            layout(width, height) {
                val capsuleY = (height - capsule.height) / 2
                glass.placeRelative(0, capsuleY)
                capsule.placeRelative(0, capsuleY)
                actionSlot.placeRelative(
                    (width - actionSlot.width - actionEndInset).coerceAtLeast(0),
                    height - actionSlot.height - actionBottom,
                )
            }
        }
    }
}

// 只从导航胶囊启动整栏缩放，避免圆钮按压时圆心随底栏外移。
private fun Modifier.navigationBarPress(interactive: Boolean, lensMotion: NavigationLensMotion): Modifier =
    pointerInput(interactive, lensMotion) {
        if (!interactive) return@pointerInput
        var pressed = false
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val nowPressed = event.changes.any { it.pressed }
                    if (nowPressed && !pressed) lensMotion.barPress()
                    if (!nowPressed && pressed) lensMotion.barRelease()
                    pressed = nowPressed
                }
            }
        } finally {
            if (pressed) lensMotion.barRelease()
        }
    }

private fun Modifier.interactionGate(interactive: Boolean): Modifier =
    if (interactive) this else clearAndSetSemantics {}

private enum class AssistantAction { Ai, Back, Send, Stop }

@Composable
private fun AssistantActionButton(
    chatOpen: Boolean,
    chatState: State<ChatUiState>,
    slotSize: Dp,
    morph: State<Float>,
    backdrop: Backdrop?,
    barLift: () -> Float,
    revealProgress: () -> Float,
    onActionAnchor: ((AssistantRevealAnchor) -> Unit)?,
    enabled: Boolean,
    onToggleChat: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    // 只订阅按钮所需的状态，普通输入和流式回复不重组玻璃表面。
    val canSend by remember(chatState) { derivedStateOf { chatState.value.canSend } }
    val isGenerating by remember(chatState) { derivedStateOf { chatState.value.isGenerating } }
    val canReturn by remember(chatState) { derivedStateOf { chatState.value.canReturnFromComposer } }
    val action = when {
        !chatOpen -> AssistantAction.Ai
        isGenerating -> AssistantAction.Stop
        canReturn -> AssistantAction.Back
        else -> AssistantAction.Send
    }
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val label = stringResource(
        when (action) {
            AssistantAction.Ai -> R.string.chat_title
            AssistantAction.Back -> R.string.chat_exit
            AssistantAction.Send -> R.string.chat_send
            AssistantAction.Stop -> R.string.chat_stop
        },
    )
    val clickable = enabled && (action != AssistantAction.Send || canSend)
    val requestAction = action == AssistantAction.Send || action == AssistantAction.Stop
    val motion = rememberAssistantButtonMotion(requestAction)
    val deformation = { motion.deformation(if (requestAction) 0f else revealProgress()) }
    val innerScale = {
        val load = deformation()
        minOf(assistantScaleX(load), assistantScaleY(load))
    }
    val actionSize = if (requestAction) slotSize.coerceAtMost(56.dp) else slotSize
    val compactSize = animateDpAsState(
        actionSize,
        tween(AssistantActionDurationMillis),
        label = "Assistant action size",
    )
    val expandedVisualSize = animateDpAsState(
        Dimensions.MinTouchTarget,
        tween(AssistantActionDurationMillis),
        label = "Expanded composer action size",
    )
    val emphasized = clickable && requestAction
    val actionSurface = when {
        emphasized -> colors.primaryContainer
        chatOpen -> colors.surfaceContainerHigh
        else -> colors.surfaceContainer
    }
    val iconTint by animateColorAsState(
        if (emphasized) colors.onPrimaryContainer else colors.onSurface.copy(alpha = 0.38f),
        actionTintAnimation,
        label = "Assistant action tint",
    )
    val tag = when (action) {
        AssistantAction.Ai -> "nav-chat"
        AssistantAction.Back -> "chat-exit"
        AssistantAction.Send -> "chat-send"
        AssistantAction.Stop -> "chat-stop"
    }
    Box(
        modifier = Modifier
            .layout { measurable, constraints ->
                val diameter = lerp(compactSize.value.roundToPx(), Dimensions.MinTouchTarget.roundToPx(), morph.value)
                val button = measurable.measure(constraints.constrain(Constraints.fixed(diameter, diameter)))
                layout(button.width, button.height) { button.placeRelative(0, 0) }
            }
            .onGloballyPositioned { coordinates ->
                val center = Offset(coordinates.size.width / 2f, coordinates.size.height / 2f)
                onActionAnchor?.invoke(AssistantRevealAnchor(coordinates.localToRoot(center), minOf(center.x, center.y), innerScale))
            }
            .testTag(tag)
            .semantics { contentDescription = label }
            .clickable(
                enabled = clickable,
                role = Role.Button,
                interactionSource = motion.interactions,
                indication = null,
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                when (action) {
                    AssistantAction.Ai, AssistantAction.Back -> onToggleChat()
                    AssistantAction.Send -> onSend()
                    AssistantAction.Stop -> onStop()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .layout { measurable, constraints ->
                    val diameter = lerp(compactSize.value.roundToPx(), expandedVisualSize.value.roundToPx(), morph.value)
                    val surface = measurable.measure(constraints.constrain(Constraints.fixed(diameter, diameter)))
                    layout(surface.width, surface.height) { surface.placeRelative(0, 0) }
                }
                .graphicsLayer {
                    val load = deformation()
                    scaleX = assistantScaleX(load)
                    scaleY = assistantScaleY(load)
                }
                .glassSurface(
                    backdrop = backdrop,
                    shape = CircleShape,
                    style = if (chatOpen) actionGlassStyle else navigationGlassStyle(colors.surface),
                    tint = if (chatOpen) actionSurface else colors.surface,
                    fallbackColor = actionSurface,
                    tintAnimationSpec = actionTintAnimation,
                    surfaceLift = { maxOf(barLift(), abs(deformation())) },
                    lensLift = { abs(deformation()) },
                ),
        ) {
            AnimatedContent(
                targetState = action,
                contentAlignment = Alignment.Center,
                transitionSpec = {
                    val spec = tween<Float>(AssistantActionDurationMillis)
                    // 圆钮已承担主要缩放，AI 与返回图标只需轻微收放。
                    val toggle = (initialState == AssistantAction.Ai && targetState == AssistantAction.Back) ||
                        (initialState == AssistantAction.Back && targetState == AssistantAction.Ai)
                    val iconScale = if (toggle) 0.94f else 0.85f
                    ((fadeIn(spec) + scaleIn(spec, initialScale = iconScale)) togetherWith
                        (fadeOut(spec) + scaleOut(spec, targetScale = iconScale))).using(null)
                },
                modifier = Modifier.clearAndSetSemantics {},
                label = "Assistant action",
            ) { target ->
                when (target) {
                    AssistantAction.Ai -> NavigationItemContent(
                        label = stringResource(R.string.nav_chat),
                        color = colors.onSurfaceVariant,
                    ) { iconModifier ->
                        Icon(
                            painterResource(R.drawable.ic_assistant_sparkle),
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = iconModifier,
                        )
                    }
                    AssistantAction.Back -> Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(Dimensions.Icon),
                    )
                    AssistantAction.Send, AssistantAction.Stop -> Icon(
                        painterResource(if (target == AssistantAction.Send) R.drawable.ic_send else R.drawable.ic_stop),
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(Dimensions.Icon),
                    )
                }
            }
        }
    }
}

@AtlasComponentPreview
@Composable
private fun AssistantActionButtonPreview() = AtlasPreviewTheme {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(Spacing.PageGutter), contentAlignment = Alignment.Center) {
        AssistantActionButton(
            chatOpen = open,
            chatState = rememberUpdatedState(ChatUiState()),
            slotSize = 64.dp,
            morph = rememberUpdatedState(0f),
            backdrop = null,
            barLift = { 0f },
            revealProgress = { if (open) 1f else 0f },
            onActionAnchor = null,
            enabled = true,
            onToggleChat = { open = !open },
            onSend = {},
            onStop = {},
        )
    }
}
