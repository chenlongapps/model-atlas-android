package io.github.chenlongapps.modelatlas.ai.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** 生成 schema 与校验共用边界。界面回显固定选项、数字及明确允许的目录文本参数。 */
internal class ToolParameter private constructor(
    val schema: JsonObject,
    val required: Boolean = false,
    val showValue: Boolean = false,
    val accepts: (JsonElement) -> Boolean,
) {
    companion object {
        private val IntegerLiteral = Regex("-?(0|[1-9][0-9]*)")
        private val DataReference = Regex("data_[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

        fun text(
            description: String,
            maxLength: Int,
            required: Boolean = false,
            showValue: Boolean = false,
        ) = ToolParameter(buildJsonObject {
            put("type", "string")
            put("description", description)
            put("minLength", 1)
            put("maxLength", maxLength)
        }, required = required, showValue = showValue) { value ->
            value is JsonPrimitive && value.isString && value.content.length in 1..maxLength &&
                value.content.isNotBlank() && value.content.none(Char::isISOControl)
        }

        fun integer(description: String, min: Long, max: Long) = ToolParameter(buildJsonObject {
            put("type", "integer")
            put("description", description)
            put("minimum", min)
            put("maximum", max)
        }, showValue = true) { value ->
            value is JsonPrimitive && !value.isString && IntegerLiteral.matches(value.content) &&
                value.longOrNull?.let { it in min..max } == true
        }

        fun boolean(description: String) = ToolParameter(buildJsonObject {
            put("type", "boolean")
            put("description", description)
        }, showValue = true) { value ->
            value is JsonPrimitive && !value.isString && (value.content == "true" || value.content == "false")
        }

        fun choices(description: String, options: Set<String>) = ToolParameter(buildJsonObject {
            put("type", "array")
            put("description", description)
            put("maxItems", options.size)
            put("uniqueItems", true)
            put("items", buildJsonObject {
                put("type", "string")
                put("enum", buildJsonArray { options.forEach { add(it) } })
            })
        }, showValue = true) { value ->
            value is JsonArray && value.size <= options.size && value.distinct().size == value.size &&
                value.all { it is JsonPrimitive && it.isString && it.content in options }
        }

        fun choice(description: String, options: List<String>) = ToolParameter(buildJsonObject {
            put("type", "string")
            put("description", description)
            put("enum", buildJsonArray { options.forEach { add(it) } })
        }, required = true, showValue = true) { value ->
            value is JsonPrimitive && value.isString && value.content in options
        }

        fun references(max: Int) = ToolParameter(buildJsonObject {
            put("type", "array")
            put("description", "Ordered data_ref values from earlier tool results in this turn.")
            put("minItems", 1)
            put("maxItems", max)
            put("uniqueItems", true)
            put("items", buildJsonObject {
                put("type", "string")
                put("pattern", "^${DataReference.pattern}$")
            })
        }, required = true) { value ->
            value is JsonArray && value.size in 1..max && value.distinct().size == value.size &&
                value.all { it is JsonPrimitive && it.isString && DataReference.matches(it.content) }
        }
    }
}
