package io.github.chenlongapps.modelatlas.ai.tools.catalog

import io.github.chenlongapps.modelatlas.ai.tools.ApiPriceRow
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.ReadOnlyTool
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolParameter
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import io.github.chenlongapps.modelatlas.ai.tools.ToolSession
import io.github.chenlongapps.modelatlas.data.model.ModelDetailPrice
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import javax.inject.Inject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class GetModelPricesTool @Inject constructor(private val repository: ModelRepository) : ReadOnlyTool {
    override val name = "get_model_prices"
    override val description = "Get local Models.dev prices per explicitly linked provider offering in USD per million tokens. Includes base prices, tier conditions, and mode prices where provided."
    override val parameters = mapOf(
        "id" to canonicalModelIdParameter,
        "provider_id" to ToolParameter.text("Exact provider ID. Omit to include all linked providers.", 120, showValue = true),
    ) + catalogPageParameters

    override suspend fun execute(arguments: JsonObject, session: ToolSession): ToolResult {
        val page = arguments.catalogPageRequest(session, name) ?: return ToolResult.Failure(ToolError.INVALID_CURSOR)
        val id = requireNotNull(arguments.textArgument("id"))
        val model = session.detail(repository, id)
            ?: return ToolResult.Failure(ToolError.NOT_FOUND)
        val providerId = arguments.textArgument("provider_id")
        val services = model.providers.filter { providerId == null || it.id == providerId }.flatMap { provider ->
            provider.offerings.map { provider to it }
        }
        return catalogPage(page, "offerings", services, metadata = {
            put("id", model.id)
            put("name", model.name)
            put("currency", "USD")
            put("per_tokens", 1_000_000)
        }, display = { rows ->
            AssistantDataComponent.ApiPriceComparison(
                rows.map { (provider, offering) ->
                    ApiPriceRow(model.id, model.name, provider.name, offering.id, offering.price?.copy(tiers = null))
                },
            )
        }) { (provider, offering) ->
            buildJsonObject {
                put("provider_id", provider.id)
                put("provider_name", provider.name)
                put("documentation_url", provider.documentationUrl)
                put("offering_id", offering.id)
                put("offering_name", offering.name)
                put("price", offering.price?.toToolPrice() ?: JsonNull)
                put("modes", offering.modes?.let { modes ->
                    JsonObject(modes.mapValues { (_, price) -> price?.toToolPrice() ?: JsonNull })
                } ?: JsonNull)
                put("source", offering.source)
                put("fetched_at_epoch_millis", offering.fetchedAtEpochMillis)
            }
        }
    }
}

private fun ModelDetailPrice.toToolPrice(): JsonObject = buildJsonObject {
    put("input", input)
    put("output", output)
    put("cache_read", cacheRead)
    put("cache_write", cacheWrite)
    put("reasoning", reasoning)
    put("input_audio", inputAudio)
    put("output_audio", outputAudio)
    put("tiers", tiers?.let { rows ->
        JsonArray(rows.map { tier ->
            buildJsonObject {
                put("type", tier.type)
                put("size", tier.size)
                put("price", tier.price.toToolPrice())
            }
        })
    } ?: JsonNull)
}
