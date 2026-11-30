package io.github.chenlongapps.modelatlas.ai.tools.catalog

import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.LlmTool
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolParameter
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import io.github.chenlongapps.modelatlas.ai.tools.ToolSession
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.model.knownModalityCategories
import io.github.chenlongapps.modelatlas.data.model.toModalityCategories
import io.github.chenlongapps.modelatlas.data.repository.ModelRepository
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException
import javax.inject.Inject
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.coroutines.coroutineContext

internal class SearchModelsTool @Inject constructor(private val repository: ModelRepository) : LlmTool {
    override val name = "search_models"
    override val description = """
        Search the local ModelAtlas catalog. All filters must match.
        For relative release dates, resolve the range using the current date in the system message.
        Date filters exclude unknown dates and include year- or month-only dates only if the whole period fits.
        Results include release_date at its reported precision, or null if unknown. Results are limited; use a returned canonical ID to query details.
    """.trimIndent()
    override val parameters = mapOf(
        "query" to ToolParameter.text("Model name or canonical ID. Each whitespace-separated term must match.", 160),
        "lab" to ToolParameter.text("Exact lab identifier (canonical ID prefix), e.g. deepseek.", 120),
        "open_weights" to ToolParameter.boolean("Reported open weights status. Omit to include unknown status."),
        "release_date_from" to ToolParameter.text("Inclusive earliest release date (YYYY-MM-DD). Omit for no lower bound.", 10),
        "release_date_to" to ToolParameter.text("Inclusive latest release date (YYYY-MM-DD). Omit for no upper bound.", 10),
        "min_context" to ToolParameter.integer("Inclusive minimum context length in tokens.", 0, Long.MAX_VALUE),
        "min_output" to ToolParameter.integer("Inclusive minimum output length in tokens.", 0, Long.MAX_VALUE),
        "input_modalities" to ToolParameter.choices("All required input modality categories.", knownModalityCategories),
        "output_modalities" to ToolParameter.choices("All required output modality categories.", knownModalityCategories),
        "limit" to catalogLimitParameter,
    )

    override suspend fun execute(arguments: JsonObject, session: ToolSession): ToolResult {
        val releaseDates = if ("release_date_from" in arguments || "release_date_to" in arguments) {
            arguments.releaseDateFilter()?.takeUnless { it.isEmpty() }
                ?: return ToolResult.Failure(ToolError.INVALID_ARGUMENTS)
        } else null
        val terms = arguments["query"]?.jsonPrimitive?.content?.trim()?.split(Whitespace).orEmpty()
        val lab = arguments["lab"]?.jsonPrimitive?.content?.trim()
        val weights = arguments["open_weights"]?.jsonPrimitive?.boolean
        val minContext = arguments["min_context"]?.jsonPrimitive?.long
        val minOutput = arguments["min_output"]?.jsonPrimitive?.long
        val inputs = arguments.modalities("input_modalities")
        val outputs = arguments.modalities("output_modalities")
        val limit = arguments.catalogLimit()

        val context = coroutineContext
        val matches = session.models(repository).filter { model ->
            context.ensureActive()
            terms.all { model.name.contains(it, ignoreCase = true) || model.id.contains(it, ignoreCase = true) } &&
                (lab == null || model.lab.equals(lab, ignoreCase = true)) &&
                (weights == null || model.openWeights == weights) &&
                (minContext == null || model.contextLimitTokens?.let { it >= minContext } == true) &&
                (minOutput == null || model.outputLimitTokens?.let { it >= minOutput } == true) &&
                (inputs.isEmpty() || model.inputModalities.toModalityCategories()?.containsAll(inputs) == true) &&
                (outputs.isEmpty() || model.outputModalities.toModalityCategories()?.containsAll(outputs) == true) &&
                (releaseDates == null || model.releaseDate?.reportedDateRange()?.let {
                    it.start in releaseDates && it.endInclusive in releaseDates
                } == true)
        }.sortedWith(ModelOrder)

        val models = matches.take(limit).map { model ->
            model.copy(
                license = null, price = null,
                inputModalities = model.inputModalities.toModalityCategories(),
                outputModalities = model.outputModalities.toModalityCategories(),
            )
        }
        val rows = models.map { model ->
            SearchRow(
                id = model.id,
                name = model.name,
                lab = model.lab,
                releaseDate = model.releaseDate,
                openWeights = model.openWeights,
                context = model.contextLimitTokens,
                output = model.outputLimitTokens,
                inputModalities = model.inputModalities,
                outputModalities = model.outputModalities,
            )
        }
        val result = SearchResult(matches.size, rows.size, matches.size > rows.size, rows)
        return ToolResult.Success(
            Json.encodeToJsonElement(SearchResult.serializer(), result), result.total, result.truncated,
            displayData = AssistantDataComponent.ModelList(models),
        )
    }

    private fun JsonObject.modalities(field: String) = (get(field) as? JsonArray).orEmpty().map { it.jsonPrimitive.content }

    private fun JsonObject.releaseDateFilter(): ClosedRange<LocalDate>? = try {
        val from = get("release_date_from")?.jsonPrimitive?.content?.let(LocalDate::parse) ?: LocalDate.MIN
        val to = get("release_date_to")?.jsonPrimitive?.content?.let(LocalDate::parse) ?: LocalDate.MAX
        from..to
    } catch (_: DateTimeParseException) {
        null
    }

    private fun String.reportedDateRange(): ClosedRange<LocalDate>? = try {
        when (length) {
            4 -> LocalDate.parse("$this-01-01").let { it..it.withDayOfYear(it.lengthOfYear()) }
            7 -> YearMonth.parse(this).let { it.atDay(1)..it.atEndOfMonth() }
            10 -> LocalDate.parse(this).let { it..it }
            else -> null
        }
    } catch (_: DateTimeParseException) {
        null
    }

    private companion object {
        val Whitespace = Regex("\\s+")
        val ModelOrder = compareBy<ModelSummary, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id }
    }
}

@Serializable
private data class SearchResult(
    @SerialName("total_matches") val total: Int,
    @SerialName("returned_count") val returned: Int,
    val truncated: Boolean,
    val models: List<SearchRow>,
)

@Serializable
private data class SearchRow(
    val id: String,
    val name: String,
    val lab: String?,
    @SerialName("release_date") val releaseDate: String?,
    @SerialName("open_weights") val openWeights: Boolean?,
    @SerialName("context_limit_tokens") val context: Long?,
    @SerialName("output_limit_tokens") val output: Long?,
    @SerialName("input_modalities") val inputModalities: List<String>?,
    @SerialName("output_modalities") val outputModalities: List<String>?,
)
