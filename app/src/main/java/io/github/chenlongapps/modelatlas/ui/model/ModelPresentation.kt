package io.github.chenlongapps.modelatlas.ui.model

import io.github.chenlongapps.modelatlas.ui.modellist.CatalogUpdate
import io.github.chenlongapps.modelatlas.ui.modellist.CrossfadeField
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.modellist.ModelLogo
import io.github.chenlongapps.modelatlas.ui.modellist.formatCompactTokenCount
import io.github.chenlongapps.modelatlas.ui.modellist.formatModality
import io.github.chenlongapps.modelatlas.ui.modellist.formatTokenCount
import io.github.chenlongapps.modelatlas.ui.modellist.labDisplayName
import io.github.chenlongapps.modelatlas.ui.modellist.modalityIcon
import io.github.chenlongapps.modelatlas.ui.modellist.shortLicenseLabel
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Layout
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

/** 列表与详情共用身份结构；身份共享过渡与外层整卡展开同时进行。 */
@Composable
internal fun ModelIdentity(
    name: String,
    lab: String?,
    openWeights: Boolean?,
    license: String?,
    modifier: Modifier = Modifier,
    nameStyle: TextStyle = MaterialTheme.typography.titleMedium,
    logoModifier: Modifier = Modifier,
    nameModifier: Modifier = Modifier,
    labModifier: Modifier = Modifier,
    weightsModifier: Modifier = Modifier,
    centered: Boolean = false,
    modelId: String? = null,
    sharedElementsEnabled: Boolean = true,
    showClosedWeights: Boolean = true,
    subdued: Boolean = false,
    update: CatalogUpdate? = null,
) {
    val logo = logoModifier.then(modelSharedModifier(modelId, ModelIdentityRole.LOGO, sharedElementsEnabled))
    val nameElement = modelSharedModifier(modelId, ModelIdentityRole.NAME, sharedElementsEnabled)
    val labElement = labModifier.then(modelSharedModifier(modelId, ModelIdentityRole.LAB, sharedElementsEnabled))
    val weights = weightsModifier.then(modelSharedModifier(modelId, ModelIdentityRole.WEIGHTS, sharedElementsEnabled))
    if (centered) {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap)) {
            ModelLogo(modelId, logo, size = 88.dp)
            Text(name, Modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally)
                .then(nameModifier).then(nameElement).testTag("model-name").semantics { heading() },
                style = nameStyle, textAlign = TextAlign.Center)
            ModelLabAndWeights(lab, openWeights, license, labModifier = labElement, weightsModifier = weights, centered = true,
                showClosedWeights = showClosedWeights)
        }
        return
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap), verticalAlignment = Alignment.Top) {
        ModelLogo(modelId, logo)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
            val previous = modelId?.let { update?.previous(it) }
            update.CrossfadeField(previous != null && previous.name != name) { old ->
                Text(if (old) previous!!.name else name,
                    if (old) Modifier else nameModifier.then(nameElement).testTag("model-name").semantics { heading() },
                    style = nameStyle)
            }
            ModelLabAndWeights(lab, openWeights, license, labModifier = labElement, weightsModifier = weights,
                showClosedWeights = showClosedWeights, previous = previous, update = update, subdued = subdued)
        }
    }
}

@Composable
private fun ModelLabAndWeights(
    lab: String?, openWeights: Boolean?, license: String?,
    modifier: Modifier = Modifier,
    labModifier: Modifier = Modifier,
    weightsModifier: Modifier = Modifier,
    centered: Boolean = false,
    showClosedWeights: Boolean = true,
    previous: ModelSummary? = null,
    update: CatalogUpdate? = null,
    subdued: Boolean = false,
) {
    FlowRow(
        modifier = modifier.then(if (centered) Modifier.fillMaxWidth() else Modifier),
        horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap, if (centered) Alignment.CenterHorizontally else Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(lab?.let(::labDisplayName) ?: stringResource(R.string.no_data), labModifier.testTag("model-lab"),
            style = MaterialTheme.typography.bodyMedium,
            color = if (subdued) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
        val changed = previous != null && (previous.openWeights != openWeights ||
            openWeights == true && shortLicenseLabel(previous.license) != shortLicenseLabel(license))
        update.CrossfadeField(changed) { old ->
            if (old) ModelWeightsBadge(previous!!.openWeights, previous.license, showClosedWeights = showClosedWeights, subdued = subdued)
            else ModelWeightsBadge(openWeights, license, weightsModifier, showClosedWeights, subdued)
        }
    }
}

/** 卡片可省略「权重未公开」标签；公开与未知状态仍按原样展示。 */
@Composable
internal fun ModelWeightsBadge(
    openWeights: Boolean?,
    license: String?,
    modifier: Modifier = Modifier,
    showClosedWeights: Boolean = true,
    subdued: Boolean = false,
) {
    if (openWeights == false && !showClosedWeights) return
    val status = when (openWeights) {
        true -> stringResource(R.string.model_list_open_weights_yes)
        false -> stringResource(R.string.model_list_open_weights_no)
        null -> stringResource(R.string.model_list_open_weights, stringResource(R.string.no_data))
    }
    val shortLicense = shortLicenseLabel(license)
    ModelInfoBadge(
        text = if (openWeights == true && shortLicense != null) {
            stringResource(R.string.model_list_weights_with_license, status, shortLicense)
        } else status,
        modifier = modifier.testTag("model-weights"),
        highlighted = openWeights == true && !subdued,
    )
}

/** 非交互标签；详情可展示文字，但不改变标签的圆角、颜色和图标。 */
@Composable
internal fun ModelInfoBadge(
    text: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    @DrawableRes icon: Int? = null,
    showText: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = if (highlighted) colors.tertiaryContainer else colors.surfaceContainerLow,
        contentColor = if (highlighted) colors.onTertiaryContainer else colors.onSurfaceVariant,
    ) {
        Row(
            Modifier.padding(Layout.BadgePadding),
            horizontalArrangement = Arrangement.spacedBy(Spacing.TextGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(painterResource(icon), if (showText) null else text, Modifier.size(Dimensions.CompactIcon))
            if (showText) Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
internal fun ModelModalities(
    input: List<String>?,
    output: List<String>?,
    modifier: Modifier = Modifier,
    showText: Boolean = false,
    plainIcons: Boolean = false,
    centered: Boolean = false,
    previous: ModelSummary? = null,
    update: CatalogUpdate? = null,
) {
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap, if (centered) Alignment.CenterHorizontally else Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        update.CrossfadeField(previous?.inputModalities != input) { old ->
            ModalityBadges(stringResource(R.string.model_list_input_label), if (old) previous?.inputModalities else input,
                showText, plainIcons, Modifier.testTag("input-modalities"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(R.drawable.ic_arrow_forward), null,
                Modifier.size(Dimensions.SmallIcon).testTag("modalities-direction"), tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            update.CrossfadeField(previous?.outputModalities != output, Modifier.weight(1f, fill = false)) { old ->
                ModalityBadges(stringResource(R.string.model_list_output_label), if (old) previous?.outputModalities else output,
                    showText, plainIcons, Modifier.testTag("output-modalities"))
            }
        }
    }
}

@Composable
private fun ModalityBadges(label: String, modalities: List<String>?, showText: Boolean, plainIcons: Boolean, modifier: Modifier) {
    FlowRow(
        modifier.semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(if (plainIcons) Spacing.ComponentGap else Spacing.TextGap),
        verticalArrangement = Arrangement.spacedBy(Spacing.TextGap),
    ) {
        val values = when {
            modalities == null -> listOf(null to stringResource(R.string.no_data))
            modalities.isEmpty() -> listOf(null to stringResource(R.string.model_list_no_modalities))
            else -> modalities.map { it to formatModality(it) }
        }
        values.forEach { (modality, text) ->
            if (plainIcons) {
                Icon(painterResource(modalityIcon(modality)), text, Modifier.size(Dimensions.CompactIcon),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            } else ModelInfoBadge(text, icon = modalityIcon(modality), showText = showText)
        }
    }
}

/** 只接收规范模型字段；参数卡使用同一缩写与精确读屏值，完整参数另在概览的技术参数分区展示。 */
@Composable
internal fun ModelCoreMetrics(
    releaseDate: String?,
    contextLimitTokens: Long?,
    outputLimitTokens: Long?,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
    showReleaseDate: Boolean = true,
    previous: ModelSummary? = null,
    update: CatalogUpdate? = null,
) {
    val noData = stringResource(R.string.no_data)
    val metrics = listOfNotNull(
        if (showReleaseDate) CoreMetric(R.drawable.ic_calendar, stringResource(R.string.model_list_release_date_label),
            releaseDate ?: noData, releaseDate ?: noData, "release-date") else null,
        CoreMetric(R.drawable.ic_context_window, stringResource(R.string.model_list_context_label),
            contextLimitTokens?.let(::formatCompactTokenCount) ?: noData,
            contextLimitTokens?.let { "${formatTokenCount(it)} ${stringResource(R.string.model_list_token_unit)}" } ?: noData,
            "context-limit", contextLimitTokens != null),
        CoreMetric(R.drawable.ic_output_limit, stringResource(R.string.model_list_output_limit_label),
            outputLimitTokens?.let(::formatCompactTokenCount) ?: noData,
            outputLimitTokens?.let { "${formatTokenCount(it)} ${stringResource(R.string.model_list_token_unit)}" } ?: noData,
            "output-limit", outputLimitTokens != null),
    )
    if (prominent) {
        val minimumWidth = 88.dp * LocalDensity.current.fontScale
        val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        BoxWithConstraints(modifier) {
            val columns = (maxWidth / minimumWidth).toInt().coerceIn(1, metrics.size)
            FlowRow(
                Modifier.fillMaxWidth(), maxItemsInEachRow = columns,
                verticalArrangement = Arrangement.spacedBy(Spacing.SectionGap),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                metrics.forEachIndexed { index, metric ->
                    val hasDivider = index % columns != 0
                    val description = stringResource(R.string.label_value, metric.label, metric.exactValue)
                    Row(
                        Modifier.weight(1f).testTag(metric.tag)
                            .clearAndSetSemantics { contentDescription = description }
                            .drawBehind {
                                if (hasDivider) {
                                    val x = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width
                                    drawLine(dividerColor, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                                }
                            }
                            .padding(start = if (hasDivider) 8.dp else 0.dp, end = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(metric.icon), null, Modifier.size(Dimensions.CompactIcon), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.TextGap)) {
                            Text(metric.compactValue, style = if (index == 0) MaterialTheme.typography.labelMedium
                                else MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(if (index == 0) metric.label else stringResource(R.string.detail_metric_tokens, metric.label),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    } else {
        FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap), verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
            metrics.forEach { metric ->
                val prior = if (update == null) metric.compactValue else when (metric.tag) {
                    "release-date" -> previous?.releaseDate
                    "context-limit" -> previous?.contextLimitTokens?.let(::formatCompactTokenCount)
                    else -> previous?.outputLimitTokens?.let(::formatCompactTokenCount)
                } ?: noData
                CompactMetric(metric, prior, update)
            }
        }
    }
}

private data class CoreMetric(
    @DrawableRes val icon: Int,
    val label: String,
    val compactValue: String,
    val exactValue: String,
    val tag: String,
    val hasTokens: Boolean = false,
)

@Composable
private fun CompactMetric(metric: CoreMetric, prior: String, update: CatalogUpdate?) {
    val description = stringResource(R.string.label_value, metric.label, metric.exactValue)
    Row(
        Modifier.testTag(metric.tag).then(
            if (metric.hasTokens) Modifier.clearAndSetSemantics { contentDescription = description }
            else Modifier.semantics(mergeDescendants = true) {},
        ),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(metric.icon), metric.label, Modifier.size(Dimensions.CompactIcon), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        update.CrossfadeField(prior != metric.compactValue, Modifier.weight(1f, fill = false)) { old ->
            Text(if (old) prior else metric.compactValue, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
