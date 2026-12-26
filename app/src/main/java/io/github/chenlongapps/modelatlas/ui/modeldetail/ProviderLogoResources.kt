package io.github.chenlongapps.modelatlas.ui.modeldetail

import androidx.annotation.DrawableRes
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.components.atlasProviders

@DrawableRes
internal fun providerLogoResOrNull(providerId: String?): Int? = atlasProviders[providerId]

@DrawableRes
internal fun providerLogoRes(providerId: String?): Int =
    providerLogoResOrNull(providerId) ?: R.drawable.ic_provider_logo_fallback
