package io.github.chenlongapps.modelatlas.ui.model

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

/** 每项按整行上限测量一次，用实际宽度选列。短报价也沿用四列的起点，方便跨卡比较。 */
@Composable
internal fun ModelMetricGrid(
    modifier: Modifier = Modifier,
    gap: Dp = Spacing.ComponentGap,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val cells = measurables.map { it.measure(loose) }
        val spacing = gap.roundToPx()
        val widest = cells.maxOf { it.width }
        fun fits(n: Int) = widest * n + spacing * (n - 1) <= width
        val columns = when {
            fits(4) -> 4
            cells.size != 4 && fits(3) -> 3
            fits(2) -> 2
            else -> 1
        }
        val stride = (width + spacing) / columns
        val rowGap = Spacing.RelatedGroupGap.roundToPx()
        var top = 0
        var bottom = 0
        var column = 0
        val positions = cells.mapIndexed { index, cell ->
            // 末行只有一项时从前一行移下一项，保留各列起点，如四列五项排成 3 + 2。
            val balanceLastRow = columns > 2 && column == columns - 1 && cells.size - index == 2
            if (column == columns || balanceLastRow) {
                column = 0
                top = bottom + rowGap
            }
            bottom = maxOf(bottom, top + cell.height)
            IntOffset(column++ * stride, top)
        }
        layout(width, constraints.constrainHeight(bottom)) {
            cells.forEachIndexed { index, cell ->
                cell.placeRelative(positions[index])
            }
        }
    }
}
