package io.github.chenlongapps.modelatlas.ui.model

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.chenlongapps.modelatlas.R

@Composable
internal fun localizedAtlasDescription(original: String?, simplifiedChinese: String?): String? =
    atlasDescription(original, simplifiedChinese, stringResource(R.string.atlas_content_language))

internal fun atlasDescription(original: String?, simplifiedChinese: String?, languageTag: String): String? {
    val source = original?.takeIf(String::isNotBlank)
    val chinese = simplifiedChinese?.takeIf(String::isNotBlank)
    return if (languageTag == "zh-Hans") chinese ?: source else source ?: chinese
}
