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

/** 沿用目录已有的 ID 索引。只在更新窗口内保留上一版，不随条目回收重启动画。 */
@Composable
internal fun rememberCatalogUpdate(
    snapshot: CatalogFavoriteSnapshot,
    enabled: Boolean,
    updated: Boolean,
): CatalogUpdate? {
    if (!enabled) return null
    val last = remember { PreviousCatalog() }
    var update by remember(snapshot) {
        mutableStateOf(last.snapshot?.takeIf { updated && it !== snapshot }?.let(::CatalogUpdate))
    }
    SideEffect { last.snapshot = snapshot }
    val current = update ?: return null
    LaunchedEffect(current) {
        current.play()
        update = null
    }
    return current
}

private class PreviousCatalog {
    var snapshot: CatalogFavoriteSnapshot? = null
}

internal class CatalogUpdate(private val old: CatalogFavoriteSnapshot) {
    private val clock = Animatable(0f)
    val progress get() = clock.value
    fun previous(id: String) = old[id]

    suspend fun play() {
        clock.animateTo(1f, tween(200))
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
