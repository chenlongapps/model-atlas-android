package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.components.BrandLogo
import io.github.chenlongapps.modelatlas.ui.components.LocalLogoCatalog
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions

@Composable
internal fun ModelLogo(modelId: String?, modifier: Modifier = Modifier, size: Dp = Dimensions.BrandLogo) {
    val asset = LocalLogoCatalog.current?.model(modelId)
    BrandLogo(asset, R.drawable.ic_lab_logo_fallback,
        Modifier.testTag(if (asset == null) ModelLogoFallbackTag else ModelLogoTag), modifier, size)
}

internal const val ModelLogoTag = "model-logo"
internal const val ModelLogoFallbackTag = "model-logo-fallback"
