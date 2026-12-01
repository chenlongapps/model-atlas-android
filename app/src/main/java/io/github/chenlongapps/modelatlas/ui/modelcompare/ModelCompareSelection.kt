package io.github.chenlongapps.modelatlas.ui.modelcompare

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.components.rememberDelayedLoading
import io.github.chenlongapps.modelatlas.ui.modellist.LabLogo
import io.github.chenlongapps.modelatlas.ui.modellist.labDisplayName

private val SlotGap = 12.dp
private val StackedGap = 8.dp
private val SlotPadding = 8.dp
private val ContentGap = 4.dp
private val ArrowSize = 20.dp
private val ExpandedLogo = 40.dp
private val CompactLogo = 32.dp
private const val NameMaxLines = 2
private const val CompactStart = 0.5f
private const val LabFadeEnd = 0.25f
private const val NameFadeRange = 0.1f

internal data class CompareSelectionSlot(
    val state: CompareModelState,
    val name: String?,
    val title: String,
    val lab: String?,
    val labName: String,
)

@Composable
internal fun compareSelectionSlots(state: ModelCompareUiState): List<CompareSelectionSlot> =
    listOf(state.first, state.second).mapIndexed { index, slot ->
        val summary = slot.modelId?.let { id -> state.models.firstOrNull { it.id == id } }
        val name = slot.detail?.name ?: summary?.name
            ?: slot.modelId?.let { stringResource(R.string.compare_unknown_model, index + 1) }
        val lab = slot.detail?.lab ?: summary?.lab
        CompareSelectionSlot(slot, name, name ?: stringResource(R.string.compare_select, index + 1),
            lab, lab?.let(::labDisplayName) ?: stringResource(R.string.no_data))
    }

internal data class CompareSelectionLayout(
    val stacked: Boolean,
    val expandedTextWidth: Int,
    val compactTextWidth: Int,
    val nameHeight: Int,
    val labHeight: Int,
    val expandedNameEllipsized: List<Boolean>,
    val compactNameEllipsized: List<Boolean>,
    val slotExpandedHeight: Int,
    val slotCompactHeight: Int,
    val compactHeight: Int,
)

@Composable
private fun compareNameStyle(compact: Boolean): TextStyle = MaterialTheme.typography.titleMedium.copy(
    textAlign = when {
        !compact -> TextAlign.Center
        LocalLayoutDirection.current == LayoutDirection.Rtl -> TextAlign.Right
        else -> TextAlign.Left
    },
)

@Composable
internal fun compareSelectionLayout(slots: List<CompareSelectionSlot>, width: Dp): CompareSelectionLayout {
    val density = LocalDensity.current
    val stacked = width < 280.dp * density.fontScale
    val measurer = rememberTextMeasurer()
    val expandedStyle = compareNameStyle(compact = false)
    val compactStyle = compareNameStyle(compact = true)
    val labStyle = MaterialTheme.typography.bodySmall.copy(textAlign = TextAlign.Center)
    val emptyTitle = stringResource(R.string.compare_select, 1)
    val emptyLab = stringResource(R.string.no_data)
    return with(density) {
        val slotWidth = if (stacked) width.roundToPx() else (width.roundToPx() - SlotGap.roundToPx()) / 2
        val padding = SlotPadding.roundToPx()
        val gap = ContentGap.roundToPx()
        // 两侧使用同一个文本宽度，避免等权列相差 1 px 时预测结果与渲染不一致。
        val expandedTextWidth = (slotWidth - 2 * padding).coerceAtLeast(1)
        val compactTextWidth = (expandedTextWidth - CompactLogo.roundToPx() - ArrowSize.roundToPx() - 2 * gap)
            .coerceAtLeast(1)
        fun measureNames(style: TextStyle, textWidth: Int) = slots.map {
            measurer.measure(it.title, style, overflow = TextOverflow.Ellipsis, maxLines = NameMaxLines,
                constraints = Constraints.fixedWidth(textWidth))
        }
        val expandedNames = measureNames(expandedStyle, expandedTextWidth)
        val compactNames = measureNames(compactStyle, compactTextWidth)
        // 保留空槽的单行字体回退基准，补选短名称时卡片位置保持稳定。
        val expandedConstraints = Constraints.fixedWidth(expandedTextWidth)
        val emptyNameHeight = measurer.measure(emptyTitle, expandedStyle, overflow = TextOverflow.Ellipsis,
            maxLines = 1, constraints = expandedConstraints).size.height
        val nameHeight = maxOf(emptyNameHeight, expandedNames.maxOf { it.size.height })
        val labHeight = (slots.map { it.labName } + emptyLab).maxOf {
            measurer.measure(it, labStyle, constraints = expandedConstraints).size.height
        }
        val slotExpandedHeight = 2 * padding + ExpandedLogo.roundToPx() + 2 * gap + nameHeight + labHeight
        val slotCompactHeight = maxOf(48.dp.roundToPx(),
            2 * padding + maxOf(CompactLogo.roundToPx(), ArrowSize.roundToPx(), compactNames.maxOf { it.size.height }))
        CompareSelectionLayout(
            stacked, expandedTextWidth, compactTextWidth, nameHeight, labHeight,
            expandedNames.map(TextLayoutResult::hasVisualOverflow), compactNames.map(TextLayoutResult::hasVisualOverflow),
            slotExpandedHeight, slotCompactHeight,
            if (stacked) slots.size * slotCompactHeight + StackedGap.roundToPx() else slotCompactHeight,
        )
    }
}

@Composable
internal fun CompareSelection(
    slots: List<CompareSelectionSlot>,
    sizes: CompareSelectionLayout,
    fraction: () -> Float,
    isScrolling: Boolean,
    onChoose: (Int) -> Unit,
    onRetry: (Int) -> Unit,
    isVisible: Boolean = true,
) {
    val restingNameAlpha by animateFloatAsState(
        targetValue = if (isScrolling) 0f else 1f,
        animationSpec = tween(120),
        label = "compareNameRestingAlpha",
    )
    val showStatus = slots.map { slot ->
        val status = slot.state.status
        val showLoading = rememberDelayedLoading(isVisible && slot.state.modelId != null && status == CompareReadStatus.LOADING)
        slot.state.modelId != null && when (status) {
            CompareReadStatus.LOADING -> showLoading
            CompareReadStatus.CONTENT -> false
            else -> true
        }
    }
    Column {
        CompareSelectionGroup(sizes.stacked) { index, modifier ->
            CompareSlot(slots[index], index, sizes, fraction, { restingNameAlpha },
                onChoose = { onChoose(index) }, isVisible = isVisible, modifier = modifier)
        }
        // 反馈放在整组选模槽位下方，避免加载和重试入口把另一侧（尤其是纵排时）挤走。
        if (showStatus.any { it }) {
            CompareSelectionGroup(sizes.stacked) { index, modifier ->
                Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
                    val slot = slots[index]
                    if (showStatus[index]) {
                        CompareSlotStatus(slot.state.status, slotIndex = index.takeIf { sizes.stacked }) { onRetry(index) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompareSlot(
    slot: CompareSelectionSlot,
    index: Int,
    sizes: CompareSelectionLayout,
    fraction: () -> Float,
    restingNameAlpha: () -> Float,
    onChoose: () -> Unit,
    isVisible: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val selected = slot.state.modelId != null
    val action = stringResource(if (selected) R.string.compare_replace_action else R.string.compare_choose_action)
    // 只在切换文本排版时重组；连续滚动仍只驱动测量和放置。
    val compact by remember(selected, fraction) { derivedStateOf { selected && fraction() >= CompactStart } }
    val ellipsized = if (compact) sizes.compactNameEllipsized[index] else sizes.expandedNameEllipsized[index]
    val showFullName = selected && ellipsized
    var fullNameOpen by remember(slot.state.modelId, slot.title, isVisible) { mutableStateOf(false) }
    Layout(
        modifier = modifier.testTag("compare-slot-$index").clip(MaterialTheme.shapes.medium)
            .background(colors.surfaceContainerLow)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = action,
                onClick = onChoose,
                onLongClickLabel = if (showFullName) stringResource(R.string.compare_show_full_name) else null,
                onLongClick = if (showFullName) ({ fullNameOpen = true }) else null,
            ),
        content = {
            Box(Modifier.testTag(if (selected) "compare-logo-$index" else "compare-add-$index"),
                contentAlignment = Alignment.Center) {
                if (selected) {
                    LabLogo(slot.lab)
                } else {
                    Box(
                        Modifier.fillMaxSize().clip(RoundedCornerShape(25))
                            .background(colors.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_add), null, tint = colors.primary)
                    }
                }
            }
            Text(slot.title, Modifier.testTag("compare-name-$index"), style = compareNameStyle(compact),
                color = colors.onSurface, maxLines = NameMaxLines, overflow = TextOverflow.Ellipsis)
            Icon(painterResource(R.drawable.ic_expand_more), null,
                Modifier.testTag("compare-expand-$index").size(ArrowSize), tint = colors.onSurfaceVariant)
            if (selected) {
                Text(slot.labName, Modifier.testTag("compare-lab-$index"),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        },
    ) { children, constraints ->
        // 只在测量与绘制阶段读滚动进度；同一个名称、Logo 和点击节点从展开移动到吸顶。
        val progress = if (selected) fraction() else 0f
        val width = constraints.maxWidth
        val padding = SlotPadding.roundToPx()
        val gap = ContentGap.roundToPx()
        val expandedLogoSize = ExpandedLogo.roundToPx()
        val compactLogoSize = CompactLogo.roundToPx()
        val logoSize = lerp(expandedLogoSize, compactLogoSize, progress).coerceAtMost(width)
        val logo = children[0].measure(Constraints.fixed(logoSize, logoSize))
        val nameWidth = if (compact) sizes.compactTextWidth else sizes.expandedTextWidth
        val name = children[1].measure(Constraints.fixedWidth(nameWidth))
        val arrow = children[2].measure(Constraints(maxWidth = width))
        val lab = children.getOrNull(3)?.measure(Constraints.fixedWidth(sizes.expandedTextWidth))
        val nameTop = padding + logo.height + gap
        val labTop = nameTop + sizes.nameHeight + gap
        val labSpace = gap + sizes.labHeight
        val startShift = (progress / CompactStart).coerceAtMost(1f)
        val centerShift = ((progress - CompactStart) / (1f - CompactStart)).coerceAtLeast(0f)
        val labCollapse = ((progress - LabFadeEnd) / (CompactStart - LabFadeEnd)).coerceIn(0f, 1f)
        val middleHeight = maxOf(sizes.slotCompactHeight,
            2 * padding + lerp(expandedLogoSize, compactLogoSize, CompactStart) + gap + sizes.nameHeight)
        val height = if (progress < CompactStart) {
            maxOf(sizes.slotCompactHeight, sizes.slotExpandedHeight - (expandedLogoSize - logoSize) -
                lerp(0, labSpace, labCollapse))
        } else {
            lerp(middleHeight, sizes.slotCompactHeight, centerShift)
        }
        layout(width, height) {
            val logoX = lerp((width - logo.width) / 2, padding, startShift)
            val logoY = lerp(padding, (height - logo.height) / 2, centerShift)
            logo.placeRelative(logoX, logoY)
            val arrowY = lerp(padding, (height - arrow.height) / 2, centerShift)
            arrow.placeRelative(width - padding - arrow.width, arrowY)

            // 两种排版各用固定宽度，切换时短暂淡化；滚动停在过渡中段时恢复名称对比度。
            val distanceFromSwitch = if (compact) progress - CompactStart else CompactStart - progress
            val nameAlpha = (distanceFromSwitch / NameFadeRange).coerceIn(0f, 1f)
            val nameX = if (compact) padding + logo.width + gap else (width - name.width) / 2
            val nameY = if (compact) (height - name.height) / 2 else nameTop + (sizes.nameHeight - name.height) / 2
            name.placeRelativeWithLayer(nameX, nameY) { alpha = maxOf(nameAlpha, restingNameAlpha()) }
            if (lab != null && progress < LabFadeEnd) {
                lab.placeRelativeWithLayer((width - lab.width) / 2, labTop) { alpha = 1f - progress / LabFadeEnd }
            }
        }
    }
    if (isVisible && fullNameOpen) {
        CompareInfoDialog(R.string.compare_full_name, onDismiss = { fullNameOpen = false }) { Text(slot.title) }
    }
}

@Composable
private fun CompareSlotStatus(status: CompareReadStatus, slotIndex: Int?, onRetry: () -> Unit) {
    val message = when (status) {
        CompareReadStatus.LOADING -> stringResource(R.string.compare_loading)
        CompareReadStatus.NOT_FOUND -> stringResource(R.string.compare_missing)
        CompareReadStatus.ERROR -> stringResource(R.string.detail_read_error)
        CompareReadStatus.CONTENT -> return
    }
    Text(
        if (slotIndex == null) message else stringResource(R.string.compare_stacked_slot_status, slotIndex + 1, message),
        Modifier.padding(horizontal = SlotPadding),
        style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
        textAlign = TextAlign.Center,
        color = if (status == CompareReadStatus.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (status == CompareReadStatus.ERROR) {
        TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}

@Composable
private fun CompareSelectionGroup(
    stacked: Boolean,
    slot: @Composable (Int, Modifier) -> Unit,
) {
    if (stacked) {
        Column(verticalArrangement = Arrangement.spacedBy(StackedGap)) {
            repeat(2) { slot(it, Modifier.fillMaxWidth()) }
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(SlotGap)) {
            repeat(2) { slot(it, Modifier.weight(1f)) }
        }
    }
}
