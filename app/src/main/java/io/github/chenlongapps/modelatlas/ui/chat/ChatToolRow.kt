package io.github.chenlongapps.modelatlas.ui.chat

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.tools.ToolError

@Composable
internal fun ChatToolRow(activity: ChatToolActivity, enabled: Boolean, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val name = stringResource(when (activity.invocation.name) {
        "search_models" -> R.string.chat_tool_search
        "get_model_detail" -> R.string.chat_tool_detail
        "get_model_benchmarks" -> R.string.chat_tool_model_benchmarks
        "get_benchmark_ranking" -> R.string.chat_tool_benchmark_ranking
        "get_model_prices" -> R.string.chat_tool_model_prices
        else -> R.string.chat_tool_generic
    })
    val status = when (activity.status) {
        ChatToolStatus.RUNNING -> stringResource(R.string.chat_tool_running)
        ChatToolStatus.FAILED -> stringResource(R.string.chat_tool_failed)
        ChatToolStatus.CANCELLED -> stringResource(R.string.chat_tool_cancelled)
        ChatToolStatus.SUCCEEDED -> activity.count?.let { stringResource(R.string.chat_tool_matches, it) }
            ?: stringResource(R.string.chat_tool_succeeded)
    }
    val toggleLabel = stringResource(if (expanded) R.string.chat_tool_collapse else R.string.chat_tool_expand)
    Column {
        Row(
            modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(enabled = enabled, onClickLabel = toggleLabel, role = Role.Button) { expanded = !expanded }
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.chat_tool_status, name, status),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = if (activity.status == ChatToolStatus.FAILED) colors.error else colors.onSurfaceVariant,
            )
            Icon(
                painterResource(R.drawable.ic_expand_more), contentDescription = null,
                modifier = Modifier.size(20.dp).rotate(if (expanded) 180f else 0f),
                tint = colors.onSurfaceVariant,
            )
        }
        if (expanded) Column(
            Modifier.padding(start = 8.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            activity.invocation.arguments.forEach { argument ->
                val label = stringResource(when (argument.field) {
                    "id" -> R.string.chat_tool_arg_id
                    "query" -> R.string.chat_tool_arg_query
                    "lab" -> R.string.chat_tool_arg_lab
                    "open_weights" -> R.string.chat_tool_arg_weights
                    "min_context" -> R.string.chat_tool_arg_context
                    "min_output" -> R.string.chat_tool_arg_output
                    "input_modalities" -> R.string.chat_tool_arg_inputs
                    "output_modalities" -> R.string.chat_tool_arg_outputs
                    "limit" -> R.string.chat_tool_arg_limit
                    "benchmark" -> R.string.chat_tool_arg_benchmark
                    "category" -> R.string.chat_tool_arg_category
                    "provider_id" -> R.string.chat_tool_arg_provider
                    else -> R.string.chat_tool_arg_generic
                })
                val value = when (argument.value) {
                    null -> stringResource(R.string.chat_tool_arg_provided)
                    "true" -> stringResource(R.string.chat_tool_arg_true)
                    "false" -> stringResource(R.string.chat_tool_arg_false)
                    "" -> stringResource(R.string.chat_tool_arg_empty)
                    else -> argument.value
                }
                ChatToolSummary(stringResource(R.string.chat_tool_status, label, value))
            }
            ChatToolSummary(when {
                activity.error != null -> stringResource(when (activity.error) {
                    ToolError.UNKNOWN_TOOL -> R.string.chat_tool_unknown
                    ToolError.INVALID_ARGUMENTS -> R.string.chat_tool_invalid
                    ToolError.NOT_FOUND -> R.string.chat_tool_not_found
                    ToolError.QUERY_FAILED -> R.string.chat_tool_query_failed
                    ToolError.TIMEOUT -> R.string.chat_tool_timeout
                    ToolError.RESULT_TOO_LARGE -> R.string.chat_tool_result_limit
                })
                activity.truncated -> stringResource(R.string.chat_tool_truncated)
                else -> status
            })
        }
    }
}

@Composable
private fun ChatToolSummary(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
