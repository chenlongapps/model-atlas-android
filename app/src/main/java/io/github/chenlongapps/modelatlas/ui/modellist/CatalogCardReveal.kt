package io.github.chenlongapps.modelatlas.ui.modellist

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.util.lerp
import io.github.chenlongapps.modelatlas.ui.startup.StartupTransition

private const val SkeletonFade = CatalogMotion.Fast
private const val IdentityFade = CatalogMotion.FadeIn
private const val DetailsFade = CatalogMotion.FadeOut
private const val ResizeDuration = CatalogMotion.Standard

/** 只在加载结束时取上一次布局快照，不订阅后续滚动。保留模型 ID 作为列表锚点。 */
@Composable
internal fun rememberCatalogReveal(
    list: LazyListState,
    loading: Boolean,
    enabled: Boolean,
    entries: List<CatalogEntry>,
    startup: StartupTransition?,
): CatalogCardReveal? {
    val reveal = remember(list, loading, enabled) {
        if (loading || !enabled || entries.isEmpty()) return@remember null
        Snapshot.withoutReadObservation {
            val ids = list.layoutInfo.visibleItemsInfo.mapNotNull { item ->
                val index = (item.key as? String)?.removePrefix("skeleton:")?.toIntOrNull()
                    ?: return@mapNotNull null
                if (startup?.cardHasEntered(index) == false) return@mapNotNull null
                entries.getOrNull(index)?.model?.id
            }
            if (ids.isEmpty()) null else CatalogCardReveal(ids.toSet())
        }
    } ?: return null
    LaunchedEffect(reveal) { reveal.play() }
    return reveal.takeUnless { it.finished }
}

internal class CatalogCardReveal(private val ids: Set<String>) {
    private val clock = Animatable(0f)
    var finished by mutableStateOf(false)
        private set

    fun includes(id: String) = id in ids

    suspend fun play() {
        clock.animateTo(ResizeDuration.toFloat(), tween(ResizeDuration, easing = LinearEasing))
        finished = true
    }

    private fun progress(duration: Int) =
        FastOutSlowInEasing.transform((clock.value / duration).coerceIn(0f, 1f))

    val identity = Modifier.graphicsLayer { alpha = progress(IdentityFade) }
    val details = Modifier.graphicsLayer { alpha = progress(DetailsFade) }

    @Composable
    fun Content(content: @Composable () -> Unit) {
        // 两层各自按自然高度测量。只插值容器高度，不缩放文字或重复测量正文。
        Layout(content = {
            ModelSkeletonContent(remember { mutableStateOf(-1f) })
            content()
        }) { children, constraints ->
            val skeleton = children[0].measure(constraints)
            val card = children[1].measure(constraints)
            val height = if (skeleton.height == card.height) card.height else
                lerp(skeleton.height, card.height, progress(ResizeDuration))
            layout(card.width, height) {
                skeleton.placeWithLayer(0, 0) { alpha = 1f - progress(SkeletonFade) }
                card.place(0, 0)
            }
        }
    }
}
