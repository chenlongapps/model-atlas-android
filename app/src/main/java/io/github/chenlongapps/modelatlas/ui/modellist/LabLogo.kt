package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import io.github.chenlongapps.modelatlas.ui.components.BrandLogo
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions

/** 列表与详情共用的 LAB Logo，放大时保持相同图形比例和圆角比例。 */
@Composable
internal fun LabLogo(
    lab: String?,
    modifier: Modifier = Modifier,
    size: Dp = Dimensions.BrandLogo,
    modelId: String? = null,
) {
    val hasLabLogo = labLogoResOrNull(lab, modelId) != null
    BrandLogo(
        resourceId = labLogoRes(lab, modelId),
        imageModifier = Modifier
            .fillMaxSize(44f / 56f)
            .testTag(if (hasLabLogo) LabLogoTag else LabLogoFallbackTag),
        modifier = modifier,
        width = size,
        height = size,
    )
}

internal const val LabLogoTag: String = "lab-logo"
internal const val LabLogoFallbackTag: String = "lab-logo-fallback"
