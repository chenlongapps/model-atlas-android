package io.github.chenlongapps.modelatlas.ui.chat

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.ChatContentBlock
import io.github.chenlongapps.modelatlas.ai.ChatReplyStatus
import io.github.chenlongapps.modelatlas.ai.ChatToolActivity
import io.github.chenlongapps.modelatlas.ai.ChatToolStatus
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

private const val ActivityAnimationMillis = 220
private const val MillisPerSecond = 1_000L

@Composable
internal fun ChatActivityHeader(
    text: String,
    @DrawableRes icon: Int,
    expanded: Boolean,
    enabled: Boolean,
    toggleLabel: String,
    onToggle: (() -> Unit)?,
    modifier: Modifier = Modifier,
    pulsing: Boolean = false,
    compact: Boolean = false,
) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    val interaction = if (onToggle != null) {
        val state = stringResource(if (expanded) R.string.chat_reasoning_expanded else R.string.chat_reasoning_collapsed)
        Modifier.clickable(enabled = enabled, onClickLabel = toggleLabel, role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = state }
    } else {
        Modifier
    }
    Row(
        modifier.fillMaxWidth().heightIn(min = if (onToggle != null) Dimensions.MinTouchTarget else 32.dp)
            .then(interaction).padding(vertical = Spacing.ExtraSmall),
        horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val iconModifier = Modifier.size(Dimensions.CompactIcon)
        val pulse = if (pulsing) {
            val transition = rememberInfiniteTransition(label = "thinking")
            val opacity = transition.animateFloat(
                initialValue = 1f,
                targetValue = 0.55f,
                animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
                label = "thinking opacity",
            )
            iconModifier.graphicsLayer { alpha = opacity.value }
        } else {
            iconModifier
        }
        Crossfade(icon, modifier = pulse, animationSpec = tween(ActivityAnimationMillis), label = "activity icon") {
            Icon(painterResource(it), contentDescription = null, tint = tint)
        }
        val textSpace = Modifier.weight(1f, fill = false)
        if (compact) {
            Text(text, textSpace, color = tint, style = MaterialTheme.typography.bodySmall)
        } else {
            AnimatedContent(
                targetState = pulsing to text,
                modifier = textSpace,
                contentKey = { it.first },
                transitionSpec = {
                    (fadeIn(tween(ActivityAnimationMillis)) togetherWith
                        fadeOut(tween(ActivityAnimationMillis))) using null
                },
                label = "execution summary",
            ) { (running, title) ->
                Text(
                    title,
                    modifier = if (running == pulsing) Modifier else Modifier.clearAndSetSemantics {},
                    color = tint,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (onToggle != null) {
            ChatExpandIndicator(expanded)
        }
    }
}

@Composable
internal fun ChatExpandIndicator(expanded: Boolean) {
    val rotation = animateFloatAsState(
        if (expanded) 180f else 0f, tween(ActivityAnimationMillis), label = "expand arrow",
    )
    Icon(
        painterResource(R.drawable.ic_expand_more), contentDescription = null,
        modifier = Modifier.size(Dimensions.CompactIcon).graphicsLayer { rotationZ = rotation.value },
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun ChatActivityDetails(expanded: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(tween(ActivityAnimationMillis)) + fadeIn(tween(ActivityAnimationMillis)),
        exit = shrinkVertically(tween(ActivityAnimationMillis)) + fadeOut(tween(ActivityAnimationMillis)),
    ) { content() }
}

internal val ChatContentBlock.isExecutionStep: Boolean
    get() = this is ChatContentBlock.Reasoning || this is ChatToolActivity

@Composable
internal fun ChatExecutionProcess(
    turnId: Long,
    start: Int,
    blocks: List<ChatContentBlock>,
    tailStatus: ChatReplyStatus?,
    enabled: Boolean,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var expandedSteps by rememberSaveable { mutableStateOf(intArrayOf()) }
    val tools = blocks.filterIsInstance<ChatToolActivity>()
    val reasoning = blocks.filterIsInstance<ChatContentBlock.Reasoning>()
    val activeTool = tools.lastOrNull { it.status == ChatToolStatus.RUNNING }
    val activeReasoning = reasoning.any { it.startedAt != null }
    val streaming = tailStatus == ChatReplyStatus.STREAMING || activeTool != null || activeReasoning
    val analyzingResults = activeReasoning && tools.any { it.status == ChatToolStatus.SUCCEEDED }
    val summary = when {
        activeTool != null -> stringResource(activeTool.invocation.name.runningToolLabel())
        activeReasoning -> stringResource(
            if (analyzingResults) R.string.chat_process_analyzing else R.string.chat_reasoning_working,
        )
        streaming -> stringResource(R.string.chat_process_waiting)
        else -> executionSummary(reasoning, tools, tailStatus)
    }

    val icon = when {
        activeTool != null -> activeTool.invocation.name.toolIcon()
        activeReasoning || reasoning.isNotEmpty() -> R.drawable.ic_assistant_sparkle
        else -> tools.last().invocation.name.toolIcon()
    }
    Column {
        ChatActivityHeader(
            text = summary,
            icon = icon,
            expanded = expanded,
            enabled = enabled,
            toggleLabel = stringResource(if (expanded) R.string.chat_process_collapse else R.string.chat_process_expand),
            onToggle = { expanded = !expanded },
            modifier = Modifier.testTag("chat-process-$turnId-$start").semantics { liveRegion = LiveRegionMode.Polite },
            pulsing = streaming,
        )
        ChatActivityDetails(expanded) {
            val guide = MaterialTheme.colorScheme.outlineVariant
            Column(
                Modifier.drawBehind {
                    val inset = 8.dp.toPx()
                    val x = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset
                    drawLine(guide, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                }.padding(start = Spacing.ExtraLarge, bottom = Spacing.ExtraSmall),
            ) {
                var offset = 0
                while (offset < blocks.size) {
                    val first = offset++
                    val index = start + first
                    key(index) {
                        val stepExpanded = index in expandedSteps
                        val onToggle: () -> Unit = {
                            expandedSteps = if (index in expandedSteps) {
                                expandedSteps.filter { it != index }.toIntArray()
                            } else {
                                expandedSteps + index
                            }
                        }
                        when (val block = blocks[first]) {
                            is ChatContentBlock.Reasoning -> ChatReasoningStep(
                                block, enabled, stepExpanded, onToggle,
                                Modifier.testTag("chat-reasoning-$turnId-$index"),
                            )
                            is ChatToolActivity -> {
                                val name = block.invocation.name
                                while (name != null && offset < blocks.size &&
                                    (blocks[offset] as? ChatToolActivity)?.invocation?.name == name
                                ) {
                                    offset++
                                }
                                val calls = (first until offset).map { position ->
                                    IndexedValue(start + position, blocks[position] as ChatToolActivity)
                                }
                                ChatToolGroup(turnId, calls, enabled, stepExpanded, onToggle)
                            }
                            else -> error("Expected an execution step")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun executionSummary(
    reasoning: List<ChatContentBlock.Reasoning>,
    tools: List<ChatToolActivity>,
    tailStatus: ChatReplyStatus?,
): String {
    val terminal = when {
        tailStatus == ChatReplyStatus.STOPPED -> R.string.chat_process_interrupted
        tailStatus == ChatReplyStatus.FAILED || tools.any { it.status == ChatToolStatus.FAILED } ->
            R.string.chat_process_failed
        reasoning.any { it.interrupted } || tools.any { it.status == ChatToolStatus.CANCELLED } ->
            R.string.chat_process_interrupted
        else -> null
    }
    val count = tools.size
    val title = when {
        terminal != null -> stringResource(terminal)
        reasoning.isEmpty() -> return pluralStringResource(R.plurals.chat_process_tools_executed, count, count)
        reasoning.any { it.durationMillis == null } -> stringResource(R.string.chat_reasoning_complete)
        else -> {
            val duration = reasoning.sumOf { it.durationMillis ?: 0L }
            if (duration < MillisPerSecond) stringResource(R.string.chat_reasoning_under_second)
            else stringResource(R.string.chat_reasoning_completed_in, reasoningDuration(duration))
        }
    }
    if (count == 0) return title
    val calls = pluralStringResource(R.plurals.chat_process_tools, count, count)
    return stringResource(R.string.chat_activity_meta, title, calls)
}

@Composable
private fun ChatReasoningStep(
    block: ChatContentBlock.Reasoning,
    enabled: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier,
) {
    val active = block.startedAt != null
    val title = stringResource(when {
        active -> R.string.chat_reasoning_working
        block.interrupted -> R.string.chat_reasoning_interrupted
        else -> R.string.chat_reasoning_step
    })
    val duration = block.durationMillis?.let { reasoningDuration(it) }
    val hasText = block.text.isNotBlank()
    Column {
        ChatActivityHeader(
            text = if (duration == null) title else stringResource(R.string.chat_activity_meta, title, duration),
            icon = R.drawable.ic_assistant_sparkle,
            expanded = expanded,
            enabled = enabled,
            toggleLabel = stringResource(if (expanded) R.string.chat_reasoning_collapse else R.string.chat_reasoning_expand),
            onToggle = onToggle.takeIf { hasText },
            modifier = modifier,
            compact = true,
        )
        ChatActivityDetails(expanded && hasText) {
            AssistantMarkdown(
                block.text, streaming = active, secondary = true,
                modifier = Modifier.padding(start = Spacing.DoubleExtraLarge, bottom = Spacing.Small),
            )
        }
    }
}

@Composable
private fun reasoningDuration(millis: Long): String {
    if (millis < MillisPerSecond) return stringResource(R.string.chat_reasoning_duration_short)
    val seconds = (millis / MillisPerSecond).toInt()
    return pluralStringResource(R.plurals.chat_reasoning_seconds, seconds, seconds)
}
