package io.github.chenlongapps.modelatlas.ui.modelcompare

import com.kyant.backdrop.Backdrop
import io.github.chenlongapps.modelatlas.ui.components.glass.glassControl

import android.annotation.SuppressLint
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateInt
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import io.github.chenlongapps.modelatlas.ui.modellist.ModelLogo
import io.github.chenlongapps.modelatlas.ui.modellist.labDisplayName
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

private val SlotGap = Spacing.RelatedGroupGap
private val StackedGap = Spacing.ComponentGap
private val SlotPadding = Spacing.Small
private val ContentGap = Spacing.TextGap
private val ExpandedLogo = 40.dp
private val CompactLogo = 32.dp
private const val NameMaxLines = 2
private const val CompactStart = 0.5f
private const val LabFadeEnd = 0.25f
private const val NameFadeRange = 0.1f
private const val SelectionDurationMillis = 220

internal data class CompareSelectionSlot(
    val state: CompareModelState,
    val name: String?,
    val labName: String,
)

@Composable
internal fun compareSelectionSlots(state: ModelCompareUiState): List<CompareSelectionSlot> =
    listOf(state.first, state.second).mapIndexed { index, slot ->
        val summary = slot.modelId?.let { id -> state.models.firstOrNull { it.id == id } }
        val name = slot.detail?.name ?: summary?.name
            ?: slot.modelId?.let { stringResource(R.string.compare_unknown_model, index + 1) }
        val lab = slot.detail?.lab ?: summary?.lab
        CompareSelectionSlot(slot, name, lab?.let(::labDisplayName) ?: stringResource(R.string.no_data))
    }

internal data class CompareSelectionLayout(
    val stacked: Boolean,
    val expandedTextWidth: Int,
    val compactTextWidth: Int,
    val nameHeight: Int,
    val labHeight: Int,
    val placeholderHeight: Int,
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
    val addLabel = stringResource(R.string.compare_add_model)
    return with(density) {
        val slotWidth = if (stacked) width.roundToPx() else (width.roundToPx() - SlotGap.roundToPx()) / 2
        val padding = SlotPadding.roundToPx()
        val gap = ContentGap.roundToPx()
        // 两侧使用同一个文本宽度，避免等权列相差 1 px 时预测结果与渲染不一致。
        val expandedTextWidth = (slotWidth - 2 * padding).coerceAtLeast(1)
        val compactTextWidth = (expandedTextWidth - CompactLogo.roundToPx() - gap).coerceAtLeast(1)
        fun measureNames(style: TextStyle, textWidth: Int) = slots.map { slot ->
            slot.name?.let {
                measurer.measure(it, style, overflow = TextOverflow.Ellipsis, maxLines = NameMaxLines,
                    constraints = Constraints.fixedWidth(textWidth))
            }
        }
        val expandedNames = measureNames(expandedStyle, expandedTextWidth)
        val compactNames = measureNames(compactStyle, compactTextWidth)
        // 单行名称、机构是展开态的尺寸基准。只有已选槽位会增加这些区域的高度。
        val expandedConstraints = Constraints.fixedWidth(expandedTextWidth)
        val nameHeight = maxOf(expandedStyle.lineHeight.roundToPx(), expandedNames.maxOf { it?.size?.height ?: 0 })
        val labHeight = slots.filter { it.name != null }.fold(labStyle.lineHeight.roundToPx()) { height, slot ->
            maxOf(height, measurer.measure(slot.labName, labStyle, constraints = expandedConstraints).size.height)
        }
        val logoSize = ExpandedLogo.roundToPx()
        val addLabelHeight = measurer.measure(addLabel, labStyle, constraints = expandedConstraints).size.height
        val placeholderHeight = logoSize + gap + addLabelHeight
        val slotExpandedHeight = 2 * padding + maxOf(placeholderHeight, logoSize + 2 * gap + nameHeight + labHeight)
        val slotCompactHeight = maxOf(Dimensions.MinTouchTarget.roundToPx(),
            2 * padding + maxOf(CompactLogo.roundToPx(), compactNames.maxOf { it?.size?.height ?: 0 }))
        CompareSelectionLayout(
            stacked, expandedTextWidth, compactTextWidth, nameHeight, labHeight, placeholderHeight,
            expandedNames.map { it?.hasVisualOverflow == true }, compactNames.map { it?.hasVisualOverflow == true },
            slotExpandedHeight, slotCompactHeight,
            if (stacked) slots.size * slotCompactHeight + StackedGap.roundToPx() else slotCompactHeight,
        )
    }
}

@Composable
internal fun rememberCompareSelectionAnimation(
    slots: List<CompareSelectionSlot>,
    sizes: CompareSelectionLayout,
): CompareSelectionAnimation {
    val selection = updateTransition(slots.map { it.state.modelId != null }, label = "compareSelection")
    // The measured height is captured from both slots. The transition retains the previous size
    // and uses the selection change to decide whether to animate or snap.
    @SuppressLint("UnusedTransitionTargetStateParameter")
    val expandedHeight = selection.animateInt(
        transitionSpec = { if (initialState == targetState) snap() else tween(SelectionDurationMillis) },
        label = "compareSelectionHeight",
    ) { sizes.slotExpandedHeight }
    val slotAnimations = slots.mapIndexed { index, slot ->
        val progress = selection.animateFloat(
            transitionSpec = { tween(SelectionDurationMillis) },
            label = "compareSlotSelection",
        ) { if (it[index]) 1f else 0f }
        val hasVisibleModel by remember(progress) { derivedStateOf { progress.value > 0f } }
        var previousModel by remember { mutableStateOf<Pair<CompareSelectionSlot, CompareSelectionLayout>?>(null) }
        val selected = slot.state.modelId != null
        val outgoing = if (!selected && hasVisibleModel) previousModel else null
        // 退出期间保留原有内容及排版，淡出结束后释放快照。
        SideEffect { previousModel = if (selected) slot to sizes else outgoing }
        CompareSlotAnimation(progress, if (selected) slot else outgoing?.first, outgoing?.second ?: sizes)
    }
    return CompareSelectionAnimation(expandedHeight, slotAnimations)
}

internal data class CompareSelectionAnimation(
    val expandedHeight: State<Int>,
    val slots: List<CompareSlotAnimation>,
)

internal data class CompareSlotAnimation(
    val progress: State<Float>,
    val model: CompareSelectionSlot?,
    val modelSizes: CompareSelectionLayout,
)

@Composable
internal fun CompareSelection(
    slots: List<CompareSelectionSlot>,
    sizes: CompareSelectionLayout,
    animation: CompareSelectionAnimation,
    fraction: () -> Float,
    isScrolling: Boolean,
    onChoose: (Int) -> Unit,
    onRetry: (Int) -> Unit,
    isVisible: Boolean = true,
    backdrop: Backdrop? = null,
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
            CompareSlot(slots[index], index, sizes, animation.slots[index], { animation.expandedHeight.value },
                fraction, { restingNameAlpha }, backdrop,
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
    animation: CompareSlotAnimation,
    expandedHeight: () -> Int,
    fraction: () -> Float,
    restingNameAlpha: () -> Float,
    backdrop: Backdrop?,
    onChoose: () -> Unit,
    isVisible: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    val selected = slot.state.modelId != null
    val selectionProgress = animation.progress
    val showPlaceholder by remember(selectionProgress) { derivedStateOf { selectionProgress.value < 1f } }
    val displayedModel = animation.model
    val modelSizes = animation.modelSizes
    val action = stringResource(if (selected) R.string.compare_replace_action else R.string.compare_add_model)
    // 只在切换文本排版时重组；连续滚动仍只驱动测量和放置。
    val compact by remember(selected, fraction) { derivedStateOf { selected && fraction() >= CompactStart } }
    val ellipsized = if (compact) sizes.compactNameEllipsized[index] else sizes.expandedNameEllipsized[index]
    val showFullName = selected && ellipsized
    var fullNameOpen by remember(slot.state.modelId, slot.name, isVisible) { mutableStateOf(false) }
    Layout(
        modifier = modifier.testTag("compare-slot-$index")
            .then(if (backdrop != null) Modifier.glassControl(backdrop, shape) else Modifier.clip(shape))
            .drawWithCache {
                val lineWidth = 1.dp.toPx()
                val inset = lineWidth / 2
                val outline = shape.createOutline(
                    Size((size.width - lineWidth).coerceAtLeast(0f), (size.height - lineWidth).coerceAtLeast(0f)),
                    layoutDirection, this,
                )
                val stroke = Stroke(lineWidth, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                onDrawBehind {
                    val progress = selectionProgress.value
                    if (backdrop == null) drawRect(colors.surfaceContainerLow, alpha = progress)
                    if (progress < 1f) translate(inset, inset) {
                        drawOutline(outline, colors.outlineVariant, alpha = 1f - progress, style = stroke)
                    }
                }
            }
            .combinedClickable(
                role = Role.Button,
                onClickLabel = action,
                onClick = onChoose,
                onLongClickLabel = if (showFullName) stringResource(R.string.compare_show_full_name) else null,
                onLongClick = if (showFullName) ({ fullNameOpen = true }) else null,
            ),
        contents = listOf(
            {
                if (displayedModel != null) {
                    val liveText = if (selected) Modifier else Modifier.clearAndSetSemantics {}
                    Box(Modifier.testTag("compare-logo-$index"), contentAlignment = Alignment.Center) {
                        ModelLogo(displayedModel.state.modelId)
                    }
                    Text(requireNotNull(displayedModel.name), Modifier.testTag("compare-name-$index").then(liveText),
                        style = compareNameStyle(compact), color = colors.onSurface,
                        maxLines = NameMaxLines, overflow = TextOverflow.Ellipsis)
                    Text(displayedModel.labName, Modifier.testTag("compare-lab-$index").then(liveText),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            },
            {
                if (!selected || showPlaceholder) {
                    val liveText = if (selected) Modifier.clearAndSetSemantics {} else Modifier
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ContentGap)) {
                        Box(
                            Modifier.testTag("compare-add-$index").size(ExpandedLogo)
                                .background(colors.primaryContainer, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(R.drawable.ic_add), null, tint = colors.onPrimaryContainer)
                        }
                        Text(stringResource(R.string.compare_add_model),
                            Modifier.fillMaxWidth().testTag("compare-add-label-$index").then(liveText),
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                }
            },
        ),
    ) { (model, placeholder), constraints ->
        // 只在测量与绘制阶段读滚动进度；同一个名称、Logo 和点击节点从展开移动到吸顶。
        val progress = if (selected) fraction() else 0f
        val width = constraints.maxWidth
        val padding = SlotPadding.roundToPx()
        val gap = ContentGap.roundToPx()
        val expandedLogoSize = ExpandedLogo.roundToPx()
        val compactLogoSize = CompactLogo.roundToPx()
        val logoSize = lerp(expandedLogoSize, compactLogoSize, progress).coerceAtMost(width)
        val nameWidth = if (compact) modelSizes.compactTextWidth else modelSizes.expandedTextWidth
        val logo = model.getOrNull(0)?.measure(Constraints.fixed(logoSize, logoSize))
        val name = model.getOrNull(1)?.measure(Constraints.fixedWidth(nameWidth))
        val lab = model.getOrNull(2)?.measure(Constraints.fixedWidth(modelSizes.expandedTextWidth))
        val add = placeholder.singleOrNull()?.measure(Constraints.fixedWidth(sizes.expandedTextWidth))
        val labSpace = gap + sizes.labHeight
        val startShift = (progress / CompactStart).coerceAtMost(1f)
        val centerShift = ((progress - CompactStart) / (1f - CompactStart)).coerceAtLeast(0f)
        val labCollapse = ((progress - LabFadeEnd) / (CompactStart - LabFadeEnd)).coerceIn(0f, 1f)
        val middleHeight = maxOf(sizes.slotCompactHeight,
            2 * padding + lerp(expandedLogoSize, compactLogoSize, CompactStart) + gap + sizes.nameHeight)
        val height = when {
            progress == 0f -> expandedHeight()
            progress < CompactStart -> maxOf(sizes.slotCompactHeight,
                expandedHeight() - (expandedLogoSize - logoSize) - lerp(0, labSpace, labCollapse))
            else -> lerp(middleHeight, sizes.slotCompactHeight, centerShift)
        }
        layout(width, height) {
            val selectedAlpha = selectionProgress.value
            val placeholderTop = (height - (add?.height ?: sizes.placeholderHeight)) / 2
            add?.placeRelativeWithLayer((width - add.width) / 2, placeholderTop) { alpha = 1f - selectedAlpha }
            if (logo != null && name != null && lab != null) {
                val nameTop = padding + logo.height + gap
                val labTop = nameTop + modelSizes.nameHeight + gap
                val logoX = lerp((width - logo.width) / 2, padding, startShift)
                val logoY = lerp(padding, (height - logo.height) / 2, centerShift)
                logo.placeRelativeWithLayer(logoX, lerp(placeholderTop, logoY, selectedAlpha)) { alpha = selectedAlpha }

                // 两种排版各用固定宽度，切换时短暂淡化；滚动停在过渡中段时恢复名称对比度。
                val distanceFromSwitch = if (compact) progress - CompactStart else CompactStart - progress
                val nameAlpha = (distanceFromSwitch / NameFadeRange).coerceIn(0f, 1f)
                val nameX = if (compact) padding + logo.width + gap else (width - name.width) / 2
                val nameY = if (compact) (height - name.height) / 2 else nameTop + (modelSizes.nameHeight - name.height) / 2
                name.placeRelativeWithLayer(nameX, nameY) { alpha = selectedAlpha * maxOf(nameAlpha, restingNameAlpha()) }
                if (progress < LabFadeEnd) {
                    lab.placeRelativeWithLayer((width - lab.width) / 2, labTop) { alpha = selectedAlpha * (1f - progress / LabFadeEnd) }
                }
            }
        }
    }
    if (isVisible && fullNameOpen && slot.name != null) {
        CompareInfoDialog(R.string.compare_full_name, onDismiss = { fullNameOpen = false }) { Text(slot.name) }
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
