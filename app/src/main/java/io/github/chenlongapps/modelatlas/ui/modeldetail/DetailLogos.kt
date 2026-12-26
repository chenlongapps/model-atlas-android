package io.github.chenlongapps.modelatlas.ui.modeldetail

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.components.BrandLogo
import io.github.chenlongapps.modelatlas.ui.components.LocalLogoCatalog
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions

internal val BenchmarkLogoSize = 40.dp

@Composable
internal fun BenchmarkLogo(benchmarkId: String?, modifier: Modifier = Modifier, catalog: Boolean = false) {
    val asset = LocalLogoCatalog.current?.benchmarks?.get(benchmarkId)
    val tag = if (catalog) "benchmark-catalog-logo" else "benchmark-logo"
    BrandLogo(
        asset, R.drawable.ic_benchmark_logo_fallback,
        Modifier.testTag("$tag-image:${benchmarkId.orEmpty()}"),
        modifier.testTag("$tag:${benchmarkId.orEmpty()}"),
        if (catalog) Dimensions.BrandLogo else BenchmarkLogoSize,
    )
}

@Composable
internal fun ProviderLogo(providerId: String, modifier: Modifier = Modifier) {
    val asset = LocalLogoCatalog.current?.providers?.get(providerId)
    BrandLogo(
        asset, R.drawable.ic_provider_logo_fallback,
        Modifier.testTag(if (asset == null) "provider-logo-fallback" else "provider-logo"),
        modifier.testTag("provider-logo:$providerId"), 40.dp,
    )
}
