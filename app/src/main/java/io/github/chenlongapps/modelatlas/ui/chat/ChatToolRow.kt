package io.github.chenlongapps.modelatlas.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.ChatToolActivity
import io.github.chenlongapps.modelatlas.ai.ChatToolStatus
import io.github.chenlongapps.modelatlas.ai.tools.ToolError

private const val GroupAnimationMillis = 180

/** 同一轮回复中的目录查询合并为一组；默认收起，保留每次调用的状态和脱敏摘要。 */
@Composable
internal fun ChatToolGroup(
    turnId: Long,
    activities: List<ChatToolActivity>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    if (activities.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val status = toolGroupStatus(activities)
    val results = activities.mapNotNull { it.count }
    val meta = listOfNotNull(
        stringResource(status),
        results.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.chat_tool_group_results, it.sum()) },
    ).joinToString(" · ")
    val toggleLabel = stringResource(if (expanded) R.string.chat_tool_collapse else R.string.chat_tool_expand)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerLow,
    ) {
        Column(Modifier.animateContentSize(tween(GroupAnimationMillis))) {
            Row(
                modifier = modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(enabled = enabled, onClickLabel = toggleLabel, role = Role.Button) { expanded = !expanded }
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_database), contentDescription = null,
                    modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        stringResource(R.string.chat_tool_group_title, activities.size),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        meta,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (status == R.string.chat_tool_failed) colors.error else colors.onSurfaceVariant,
                    )
                }
                Icon(
                    painterResource(R.drawable.ic_expand_more), contentDescription = null,
                    modifier = Modifier.size(18.dp).rotate(if (expanded) 180f else 0f),
                    tint = colors.onSurfaceVariant,
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(GroupAnimationMillis)) + fadeIn(tween(GroupAnimationMillis)),
                exit = shrinkVertically(tween(GroupAnimationMillis)) + fadeOut(tween(GroupAnimationMillis)),
            ) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) {
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.6f))
                    activities.forEachIndexed { index, activity ->
                        ChatToolRecord(
                            activity,
                            Modifier.padding(top = 8.dp).testTag("chat-tool-$turnId-$index"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatToolRecord(activity: ChatToolActivity, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val name = stringResource(activity.invocation.name?.toolLabel() ?: R.string.chat_tool_generic)
    val status = when (activity.status) {
        ChatToolStatus.RUNNING -> stringResource(R.string.chat_tool_running)
        ChatToolStatus.FAILED -> stringResource(R.string.chat_tool_failed)
        ChatToolStatus.CANCELLED -> stringResource(R.string.chat_tool_cancelled)
        ChatToolStatus.SUCCEEDED -> activity.count?.let { stringResource(R.string.chat_tool_matches, it) }
            ?: stringResource(R.string.chat_tool_succeeded)
    }
    val statusColor = when (activity.status) {
        ChatToolStatus.FAILED -> colors.error
        ChatToolStatus.RUNNING -> colors.primary
        else -> colors.onSurfaceVariant
    }
    Column(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(5.dp).background(statusColor, CircleShape))
            Text(
                stringResource(R.string.chat_tool_status, name, status),
                style = MaterialTheme.typography.bodySmall,
                color = statusColor,
            )
        }
        activity.invocation.arguments.forEach { argument ->
            val label = stringResource(argument.field.argumentLabel())
            val value = when (argument.value) {
                null -> stringResource(R.string.chat_tool_arg_provided)
                "true" -> stringResource(R.string.chat_tool_arg_true)
                "false" -> stringResource(R.string.chat_tool_arg_false)
                "" -> stringResource(R.string.chat_tool_arg_empty)
                else -> argument.value
            }
            ChatToolSummary(stringResource(R.string.chat_tool_status, label, value))
        }
        val detail = when {
            activity.error != null -> stringResource(activity.error.toolErrorLabel())
            activity.truncated -> stringResource(R.string.chat_tool_truncated)
            else -> null
        }
        detail?.let { ChatToolSummary(it, if (activity.error != null) colors.error else colors.onSurfaceVariant) }
    }
}

@Composable
private fun ChatToolSummary(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text,
        modifier = Modifier.padding(start = 11.dp),
        style = MaterialTheme.typography.bodySmall,
        color = color,
    )
}

private fun toolGroupStatus(activities: List<ChatToolActivity>): Int {
    val failed = activities.count { it.status == ChatToolStatus.FAILED }
    val cancelled = activities.count { it.status == ChatToolStatus.CANCELLED }
    val succeeded = activities.count { it.status == ChatToolStatus.SUCCEEDED }
    return when {
        activities.any { it.status == ChatToolStatus.RUNNING } -> R.string.chat_tool_running
        failed > 0 && (succeeded > 0 || cancelled > 0) -> R.string.chat_tool_group_partial
        failed > 0 -> R.string.chat_tool_failed
        cancelled > 0 && succeeded > 0 -> R.string.chat_tool_group_partial
        cancelled > 0 -> R.string.chat_tool_cancelled
        else -> R.string.chat_tool_group_complete
    }
}

private fun String.toolLabel(): Int = when (this) {
    "search_models" -> R.string.chat_tool_search
    "get_model_detail" -> R.string.chat_tool_detail
    "get_model_benchmarks" -> R.string.chat_tool_model_benchmarks
    "get_benchmark_ranking" -> R.string.chat_tool_benchmark_ranking
    "get_model_prices" -> R.string.chat_tool_model_prices
    else -> R.string.chat_tool_generic
}

private fun String.argumentLabel(): Int = when (this) {
    "id" -> R.string.chat_tool_arg_id
    "query" -> R.string.chat_tool_arg_query
    "lab" -> R.string.chat_tool_arg_lab
    "open_weights" -> R.string.chat_tool_arg_weights
    "min_context" -> R.string.chat_tool_arg_context
    "min_output" -> R.string.chat_tool_arg_output
    "input_modalities" -> R.string.chat_tool_arg_inputs
    "output_modalities" -> R.string.chat_tool_arg_outputs
    "limit" -> R.string.chat_tool_arg_limit
    "cursor" -> R.string.chat_tool_arg_cursor
    "benchmark" -> R.string.chat_tool_arg_benchmark
    "category" -> R.string.chat_tool_arg_category
    "provider_id" -> R.string.chat_tool_arg_provider
    else -> R.string.chat_tool_arg_generic
}

private fun ToolError.toolErrorLabel(): Int = when (this) {
    ToolError.UNKNOWN_TOOL -> R.string.chat_tool_unknown
    ToolError.INVALID_ARGUMENTS, ToolError.INVALID_CURSOR -> R.string.chat_tool_invalid
    ToolError.NOT_FOUND -> R.string.chat_tool_not_found
    ToolError.QUERY_FAILED -> R.string.chat_tool_query_failed
    ToolError.TIMEOUT -> R.string.chat_tool_timeout
    ToolError.RESULT_TOO_LARGE -> R.string.chat_tool_result_limit
    ToolError.INVALID_DATA_REFERENCE, ToolError.INCOMPATIBLE_DATA, ToolError.DISPLAY_LIMIT -> R.string.chat_tool_invalid
}
