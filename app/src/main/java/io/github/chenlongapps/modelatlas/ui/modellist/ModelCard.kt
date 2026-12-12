package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.runtime.key
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.data.model.ModelPriceSummary
import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.ui.model.ModelCoreMetrics
import io.github.chenlongapps.modelatlas.ui.model.ModelIdentity
import io.github.chenlongapps.modelatlas.ui.model.ModelModalities
import io.github.chenlongapps.modelatlas.ui.model.modelCardContainerModifier
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Layout
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun ModelCard(
    model: ModelSummary,
    modifier: Modifier = Modifier,
    onOpenDetail: (() -> Unit)? = null,
    isFavorite: Boolean = false,
    showCatalogExtras: Boolean = true,
    reveal: CatalogCardReveal? = null,
    update: CatalogUpdate? = null,
    animateFavorite: Boolean = false,
    contentModifier: Modifier = Modifier,
) {
    CatalogCardSurface(
        modifier = modifier.fillMaxWidth().then(modelCardContainerModifier(model.id)).testTag("model:${model.id}").then(
            if (onOpenDetail != null) Modifier.clickable(
                interactionSource = null,
                indication = null,
                onClickLabel = stringResource(R.string.detail_open), role = Role.Button, onClick = onOpenDetail,
            ) else Modifier,
        ),
    ) {
        val content = @Composable {
            ModelCardContent(model, isFavorite, showCatalogExtras, reveal, update, animateFavorite, contentModifier)
        }
        if (reveal == null) content() else reveal.Content(content)
    }
}

@Composable
internal fun CatalogCardSurface(modifier: Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) { content() }
}

@Composable
private fun ModelCardContent(
    model: ModelSummary,
    isFavorite: Boolean,
    showCatalogExtras: Boolean,
    reveal: CatalogCardReveal?,
    update: CatalogUpdate?,
    animateFavorite: Boolean,
    contentModifier: Modifier,
) {
    val old = update?.previous(model.id) ?: model
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = contentModifier.padding(Layout.CatalogCardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.CardSectionGap),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().then(reveal?.identity ?: Modifier),
            horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
            verticalAlignment = Alignment.Top,
        ) {
            ModelIdentity(model.name, model.lab, model.openWeights, model.license,
                modifier = Modifier.weight(1f), modelId = model.id, showClosedWeights = false,
                update = update)
            val marker = @Composable {
                Icon(painterResource(R.drawable.ic_favorite_filled), contentDescription = stringResource(R.string.favorite_saved),
                    modifier = Modifier.size(Dimensions.SmallIcon).testTag("model-favorite:${model.id}"), tint = colors.primary)
            }
            if (animateFavorite) {
                AnimatedVisibility(
                    visible = isFavorite,
                    enter = fadeIn(tween(CatalogMotion.FadeIn)) + scaleIn(CatalogMotion.favorite, initialScale = .85f),
                    exit = fadeOut(tween(CatalogMotion.Fast)) + scaleOut(tween(CatalogMotion.Fast), targetScale = .9f),
                ) { marker() }
            } else if (isFavorite) marker()
        }
        val details = @Composable {
            ModelCoreMetrics(model.releaseDate, model.contextLimitTokens, model.outputLimitTokens,
                showReleaseDate = showCatalogExtras, previous = old, update = update)
            ModelModalities(model.inputModalities, model.outputModalities, previous = old, update = update)
            if (showCatalogExtras) {
                HorizontalDivider(
                    modifier = Modifier.testTag("model-price-divider"),
                    color = colors.outlineVariant.copy(alpha = 0.5f),
                )
                PriceSection(model.price, old.price, update)
            }
        }
        if (reveal == null) details() else Column(
            modifier = reveal.details,
            verticalArrangement = Arrangement.spacedBy(Spacing.CardSectionGap),
        ) { details() }
    }
}

// 供应商和阶梯报价不在卡片上展示，不应触发报价淡化。
internal fun ModelPriceSummary?.sameDisplayedPrices(other: ModelPriceSummary?): Boolean =
    this === other || (this?.input == other?.input && this?.output == other?.output &&
        this?.cacheRead == other?.cacheRead && this?.cacheWrite == other?.cacheWrite &&
        this?.inputAudio == other?.inputAudio && this?.outputAudio == other?.outputAudio &&
        this?.reasoning == other?.reasoning)

private data class PriceMetric(@StringRes val label: Int, val amount: Double?, val tag: String)

private fun priceMetrics(price: ModelPriceSummary?) = if (price == null) emptyList() else listOfNotNull(
        PriceMetric(R.string.model_list_input_label, price.input, "price-input"),
        PriceMetric(R.string.model_list_output_label, price.output, "price-output"),
        price.cacheRead?.let { PriceMetric(R.string.model_list_price_cache_read_label, it, "price-cache-read") },
        price.cacheWrite?.let { PriceMetric(R.string.model_list_price_cache_write, it, "price-cache-write") },
        price.reasoning?.let { PriceMetric(R.string.model_list_price_reasoning, it, "price-reasoning") },
        price.inputAudio?.let { PriceMetric(R.string.model_list_price_input_audio, it, "price-input-audio") },
        price.outputAudio?.let { PriceMetric(R.string.model_list_price_output_audio, it, "price-output-audio") },
    )

@Composable
private fun PriceSection(price: ModelPriceSummary?, previous: ModelPriceSummary?, update: CatalogUpdate?) {
    val metrics = priceMetrics(price)
    val prior = if (update != null && !previous.sameDisplayedPrices(price))
        priceMetrics(previous).associateBy { it.tag } else null
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    if (metrics.none { it.amount != null }) {
        Text(
            text = stringResource(R.string.model_list_price_missing),
            style = typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        return
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth().testTag("model-price-section"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
        verticalArrangement = Arrangement.spacedBy(Spacing.TextGap),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        metrics.forEach { metric ->
            key(metric.tag) {
                FlowRow(
                    modifier = Modifier.testTag(metric.tag),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.TextGap),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(metric.label), style = typography.bodySmall, color = colors.onSurfaceVariant)
                    val old = prior?.get(metric.tag)
                    update.CrossfadeField(prior != null && old?.amount != metric.amount) { previousValue ->
                        val amount = if (previousValue) old?.amount else metric.amount
                        if (amount == null) {
                            Text(stringResource(R.string.no_data), style = typography.bodySmall, color = colors.onSurfaceVariant)
                        } else {
                            Text(
                                text = formatUsdPerMillionTokens(amount, minimumFractionDigits = 0),
                                style = typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 只增加千位分隔，不缩写、不改变 Long 精度，也不受设备数字分组规则影响。 */
internal fun formatTokenCount(value: Long): String = NumberFormat.getIntegerInstance(Locale.US).format(value)

/** 列表限制采用十进制 K／M，最多一位小数；不影响原始数据与计价档位门槛。 */
internal fun formatCompactTokenCount(value: Long): String {
    if (value in -999L..999L) return value.toString()
    val count = BigDecimal.valueOf(value)
    val thousands = count.movePointLeft(3).setScale(1, RoundingMode.HALF_UP)
    val useMillions = thousands.abs() >= BigDecimal(1000)
    val scaled = if (useMillions) count.movePointLeft(6).setScale(1, RoundingMode.HALF_UP) else thousands
    return scaled.stripTrailingZeros().toPlainString() + if (useMillions) "M" else "K"
}

/** 只附带最多 16 个字符的原始许可短名；长名称不截断、不推测简称，原文留在模型数据中。 */
internal fun shortLicenseLabel(license: String?): String? =
    license?.trim()?.takeIf { it.isNotEmpty() && it.length <= 16 }

/** 保留有效小数，仅按页面要求补齐最少位数。 */
internal fun formatUsdPerMillionTokens(value: Double, minimumFractionDigits: Int = 2): String =
    "$" + formatUsdAmount(value, minimumFractionDigits)

internal fun formatUsdAmount(value: Double, minimumFractionDigits: Int): String {
    val amount = BigDecimal.valueOf(value).stripTrailingZeros()
    return amount.setScale(maxOf(amount.scale(), minimumFractionDigits)).toPlainString()
}

@Composable
internal fun formatModality(modality: String): String = when (modality) {
    "text" -> stringResource(R.string.modality_text)
    "image" -> stringResource(R.string.modality_image)
    "audio" -> stringResource(R.string.modality_audio)
    "video" -> stringResource(R.string.modality_video)
    "pdf" -> "PDF"
    else -> modality
}

@DrawableRes
internal fun modalityIcon(modality: String?): Int = when (modality) {
    "image" -> R.drawable.ic_image
    "audio" -> R.drawable.ic_audio
    "video" -> R.drawable.ic_video
    "text" -> R.drawable.ic_text
    "pdf" -> R.drawable.ic_document
    else -> R.drawable.ic_modality
}
