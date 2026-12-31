package io.github.chenlongapps.modelatlas.ai.tools.catalog

import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.ReadOnlyTool
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolParameter
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import io.github.chenlongapps.modelatlas.ai.tools.ToolSession
import io.github.chenlongapps.modelatlas.data.model.toModalityCategories
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import javax.inject.Inject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

internal class GetModelDetailTool @Inject constructor(private val repository: ModelRepository) : ReadOnlyTool {
    override val name = "get_model_detail"
    override val description = "Look up a local model by its exact canonical ID. Returns model specifications, capabilities and provenance."
    override val parameters = mapOf(
        "id" to ToolParameter.text("Exact canonical model ID from search_models, including its lab prefix when present.", 256, required = true, showValue = true),
    )

    override suspend fun execute(arguments: JsonObject, session: ToolSession): ToolResult {
        val id = arguments.getValue("id").jsonPrimitive.content.trim()
        val detail = session.detail(repository, id)
            ?: return ToolResult.Failure(ToolError.NOT_FOUND)

        val metadata = detail.metadata
        val result = DetailResult(
            id = detail.id,
            name = detail.name,
            lab = detail.lab,
            family = metadata.family,
            source = detail.source,
            fetchedAt = detail.fetchedAtEpochMillis,
            releaseDate = metadata.releaseDate,
            knowledgeCutoff = metadata.knowledgeCutoff,
            openWeights = metadata.openWeights,
            license = detail.license,
            context = metadata.contextLimitTokens,
            input = metadata.inputLimitTokens,
            output = metadata.outputLimitTokens,
            inputModalities = metadata.inputModalities.toModalityCategories(),
            outputModalities = metadata.outputModalities.toModalityCategories(),
            capabilities = Capabilities(
                attachment = metadata.attachment,
                reasoning = metadata.reasoning,
                toolCall = metadata.toolCall,
                structuredOutput = metadata.structuredOutput,
                temperature = metadata.temperature,
            ),
            parameters = detail.parameters?.let { parameters ->
                Parameters(
                    total = parameters.totalBillion?.toPlainString(),
                    active = parameters.activeBillion?.toPlainString(),
                    components = parameters.components?.map {
                        ParameterComponent(it.name, it.totalBillion?.toPlainString(), it.activeBillion?.toPlainString())
                    },
                )
            },
        )
        return ToolResult.Success(
            Json.encodeToJsonElement(DetailResult.serializer(), result),
            displayData = AssistantDataComponent.ModelDetail(
                detail.id, detail.name, metadata.copy(
                    description = null, sourceLastUpdated = null,
                    inputModalities = result.inputModalities, outputModalities = result.outputModalities,
                ),
                detail.license, detail.parameters?.copy(sources = null, notes = null, components = null),
                detail.labDisplayName,
            ),
        )
    }
}

@Serializable
private data class DetailResult(
    val id: String,
    val name: String,
    val lab: String?,
    val family: String?,
    val source: String,
    @SerialName("fetched_at_epoch_millis") val fetchedAt: Long,
    @SerialName("release_date") val releaseDate: String?,
    @SerialName("knowledge_cutoff") val knowledgeCutoff: String?,
    @SerialName("open_weights") val openWeights: Boolean?,
    val license: String?,
    @SerialName("context_limit_tokens") val context: Long?,
    @SerialName("input_limit_tokens") val input: Long?,
    @SerialName("output_limit_tokens") val output: Long?,
    @SerialName("input_modalities") val inputModalities: List<String>?,
    @SerialName("output_modalities") val outputModalities: List<String>?,
    val capabilities: Capabilities,
    val parameters: Parameters?,
)

@Serializable
private data class Capabilities(
    val attachment: Boolean?,
    val reasoning: Boolean?,
    @SerialName("tool_call") val toolCall: Boolean?,
    @SerialName("structured_output") val structuredOutput: Boolean?,
    val temperature: Boolean?,
)

@Serializable
private data class Parameters(
    @SerialName("total_billion") val total: String?,
    @SerialName("active_billion") val active: String?,
    val components: List<ParameterComponent>?,
)

@Serializable
private data class ParameterComponent(
    val name: String,
    @SerialName("total_billion") val total: String?,
    @SerialName("active_billion") val active: String?,
)
