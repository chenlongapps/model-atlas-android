package io.github.chenlongapps.modelatlas.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.tools.ApiPriceRow
import io.github.chenlongapps.modelatlas.ui.modellist.formatUsdAmount
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

internal fun formatAssistantPrice(value: Double?): String =
    value?.takeIf(Double::isFinite)?.let { formatUsdAmount(it, minimumFractionDigits = 0) } ?: NoAssistantData

private data class PriceAmounts(val input: String, val output: String)
private data class PriceWidths(val identity: Dp, val input: Dp, val output: Dp)

@Composable
internal fun AssistantPriceComparison(rows: List<ApiPriceRow>, interactive: Boolean) {
    val amounts = remember(rows) {
        rows.map { PriceAmounts(formatAssistantPrice(it.basePrice?.input), formatAssistantPrice(it.basePrice?.output)) }
    }
    val modelLabel = stringResource(R.string.chat_data_model)
    val inputLabel = stringResource(R.string.chat_data_input)
    val outputLabel = stringResource(R.string.chat_data_output)
    val alignEnd = assistantDataEndAlignment()
    val typography = MaterialTheme.typography
    val amountStyle = typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
    val measurer = rememberTextMeasurer()

    AssistantDataPanel(R.string.chat_data_base_prices) {
        AssistantDataCaption(stringResource(R.string.chat_data_price_unit))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val widths = remember(constraints.maxWidth, density, measurer, typography, rows, amounts, modelLabel, inputLabel, outputLabel) {
                with(density) {
                    val available = constraints.maxWidth - Dimensions.Icon.roundToPx() - 2 * Spacing.ComponentGap.roundToPx()
                    val identityMin = maxOf(
                        measurer.assistantDataTextWidth(modelLabel, typography.labelMedium),
                        (rows.maxOfOrNull { row ->
                            maxOf(measurer.assistantDataTextWidth(row.modelName, typography.titleSmall),
                                measurer.assistantDataTextWidth(row.providerName, typography.bodySmall))
                        } ?: 0) + AssistantDataIdentitySpace.roundToPx(),
                    )
                    val inputMin = maxOf(measurer.assistantDataTextWidth(inputLabel, typography.labelMedium),
                        amounts.maxOfOrNull { measurer.assistantDataTextWidth(it.input, amountStyle) } ?: 0)
                    val outputMin = maxOf(measurer.assistantDataTextWidth(outputLabel, typography.labelMedium),
                        amounts.maxOfOrNull { measurer.assistantDataTextWidth(it.output, amountStyle) } ?: 0)
                    if (available < identityMin + inputMin + outputMin) null else {
                        val identity = (available / 2).coerceIn(identityMin, available - inputMin - outputMin)
                        val remainder = available - identity
                        val input = (remainder / 2).coerceIn(inputMin, remainder - outputMin)
                        PriceWidths(identity.toDp(), input.toDp(), (remainder - input).toDp())
                    }
                }
            }
            Column {
                if (widths != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(end = Dimensions.Icon),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
                    ) {
                        PriceHeader(modelLabel, Modifier.width(widths.identity), TextAlign.Start)
                        PriceHeader(inputLabel, Modifier.width(widths.input), alignEnd)
                        PriceHeader(outputLabel, Modifier.width(widths.output), alignEnd)
                    }
                }
                rows.forEachIndexed { index, row ->
                    // 快照中的位置唯一，服务 ID 可被多个服务商复用。
                    key(index) {
                        if (index > 0 || widths != null) AssistantDataDivider()
                        AssistantDataRow(
                            modifier = Modifier.testTag("assistant-price-row:$index"),
                            interactive = interactive,
                            expandLabel = R.string.chat_data_expand_service,
                            collapseLabel = R.string.chat_data_collapse_service,
                            details = {
                                AssistantDataCaption(stringResource(R.string.chat_data_service_id, row.offeringId))
                            },
                        ) {
                            if (widths != null) {
                                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                                    AssistantDataIdentity(
                                        row.modelId, row.modelName, Modifier.width(widths.identity), provider = row.providerName,
                                    )
                                    PriceAmount(inputLabel, amounts[index].input, Modifier.width(widths.input), alignEnd)
                                    PriceAmount(outputLabel, amounts[index].output, Modifier.width(widths.output), alignEnd)
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                                    AssistantDataIdentity(row.modelId, row.modelName, provider = row.providerName)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                                        LabeledPrice(inputLabel, amounts[index].input, Modifier.weight(1f), alignEnd)
                                        LabeledPrice(outputLabel, amounts[index].output, Modifier.weight(1f), alignEnd)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PriceHeader(label: String, modifier: Modifier, alignment: TextAlign) {
    Text(label, modifier, textAlign = alignment,
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun LabeledPrice(label: String, value: String, modifier: Modifier, alignment: TextAlign) {
    Column(modifier) {
        PriceHeader(label, Modifier.fillMaxWidth().clearAndSetSemantics {}, alignment)
        PriceAmount(label, value, Modifier.fillMaxWidth(), alignment)
    }
}

@Composable
private fun PriceAmount(label: String, value: String, modifier: Modifier, alignment: TextAlign) {
    val spokenValue = if (value == NoAssistantData) stringResource(R.string.chat_data_missing) else value
    val description = stringResource(R.string.chat_data_price_description, label, spokenValue)
    Text(
        value,
        modifier.clearAndSetSemantics { text = AnnotatedString(description) },
        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        textAlign = alignment,
    )
}
