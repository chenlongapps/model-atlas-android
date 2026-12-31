package io.github.chenlongapps.modelatlas.ui.modeldetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import io.github.chenlongapps.modelatlas.ui.components.glass.glassControl
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.model.localizedAtlasDescription
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.ui.model.ModelIdentity
import io.github.chenlongapps.modelatlas.ui.model.ModelModalities
import io.github.chenlongapps.modelatlas.ui.model.ModelIdentitySnapshot
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

/** 居中身份、描述、模态与已支持能力；精确参数仅放在概览。 */
@Composable
internal fun ModelDetailHeader(
    model: ModelDetail?,
    collapseProgress: () -> Float,
    onNameBoundsChanged: (Rect) -> Unit,
    initialIdentity: ModelIdentitySnapshot? = null,
    sharedElementsEnabled: Boolean = true,
) {
    val identity = model?.let { ModelIdentitySnapshot(it.id, it.name, it.labLabel, it.metadata.openWeights, it.license) }
        ?: initialIdentity ?: return
    var headerCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().testTag("model-detail-summary").onPlaced { headerCoordinates = it }) {
        Column(
            Modifier.fillMaxWidth().testTag("model-detail-hero").padding(horizontal = Spacing.DoubleExtraLarge)
                .padding(top = Spacing.Small, bottom = Spacing.ExtraLarge),
            verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
        ) {
            ModelIdentity(
                identity.name, identity.labLabel, identity.openWeights, identity.license,
                modifier = Modifier.fillMaxWidth(), nameStyle = MaterialTheme.typography.headlineMedium, centered = true,
                modelId = identity.id, sharedElementsEnabled = sharedElementsEnabled,
                nameModifier = Modifier.onGloballyPositioned { coordinates ->
                    headerCoordinates?.takeIf { it.isAttached }?.let { header ->
                        // 只回报标题在首条内的相对位置，滚动不改变测量值；长名称／字号变化会重新测量。
                        onNameBoundsChanged(header.localBoundingBoxOf(coordinates, clipBounds = false))
                    }
                }.graphicsLayer { alpha = 1f - collapseProgress() }.semantics {
                    if (collapseProgress() >= 0.5f) hideFromAccessibility()
                },
            )
            if (model != null) {
                Text(
                    localizedAtlasDescription(model.metadata.description, model.metadata.descriptionZhCn)
                        ?: stringResource(R.string.detail_description_missing),
                    Modifier.fillMaxWidth().testTag("model-description"),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                )
                ModelModalities(model.metadata.inputModalities, model.metadata.outputModalities,
                    Modifier.fillMaxWidth(), showText = true, centered = true)
                val capabilities = listOf(
                    R.string.detail_reasoning to model.metadata.reasoning,
                    R.string.detail_tool_call to model.metadata.toolCall,
                    R.string.detail_structured_output to model.metadata.structuredOutput,
                    R.string.detail_attachment to model.metadata.attachment,
                    R.string.detail_temperature to model.metadata.temperature,
                ).filter { it.second == true }
                if (capabilities.isNotEmpty()) {
                    FlowRow(
                        Modifier.fillMaxWidth().testTag("model-detail-capability-badges"),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
                    ) {
                        capabilities.forEach { (label, _) ->
                            Text(stringResource(label), style = MaterialTheme.typography.labelLarge,
                                color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = Spacing.ExtraSmall))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DetailHeaderBar(
    onBack: () -> Unit,
    topInset: Dp,
    modelName: String?,
    collapseProgress: () -> Float,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
) {
    val title = stringResource(R.string.detail_title)
    Row(
        modifier.fillMaxWidth().padding(top = topInset).testTag("model-detail-header")
            .padding(horizontal = Spacing.PageGutter, vertical = Spacing.Small),
        horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap), verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(Dimensions.MinTouchTarget).glassControl(backdrop)) {
            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_back))
        }
        Box(Modifier.weight(1f).heightIn(min = Dimensions.MinTouchTarget).semantics {
            if (collapseProgress() < 0.5f) {
                contentDescription = title
                heading()
            }
        }, contentAlignment = Alignment.Center) {
            if (modelName != null) Text(modelName,
                Modifier.testTag("model-detail-collapsed-name").graphicsLayer {
                    val progress = collapseProgress()
                    alpha = progress
                    translationY = 8.dp.toPx() * (1f - progress)
                }.glassControl(backdrop).padding(horizontal = Spacing.Large, vertical = Spacing.Small).clearAndSetSemantics {
                    if (collapseProgress() >= 0.5f) {
                        contentDescription = modelName
                        heading()
                    }
                },
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        action()
    }
}
