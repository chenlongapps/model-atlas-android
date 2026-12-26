package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.annotation.DrawableRes
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.components.atlasLabs
import io.github.chenlongapps.modelatlas.ui.components.atlasModels

@DrawableRes
internal fun labLogoResOrNull(lab: String?, modelId: String? = null): Int? =
    atlasModels[modelId] ?: atlasLabs[lab]

@DrawableRes
internal fun labLogoRes(lab: String?, modelId: String? = null): Int =
    labLogoResOrNull(lab, modelId) ?: R.drawable.ic_lab_logo_fallback
