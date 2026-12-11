package io.github.chenlongapps.modelatlas.ui.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.chenlongapps.modelatlas.ui.chat.ChatUiState
import io.github.chenlongapps.modelatlas.ui.navigation.BottomBarMode
import io.github.chenlongapps.modelatlas.ui.navigation.GlassNavigationItem
import io.github.chenlongapps.modelatlas.ui.navigation.MorphingBottomBar
import io.github.chenlongapps.modelatlas.ui.navigation.NavigationLensSpec
import io.github.chenlongapps.modelatlas.ui.preview.AtlasPreviewTheme
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

/**
 * 仅 Debug 的动效调参入口：拖动滑杆后重新创建透镜，点击标签、按住拖动、
 * 动画中途反向切换，即可在同一画面里检查弹簧、拉伸和落位回弹。
 */
@Preview(name = "Lens motion lab", widthDp = 400, heightDp = 760)
@Composable
private fun LensMotionLabPreview() {
    var travelStiffness by remember { mutableFloatStateOf(340f) }
    var travelDamping by remember { mutableFloatStateOf(0.88f) }
    var stretchLimit by remember { mutableFloatStateOf(0.085f) }
    var trailRatio by remember { mutableFloatStateOf(0.34f) }
    var pressExpansion by remember { mutableFloatStateOf(0.07f) }
    val spec = remember(travelStiffness, travelDamping, stretchLimit, trailRatio, pressExpansion) {
        NavigationLensSpec(
            travelStiffness = travelStiffness,
            travelDampingRatio = travelDamping,
            stretchLimit = stretchLimit,
            trailStretchRatio = trailRatio,
            pressExpansion = pressExpansion,
        )
    }
    AtlasPreviewTheme {
        Column(
            Modifier.fillMaxSize().padding(Spacing.PageGutter),
            verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
        ) {
            Text("Liquid lens lab", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tap tabs, hold and drag the lens, then reverse mid-flight. Sliders recreate the motion.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LabSlider("Travel stiffness", travelStiffness, 180f..720f) { travelStiffness = it }
            LabSlider("Travel damping", travelDamping, 0.55f..1f) { travelDamping = it }
            LabSlider("Stretch limit", stretchLimit, 0.02f..0.16f) { stretchLimit = it }
            LabSlider("Trail ratio", trailRatio, 0.1f..0.8f) { trailRatio = it }
            LabSlider("Press expansion", pressExpansion, 0f..0.12f) { pressExpansion = it }
            LensLabBar(spec, Modifier.weight(1f))
        }
    }
}

@Composable
private fun LabSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text("%.3f".format(value), style = MaterialTheme.typography.labelMedium)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}

@Composable
private fun LensLabBar(spec: NavigationLensSpec, modifier: Modifier = Modifier) {
    val items = remember {
        listOf(
            GlassNavigationItem.Models,
            GlassNavigationItem.Benchmarks,
            GlassNavigationItem.Compare,
            GlassNavigationItem.Settings,
        )
    }
    val pager = rememberPagerState { items.size }
    val backdrop = rememberLayerBackdrop { drawContent() }
    val chat = rememberUpdatedState(ChatUiState())
    Box(modifier.fillMaxWidth()) {
        Box(
            Modifier.matchParentSize()
                .layerBackdrop(backdrop)
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF1B5E7A),
                            Color(0xFF5A3E7A),
                            Color(0xFF8A4B3A),
                        ),
                    ),
                )
                .padding(Spacing.Large),
        ) {
            Text(
                "Glass over a moving surface",
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        MorphingBottomBar(
            mode = BottomBarMode.Navigation,
            pagerState = pager,
            items = items,
            backdrop = backdrop,
            chatState = chat,
            onNavigate = { pager.animateScrollToPage(it) },
            onModelsDoubleClick = {},
            onToggleChat = {},
            onChatInput = {},
            onSend = {},
            onStop = {},
            lensSpec = spec,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(160.dp),
        )
    }
}
