package io.github.chenlongapps.modelatlas.ui.theme

import androidx.compose.foundation.layout.PaddingValues

/** 静态内容留白。系统安全区、IME 和悬浮栏实测高度由调用方处理。 */
internal object Layout {
    val CatalogCardPadding = PaddingValues(
        horizontal = Spacing.CardPadding,
        vertical = Spacing.CompactCardPadding,
    )
    val BadgePadding = PaddingValues(
        horizontal = Spacing.Small,
        vertical = Spacing.ExtraSmall,
    )
    val SubpageHeaderPadding = PaddingValues(
        horizontal = Spacing.Small,
        vertical = Spacing.Medium,
    )
    val SubpageContentPadding = PaddingValues(
        start = Spacing.PageGutter,
        end = Spacing.PageGutter,
        bottom = Spacing.SubpageBottom,
    )
}
