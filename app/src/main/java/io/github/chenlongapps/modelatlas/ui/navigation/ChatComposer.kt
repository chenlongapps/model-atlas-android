package io.github.chenlongapps.modelatlas.ui.navigation

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.chat.ChatUiState
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val ComposerActionInset = Spacing.Small
internal val ComposerVerticalPadding = Spacing.ExtraSmall
private val ComposerTextPadding = 18.dp
private val ComposerMaxFieldHeight = 140.dp
private val composerMotionSpec = tween<Float>(220)
private val imeFollowSpec = spring(stiffness = 2600f, dampingRatio = Spring.DampingRatioNoBouncy, visibilityThreshold = 0.003f)

@Composable
internal fun chatComposerTextStyle(): TextStyle = MaterialTheme.typography.bodyLarge.copy(
    color = MaterialTheme.colorScheme.onSurface,
    fontSize = 15.sp,
    lineHeight = 22.sp,
)

@Composable
internal fun hasMultilineChatDraft(chatState: State<ChatUiState>, compactWidth: Dp, style: TextStyle): Boolean {
    val textMeasurer = rememberTextMeasurer(cacheSize = 0)
    val textWidth = with(LocalDensity.current) { compactWidth.roundToPx() - ComposerTextPadding.roundToPx() * 2 }
        .coerceAtLeast(1)
    val multiline by remember(chatState, textMeasurer, textWidth, style) {
        derivedStateOf {
            val input = chatState.value.input
            // Judge wrapping against a fixed, compact width so changing shape cannot toggle the decision.
            input.isNotBlank() && textMeasurer.measure(
                text = input,
                style = style,
                maxLines = 1,
                constraints = Constraints(maxWidth = textWidth),
            ).hasVisualOverflow
        }
    }
    return multiline
}

@Composable
internal fun rememberChatComposerShape(morph: State<Float>): RoundedCornerShape {
    val expandedCorner = MaterialTheme.shapes.large.topStart
    return remember(morph, expandedCorner) {
        // Keep a concrete RoundedCornerShape so Backdrop can still refract the rounded edges.
        RoundedCornerShape(object : CornerSize {
            override fun toPx(shapeSize: Size, density: Density): Float {
                val capsule = shapeSize.minDimension / 2f
                return lerp(capsule, expandedCorner.toPx(shapeSize, density).coerceAtMost(capsule), morph.value)
            }
        })
    }
}

private data class ComposerImeState(
    val active: Boolean,
    val focused: Boolean,
    val multiline: Boolean,
    val visible: Boolean,
    val source: Int,
    val target: Int,
)

private data class ComposerMorphTarget(val expanded: Boolean, val imeEnd: Int?, val waitingForIme: Boolean)

private data class ComposerImeMorph(val from: Float, val to: Float, val start: Int, val end: Int) {
    fun progressAt(inset: Int): Float = lerp(from, to, ((inset - start).toFloat() / (end - start)).coerceIn(0f, 1f))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberChatComposerMorph(active: Boolean, focused: State<Boolean>, multiline: Boolean): State<Float> {
    val ime = WindowInsets.ime
    val source = WindowInsets.imeAnimationSource
    val target = WindowInsets.imeAnimationTarget
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val isActive by rememberUpdatedState(active)
    val hasDraft by rememberUpdatedState(multiline)
    val imeVisible by rememberUpdatedState(WindowInsets.isImeVisible)
    val progress = remember {
        Animatable(if (active && multiline) 1f else 0f).apply { updateBounds(0f, 1f) }
    }
    fun WindowInsets.extent() = maxOf(getBottom(density), getLeft(density, direction), getRight(density, direction))
    LaunchedEffect(ime, source, target, density, direction, focused) {
        var usedIme = false
        var followingIme = false
        snapshotFlow {
            ComposerImeState(isActive, isActive && focused.value, hasDraft, imeVisible, source.extent(), target.extent())
        }.map { state ->
            // Android can dismiss the keyboard without clearing the editor's focus or selection.
            if (state.focused && (state.visible || state.target > 0)) usedIme = true
            val followsIme = (state.focused || usedIme) && state.source != state.target
            val waitingForIme = state.focused && !usedIme
            val editing = if (followsIme) state.target > 0 else waitingForIme || (usedIme && state.visible)
            if (!state.focused && !state.visible && !followsIme) usedIme = false
            ComposerMorphTarget(
                expanded = state.active && (state.multiline || editing),
                imeEnd = state.target.takeIf { followsIme },
                waitingForIme = waitingForIme && !state.multiline,
            )
        }.distinctUntilChanged().collectLatest { command ->
            val from = progress.value
            val to = if (command.expanded) 1f else 0f
            val start = ime.extent()
            val end = command.imeEnd
            val spec = if (followingIme || end != null) imeFollowSpec else composerMotionSpec
            followingIme = end != null
            when {
                coroutineContext[MotionDurationScale]?.scaleFactor == 0f -> progress.snapTo(to)
                end != null && end != start && from != to -> coroutineScope {
                    val morph = ComposerImeMorph(from, to, start, end)
                    // Follow the same insets as the bar. Damp large steps from short or interrupted IME animations.
                    snapshotFlow { morph.progressAt(ime.extent()) }.collect { next ->
                        if (progress.targetValue != next) launch { progress.animateTo(next, imeFollowSpec) }
                    }
                }
                from != to -> {
                    // Give a docked IME the first frame; hardware and floating keyboards can use local motion.
                    if (command.waitingForIme) delay(80)
                    progress.animateTo(to, spec)
                }
            }
        }
    }
    return progress.asState()
}

@Composable
internal fun ChatComposerContent(
    chatState: State<ChatUiState>,
    enabled: Boolean,
    onInput: (String) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    textStyle: TextStyle,
    morph: State<Float>,
    expandedActionEndInset: Dp,
    navigationHeight: Dp,
    modifier: Modifier = Modifier,
) {
    // Keep a single editable node and the same multiline scroll axis throughout the morph.
    val input by remember(chatState) { derivedStateOf { chatState.value.input } }
    val colors = MaterialTheme.colorScheme
    val placeholder = stringResource(R.string.chat_input_hint)
    BasicTextField(
        value = input,
        onValueChange = onInput,
        modifier = modifier
            .animateContentSize(alignment = Alignment.BottomStart, animationSpec = spring(stiffness = Spring.StiffnessMedium))
            .layout { measurable, constraints ->
                val fraction = morph.value
                val startPadding = ComposerTextPadding.roundToPx().coerceAtMost(constraints.maxWidth)
                // Reserve the entire touch target, including the clearance during the morph.
                val expandedEndPadding = (expandedActionEndInset + Dimensions.MinTouchTarget + Spacing.ComponentGap).roundToPx()
                val endPadding = lerp(ComposerTextPadding.roundToPx(), expandedEndPadding, fraction)
                val textWidth = (constraints.maxWidth - startPadding - endPadding).coerceAtLeast(0)
                val verticalPadding = ComposerVerticalPadding.roundToPx().coerceAtMost(constraints.maxHeight / 2)
                val availableHeight = constraints.maxHeight - verticalPadding * 2
                // Let taps in the text column focus even when one line is shorter than the button.
                val compactMin = (navigationHeight.roundToPx() - verticalPadding * 2).coerceAtLeast(0)
                val actionTarget = Dimensions.MinTouchTarget.roundToPx()
                val lineHeight = textStyle.lineHeight.toPx().roundToInt()
                val compactMax = maxOf(compactMin, lineHeight)
                val viewportLimit = minOf((constraints.maxHeight * 0.3f).roundToInt(), ComposerMaxFieldHeight.roundToPx())
                val expandedMax = maxOf(actionTarget, lineHeight, viewportLimit)
                val fieldMax = lerp(compactMax, expandedMax, fraction).coerceAtMost(availableHeight)
                val fieldMin = lerp(compactMin, actionTarget, fraction).coerceAtMost(fieldMax)
                val field = measurable.measure(Constraints.fixedWidth(textWidth).copy(minHeight = fieldMin, maxHeight = fieldMax))

                val height = constraints.constrainHeight(field.height + verticalPadding * 2)
                layout(constraints.maxWidth, height) {
                    field.placeRelative(startPadding, (height - field.height) / 2)
                }
            }
            .testTag("chat-input")
            .onFocusChanged { onFocusChanged(it.isFocused) },
        enabled = enabled,
        textStyle = textStyle,
        cursorBrush = SolidColor(colors.primary),
        maxLines = 6,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
        decorationBox = { innerTextField ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (input.isEmpty()) {
                    Text(
                        placeholder,
                        style = textStyle.copy(color = colors.onSurfaceVariant),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                innerTextField()
            }
        },
    )
}
