package io.github.chenlongapps.modelatlas.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.ChatToolActivity
import io.github.chenlongapps.modelatlas.ai.ChatToolStatus
import io.github.chenlongapps.modelatlas.ai.tools.ShowDataTool
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Composable
internal fun ChatToolGroup(
    turnId: Long,
    activities: List<IndexedValue<ChatToolActivity>>,
    enabled: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val first = activities.first()
    val name = first.value.invocation.name
    val title = stringResource(name.toolLabel())
    val count = activities.size
    val status = when {
        activities.any { it.value.status == ChatToolStatus.RUNNING } -> R.string.chat_tool_running
        activities.all { it.value.status == ChatToolStatus.FAILED } -> R.string.chat_tool_failed
        activities.all { it.value.status == ChatToolStatus.CANCELLED } -> R.string.chat_tool_cancelled
        activities.any { it.value.status == ChatToolStatus.FAILED } -> R.string.chat_tool_group_failed
        activities.any { it.value.status == ChatToolStatus.CANCELLED } -> R.string.chat_tool_group_cancelled
        else -> null
    }
    val calls = pluralStringResource(R.plurals.chat_tool_call_count, count, count)
    val subtitle = status?.let { stringResource(R.string.chat_activity_meta, calls, stringResource(it)) } ?: calls
    Column {
        ChatActivityHeader(
            text = stringResource(R.string.chat_activity_meta, title, subtitle),
            icon = name.toolIcon(),
            expanded = expanded,
            enabled = enabled,
            toggleLabel = stringResource(if (expanded) R.string.chat_tool_collapse else R.string.chat_tool_expand),
            onToggle = onToggle,
            modifier = Modifier.testTag("chat-tool-group-$turnId-${first.index}"),
            compact = true,
        )
        ChatActivityDetails(expanded) {
            Column(Modifier.padding(start = Spacing.DoubleExtraLarge, bottom = Spacing.Small), verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                activities.forEach { (index, activity) ->
                    key(index) { ChatToolRecord(activity, Modifier.testTag("chat-tool-$turnId-$index")) }
                }
            }
        }
    }
}

internal fun String?.toolIcon(): Int =
    if (this == "search_models") R.drawable.ic_search else R.drawable.ic_database

internal fun String?.runningToolLabel(): Int = when (this) {
    "search_models" -> R.string.chat_tool_searching
    "get_model_detail" -> R.string.chat_tool_detail_loading
    "get_model_benchmarks" -> R.string.chat_tool_scores_loading
    "get_benchmark_ranking" -> R.string.chat_tool_ranking_loading
    "get_model_prices" -> R.string.chat_tool_prices_loading
    ShowDataTool.NAME -> R.string.chat_tool_display_loading
    else -> R.string.chat_tool_catalog_loading
}

@Composable
private fun ChatToolRecord(activity: ChatToolActivity, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val name = stringResource(activity.invocation.name.toolLabel())
    val status = when (activity.status) {
        ChatToolStatus.RUNNING -> stringResource(R.string.chat_tool_running)
        ChatToolStatus.FAILED -> stringResource(R.string.chat_tool_failed)
        ChatToolStatus.CANCELLED -> stringResource(R.string.chat_tool_cancelled)
        ChatToolStatus.SUCCEEDED -> activity.count?.let { pluralStringResource(R.plurals.chat_tool_matches, it, it) }
            ?: stringResource(R.string.chat_tool_succeeded)
    }
    Column(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            stringResource(R.string.chat_activity_meta, name, status),
            style = MaterialTheme.typography.bodySmall,
            color = if (activity.status == ChatToolStatus.FAILED) colors.error else colors.onSurfaceVariant,
        )
        activity.invocation.arguments.forEach { argument ->
            val raw = argument.value ?: return@forEach
            val label = stringResource(argument.field.argumentLabel())
            val value = when {
                raw.isEmpty() -> stringResource(R.string.chat_tool_arg_empty)
                argument.field == "open_weights" && raw == "true" -> stringResource(R.string.chat_tool_arg_true)
                argument.field == "open_weights" && raw == "false" -> stringResource(R.string.chat_tool_arg_false)
                else -> raw
            }
            ChatToolSummary(stringResource(R.string.chat_activity_meta, label, value))
        }
        val result = remember(activity.resultContent, activity.invocation.name) { activity.resultPreview() }
        if (result.isNotEmpty()) {
            ChatToolSummary(stringResource(R.string.chat_tool_result_preview, result.joinToString(", ")))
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

/** 仅预览目录结果中的名称字段。旧记录或格式不匹配时仍显示调用状态和计数。 */
private fun ChatToolActivity.resultPreview(): List<String> {
    val content = resultContent ?: return emptyList()
    val parsed = try {
        Json.parseToJsonElement(content) as? JsonObject
    } catch (_: IllegalArgumentException) {
        null
    }
    val data = parsed?.get("data") as? JsonObject ?: return emptyList()
    fun JsonObject.name(field: String): String? = (get(field) as? JsonPrimitive)
        ?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
    val (rows, field) = when (invocation.name) {
        "search_models" -> "models" to "name"
        "get_model_detail" -> return listOfNotNull(data.name("name"))
        "get_model_benchmarks" -> "benchmarks" to "name"
        "get_benchmark_ranking" -> if (data["rankings"] is JsonArray) "rankings" to "model_name" else "benchmarks" to "name"
        "get_model_prices" -> "offerings" to "provider_name"
        else -> return emptyList()
    }
    return (data[rows] as? JsonArray).orEmpty().asSequence()
        .mapNotNull { (it as? JsonObject)?.name(field) }.distinct().take(3).toList()
}

private fun String?.toolLabel(): Int = when (this) {
    "search_models" -> R.string.chat_tool_search
    "get_model_detail" -> R.string.chat_tool_detail
    "get_model_benchmarks" -> R.string.chat_tool_model_benchmarks
    "get_benchmark_ranking" -> R.string.chat_tool_benchmark_ranking
    "get_model_prices" -> R.string.chat_tool_model_prices
    ShowDataTool.NAME -> R.string.chat_tool_display
    else -> R.string.chat_tool_generic
}

private fun String.argumentLabel(): Int = when (this) {
    "id" -> R.string.chat_tool_arg_id
    "query" -> R.string.chat_tool_arg_query
    "lab" -> R.string.chat_tool_arg_lab
    "open_weights" -> R.string.chat_tool_arg_weights
    "release_date_from" -> R.string.chat_tool_arg_release_from
    "release_date_to" -> R.string.chat_tool_arg_release_to
    "min_context" -> R.string.chat_tool_arg_context
    "min_output" -> R.string.chat_tool_arg_output
    "input_modalities" -> R.string.chat_tool_arg_inputs
    "output_modalities" -> R.string.chat_tool_arg_outputs
    "limit" -> R.string.chat_tool_arg_limit
    "component_type" -> R.string.chat_tool_arg_component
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
