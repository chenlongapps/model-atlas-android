package io.github.chenlongapps.modelatlas.ui.modeldetail

import androidx.annotation.DrawableRes
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.components.atlasBenchmarks

@DrawableRes
internal fun benchmarkLogoResource(benchmarkId: String?): Int =
    atlasBenchmarks[benchmarkId] ?: R.drawable.ic_benchmark_logo_fallback
