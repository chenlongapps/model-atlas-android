package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.util.lerp

internal enum class CatalogEvent {
    InitialLoad, ModelAdded, ModelRemoved, ModelUpdated, ModelMoved,
    FavoriteAdded, FavoriteRemoved, AvailabilityChanged, QueryChanged, FilterChanged, NoChange,
}

internal class CatalogFrame(
    val snapshot: CatalogFavoriteSnapshot,
    val saved: Set<String>,
    val query: ModelListQuery,
    val entries: List<CatalogEntry>,
)

/** 数据差异取完整快照，位置取投影。输入变化时不为全部搜索结果建立位置索引。 */
internal class CatalogDiff(val before: CatalogFrame?, val after: CatalogFrame) {
    val queryChanged = before != null && before.query.search != after.query.search
    val filterChanged = before != null && before.query.copy(search = after.query.search) != after.query
    val presentationChanged = queryChanged || filterChanged
    private val oldPositions by lazy { before?.entries?.positions().orEmpty() }
    private val newPositions by lazy { after.entries.positions() }

    private fun List<CatalogEntry>.positions() = buildMap {
        this@positions.forEachIndexed { index, entry -> put(entry.id, index) }
    }

    // 若首个可见 key 本身被收藏置顶，LazyColumn 会跟随它远跳。仅此时保持原阅读窗口。
    fun movesAnchor(id: String): Boolean {
        val prior = before ?: return false
        if (presentationChanged || (id in prior.saved) == (id in after.saved)) return false
        return CatalogEvent.ModelMoved in events(id)
    }

    fun events(id: String, includePosition: Boolean = true): Set<CatalogEvent> {
        val prior = before ?: return setOf(CatalogEvent.InitialLoad)
        val old = prior.snapshot[id]
        val new = after.snapshot[id]
        val wasSaved = id in prior.saved
        val saved = id in after.saved
        return buildSet {
            if (queryChanged) add(CatalogEvent.QueryChanged)
            if (filterChanged) add(CatalogEvent.FilterChanged)
            if (wasSaved != saved) add(if (saved) CatalogEvent.FavoriteAdded else CatalogEvent.FavoriteRemoved)
            if ((old == null) != (new == null)) {
                add(if (old == null) CatalogEvent.ModelAdded else CatalogEvent.ModelRemoved)
                if (saved || wasSaved) add(CatalogEvent.AvailabilityChanged)
            } else if (old != new) add(CatalogEvent.ModelUpdated)
            if (includePosition && !presentationChanged && prior.entries !== after.entries) {
                val from = oldPositions[id]
                val to = newPositions[id]
                if (from != null && to != null && from != to) add(CatalogEvent.ModelMoved)
            }
            if (isEmpty()) add(CatalogEvent.NoChange)
        }
    }
}

private class PreviousCatalog {
    var frame: CatalogFrame? = null
    var enabled = false
}

@Composable
internal fun rememberCatalogUpdate(frame: CatalogFrame, list: LazyListState, enabled: Boolean): CatalogUpdate? {
    val last = remember(list) { PreviousCatalog() }
    val previous = last.frame
    SideEffect {
        if (previous !== frame && previous != null && previous.saved != frame.saved && !list.isScrollInProgress) {
            val first = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }
            val key = first?.key as? String
            if (key != null && key.startsWith("model:") &&
                CatalogDiff(previous, frame).movesAnchor(key.removePrefix("model:"))) {
                list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
            }
        }
        last.frame = frame
        last.enabled = enabled
    }
    // 收藏变化交给可中断的 placement，不能重启正在进行的字段动画。
    if (!enabled) return null
    var update by remember(list, frame.snapshot, frame.query) {
        val diff = CatalogDiff(previous, frame)
        mutableStateOf(if (!last.enabled || previous == null || diff.presentationChanged || previous.snapshot === frame.snapshot) null
            else CatalogUpdate(diff, Snapshot.withoutReadObservation {
                list.layoutInfo.visibleItemsInfo.mapNotNull { (it.key as? String)?.removePrefix("model:") }.toSet()
            }))
    }
    val current = update ?: return null
    LaunchedEffect(current) {
        current.play()
        update = null
    }
    return current
}

internal class CatalogUpdate(private val diff: CatalogDiff, visible: Set<String>) {
    // 只对发布前可见范围附近的新增行交错，滚动回收后仍使用同一时钟。
    private val offsets = buildMap {
        val first = diff.after.entries.indexOfFirst { it.id in visible }.coerceAtLeast(0)
        val start = (first - visible.size).coerceAtLeast(0)
        for (index in start until minOf(first + visible.size, diff.after.entries.size)) {
            val id = diff.after.entries[index].id
            if (previous(id) == null) put(id, size.coerceAtMost(2) * CatalogMotion.Stagger)
        }
    }
    private val clock = Animatable(0f)
    private fun fraction(duration: Int) =
        FastOutSlowInEasing.transform((clock.value / duration).coerceIn(0f, 1f))
    val progress get() = fraction(CatalogMotion.Standard)
    fun previous(id: String) = diff.before?.snapshot?.get(id)
    fun events(id: String) = diff.events(id, includePosition = false)

    fun entrance(id: String) = Modifier.graphicsLayer {
        val offset = offsets[id] ?: 0
        val t = FastOutSlowInEasing.transform(
            ((clock.value - offset) / (CatalogMotion.Emphasized - offset)).coerceIn(0f, 1f),
        )
        alpha = t
        scaleX = lerp(CatalogMotion.SubtleScale, 1f, t)
        scaleY = scaleX
        translationY = CatalogMotion.RevealDistance.toPx() * (1f - t)
    }

    suspend fun play() {
        clock.animateTo(CatalogMotion.Emphasized.toFloat(), tween(CatalogMotion.Emphasized, easing = LinearEasing))
    }
}

/** 只为变化的区域组合旧内容。旧层不参与尺寸、共享元素和读屏。 */
@Composable
internal fun CatalogUpdate?.CrossfadeField(
    changed: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (previous: Boolean) -> Unit,
) {
    if (this == null || !changed) {
        if (modifier == Modifier) content(false) else Box(modifier) { content(false) }
        return
    }
    Box(modifier) {
        Box(Modifier.matchParentSize().clearAndSetSemantics {}.graphicsLayer { alpha = 1f - progress }) {
            content(true)
        }
        Box(Modifier.graphicsLayer { alpha = progress }) { content(false) }
    }
}
