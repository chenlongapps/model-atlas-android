package io.github.chenlongapps.modelatlas.ui.theme

import androidx.compose.ui.unit.dp

/** 4 dp 基础网格，8 dp 主网格。布局优先使用与内容关系对应的令牌。 */
internal object Spacing {
    val ExtraSmall = 4.dp
    val Small = 8.dp
    val Medium = 12.dp
    val Large = 16.dp
    val ExtraLarge = 20.dp
    val DoubleExtraLarge = 24.dp
    val TripleExtraLarge = 32.dp
    val QuadrupleExtraLarge = 48.dp

    val PageGutter = Large
    val PageTop = DoubleExtraLarge
    val PageBottom = Large
    val PageHeadingInset = ExtraSmall
    val SubpageBottom = DoubleExtraLarge
    val FloatingBarClearance = TripleExtraLarge

    val CardPadding = Large
    val CompactCardPadding = Medium
    val RoomyCardPadding = ExtraLarge
    val CardGap = Medium
    val CardSectionGap = Small
    val SectionGap = Large

    val TextGap = ExtraSmall
    val ComponentGap = Small
    val RelatedGroupGap = Medium
    val SheetGutter = ExtraLarge
}
