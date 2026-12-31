package io.github.chenlongapps.modelatlas.ui.modeldetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.data.model.ModelDetailOffering
import io.github.chenlongapps.modelatlas.ui.model.ModelMetricGrid
import io.github.chenlongapps.modelatlas.ui.modellist.formatTokenCount
import io.github.chenlongapps.modelatlas.ui.modellist.formatUsdPerMillionTokens
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

/** 单个显式关联服务；紧凑排版不改变服务限制、基础报价或精度。 */
@Composable
internal fun ModelServiceCard(
    offering: ModelDetailOffering,
    providerId: String,
    providerName: String,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxWidth().padding(horizontal = Spacing.PageGutter),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(Spacing.CardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
                verticalAlignment = Alignment.CenterVertically) {
                ProviderLogo(providerId)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(providerName, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    val serviceIdLabel = stringResource(R.string.detail_offering_id)
                    val description = stringResource(R.string.label_value, serviceIdLabel, offering.id)
                    Text(offering.id, Modifier.semantics { contentDescription = description },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            ServiceMetrics(offering)
        }
    }
}

private data class ServiceMetric(val label: String, val value: String, val isPrice: Boolean)

/** 四列放不下完整标签或原值时统一退到两列／单列，数值不缩写或截断。 */
@Composable
private fun ServiceMetrics(offering: ModelDetailOffering) {
    val noData = stringResource(R.string.no_data)
    val metrics = listOf(
        ServiceMetric(stringResource(R.string.detail_offering_context),
            offering.metadata.contextLimitTokens?.let(::formatTokenCount) ?: noData,
            isPrice = false),
        ServiceMetric(stringResource(R.string.detail_offering_output),
            offering.metadata.outputLimitTokens?.let(::formatTokenCount) ?: noData,
            isPrice = false),
        ServiceMetric(stringResource(R.string.model_list_input_label),
            offering.price?.input?.let(::formatUsdPerMillionTokens) ?: noData, isPrice = true),
        ServiceMetric(stringResource(R.string.model_list_output_label),
            offering.price?.output?.let(::formatUsdPerMillionTokens) ?: noData, isPrice = true),
    )
    val labelStyle = MaterialTheme.typography.labelSmall
    val valueStyle = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    ModelMetricGrid(Modifier.testTag("detail-service-metrics"), gap = Spacing.RelatedGroupGap) {
        metrics.forEach { metric ->
            Column(Modifier.semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(metric.label, style = labelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(metric.value, style = valueStyle, color = when {
                    metric.value == noData -> MaterialTheme.colorScheme.onSurfaceVariant
                    metric.isPrice -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface
                })
            }
        }
    }
}
