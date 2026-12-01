package io.github.chenlongapps.modelatlas.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkIdentity
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkResultRow
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkScale
import io.github.chenlongapps.modelatlas.ui.benchmark.benchmarkChartRange
import io.github.chenlongapps.modelatlas.ui.model.ModelIdentity
import io.github.chenlongapps.modelatlas.ui.model.ModelModalities
import io.github.chenlongapps.modelatlas.ui.modeldetail.OverviewDates
import io.github.chenlongapps.modelatlas.ui.modeldetail.OverviewMetrics
import io.github.chenlongapps.modelatlas.ui.modellist.ModelCard

@Composable
internal fun AssistantDataRenderer(
    component: AssistantDataComponent,
    onOpenModel: ((String) -> Unit)?,
    interactive: Boolean = true,
) {
    Box(Modifier.fillMaxWidth().testTag("chat-data:${component.type.wireName}")) {
        when (component) {
            is AssistantDataComponent.ModelList -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                component.models.forEach { model ->
                    ModelCard(model, onOpenDetail = onOpenModel?.let { open -> { open(model.id) } }, showCatalogExtras = false)
                }
            }
            is AssistantDataComponent.ModelDetail -> AssistantModelDetail(component, onOpenModel)
            is AssistantDataComponent.BenchmarkRanking -> AssistantRanking(component.board)
            is AssistantDataComponent.BenchmarkScores -> AssistantBenchmarkScores(component.rows, interactive)
            is AssistantDataComponent.ApiPriceComparison -> AssistantPriceComparison(component.rows, interactive)
        }
    }
}

@Composable
private fun AssistantModelDetail(model: AssistantDataComponent.ModelDetail, onOpenModel: ((String) -> Unit)?) {
    val modifier = Modifier.fillMaxWidth().testTag("model:${model.id}")
    val content: @Composable () -> Unit = {
        val metadata = model.metadata
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ModelIdentity(model.name, model.id.substringBefore('/', "").takeIf(String::isNotBlank),
                metadata.openWeights, model.license)
            OverviewMetrics(metadata, model.parameters)
            OverviewDates(metadata)
            ModelModalities(metadata.inputModalities, metadata.outputModalities, showText = true)
        }
    }
    if (onOpenModel == null) {
        Surface(modifier, shape = MaterialTheme.shapes.large, content = content)
    } else {
        val label = stringResource(R.string.detail_open)
        Surface(
            onClick = { onOpenModel(model.id) },
            modifier = modifier.semantics { role = Role.Button; onClick(label = label, action = null) },
            shape = MaterialTheme.shapes.large,
            content = content,
        )
    }
}

@Composable
private fun AssistantRanking(board: BenchmarkBoard) {
    val range = remember(board) {
        benchmarkChartRange(board.rankings.mapNotNull { it.score }, board.minScore, board.maxScore)
    }
    DataSurface {
        BenchmarkIdentity(board, sharedElementsEnabled = false)
        board.rankings.forEach { BenchmarkResultRow(it, board.unit, range) }
        BenchmarkScale(range, board.unit)
    }
}

@Composable
private fun DataSurface(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
