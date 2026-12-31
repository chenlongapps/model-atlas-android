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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutBoundsHolder
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.data.model.BenchmarkBoard
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkIdentity
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkResultRow
import io.github.chenlongapps.modelatlas.ui.benchmark.BenchmarkScale
import io.github.chenlongapps.modelatlas.ui.benchmark.benchmarkChartRange
import io.github.chenlongapps.modelatlas.ui.model.LocalModelSharedTransition
import io.github.chenlongapps.modelatlas.ui.model.ModelIdentity
import io.github.chenlongapps.modelatlas.data.model.labLabel
import io.github.chenlongapps.modelatlas.ui.model.ModelIdentitySnapshot
import io.github.chenlongapps.modelatlas.ui.model.ModelModalities
import io.github.chenlongapps.modelatlas.ui.model.modelCardContainerModifier
import io.github.chenlongapps.modelatlas.ui.modeldetail.OverviewDates
import io.github.chenlongapps.modelatlas.ui.modeldetail.OverviewMetrics
import io.github.chenlongapps.modelatlas.ui.modellist.ModelCard
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

internal data class AssistantModelSource(
    val conversationKey: Long,
    val turnId: Long,
    val replyAttempt: Int,
    val componentIndex: Int,
    val cardIndex: Int = 0,
)

internal data class AssistantModelSelection(val identity: ModelIdentitySnapshot, val source: AssistantModelSource)

@Composable
internal fun AssistantDataRenderer(
    component: AssistantDataComponent,
    onOpenModel: ((AssistantModelSelection) -> Unit)?,
    interactive: Boolean = true,
    source: AssistantModelSource? = null,
    viewport: LayoutBoundsHolder? = null,
) {
    Box(Modifier.fillMaxWidth().testTag("chat-data:${component.type.wireName}")) {
        when (component) {
            is AssistantDataComponent.ModelList -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                component.models.forEachIndexed { index, model ->
                    val cardSource = source?.copy(cardIndex = index)
                    AssistantModelCard(cardSource, viewport) {
                        ModelCard(
                            model,
                            onOpenDetail = if (onOpenModel != null && cardSource != null) {
                                {
                                    onOpenModel(AssistantModelSelection(
                                        ModelIdentitySnapshot(model.id, model.name, model.labLabel, model.openWeights, model.license),
                                        cardSource,
                                    ))
                                }
                            } else null,
                            showCatalogExtras = false,
                        )
                    }
                }
            }
            is AssistantDataComponent.ModelDetail -> AssistantModelCard(source, viewport) {
                val identity = ModelIdentitySnapshot(
                    component.id, component.name,
                    labLabel(component.id.substringBefore('/', "").takeIf(String::isNotBlank), component.labDisplayName),
                    component.metadata.openWeights, component.license,
                )
                AssistantModelDetail(component, identity, if (onOpenModel != null && source != null) {
                    { onOpenModel(AssistantModelSelection(identity, source)) }
                } else null)
            }
            is AssistantDataComponent.BenchmarkRanking -> AssistantRanking(component.board)
            is AssistantDataComponent.BenchmarkScores -> AssistantBenchmarkScores(component.rows, interactive)
            is AssistantDataComponent.ApiPriceComparison -> AssistantPriceComparison(component.rows, interactive)
        }
    }
}

@Composable
private fun AssistantModelCard(
    source: AssistantModelSource?,
    viewport: LayoutBoundsHolder?,
    content: @Composable () -> Unit,
) {
    val transition = LocalModelSharedTransition.current
    if (source == null || viewport == null || transition == null) {
        content()
        return
    }
    // 惰性列表也会组合视口外的内容，只注册已放置且与消息视口相交的卡片。
    var inViewport by remember(source) { mutableStateOf(false) }
    val updateVisibility = remember(source) { { visible: Boolean -> inViewport = visible } }
    Box(Modifier.fillMaxWidth().onVisibilityChanged(minFractionVisible = 0f, viewportBounds = viewport, callback = updateVisibility)) {
        CompositionLocalProvider(LocalModelSharedTransition provides transition.copy(enabled = inViewport, source = source)) {
            content()
        }
    }
}

@Composable
private fun AssistantModelDetail(
    model: AssistantDataComponent.ModelDetail,
    identity: ModelIdentitySnapshot,
    onOpenModel: (() -> Unit)?,
) {
    val modifier = Modifier.fillMaxWidth().then(modelCardContainerModifier(model.id)).testTag("model:${model.id}")
    val content: @Composable () -> Unit = {
        val metadata = model.metadata
        Column(Modifier.padding(Spacing.CardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap)) {
            ModelIdentity(identity.name, identity.labLabel, identity.openWeights, identity.license, modelId = model.id)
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
            onClick = onOpenModel,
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
        Column(Modifier.padding(Spacing.CardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap), content = content)
    }
}
