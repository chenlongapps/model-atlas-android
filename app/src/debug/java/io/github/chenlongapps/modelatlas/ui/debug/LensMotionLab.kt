package io.github.chenlongapps.modelatlas.ui.debug

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.chat.ChatUiState
import io.github.chenlongapps.modelatlas.ui.navigation.BottomBarMode
import io.github.chenlongapps.modelatlas.ui.navigation.GlassNavigationItem
import io.github.chenlongapps.modelatlas.ui.navigation.LightRadiusFactor
import io.github.chenlongapps.modelatlas.ui.navigation.MorphingBottomBar
import io.github.chenlongapps.modelatlas.ui.navigation.NavigationCapsuleInset
import io.github.chenlongapps.modelatlas.ui.navigation.NavigationLensLayers
import io.github.chenlongapps.modelatlas.ui.navigation.NavigationLensMotion
import io.github.chenlongapps.modelatlas.ui.navigation.NavigationLensSpec
import io.github.chenlongapps.modelatlas.ui.navigation.NavigationTabGeometry
import io.github.chenlongapps.modelatlas.ui.navigation.SamplePadding
import io.github.chenlongapps.modelatlas.ui.navigation.frame
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import kotlinx.coroutines.flow.first

/** 连续播放按实际帧间隔，暂停时每次只消费一个指定间隔。 */
internal class LensLabClock {
    var speed by mutableFloatStateOf(1f)
    var hz by mutableIntStateOf(60)
    var paused by mutableStateOf(false)
    private var pending by mutableIntStateOf(0)
    private var last = 0L

    fun step() {
        paused = true
        pending++
    }

    suspend fun next(): Float {
        while (true) {
            if (paused) {
                last = 0L
                snapshotFlow { !paused || pending > 0 }.first { it }
                if (pending > 0) {
                    pending--
                    return 1f / hz
                }
            }
            val now = withFrameNanos { it }
            if (paused) continue
            val dt = (now - last) / 1e9f
            last = now
            return (if (dt in 0f..0.1f) dt else 1f / hz) * speed
        }
    }
}

private enum class Layer(val label: Int) {
    All(R.string.debug_all), Plate(R.string.debug_plate), Light(R.string.debug_light), Rim(R.string.debug_rim),
    Lens(R.string.debug_refraction), Ink(R.string.debug_ink), Shadow(R.string.debug_shadow)
}

@Preview(name = "Lens motion lab", widthDp = 400, heightDp = 760)
@Composable
internal fun LensMotionLab(clock: LensLabClock = remember { LensLabClock() }) {
    val systemDark = isSystemInDarkTheme()
    var dark by remember { mutableStateOf(systemDark) }
    var bounds by remember { mutableStateOf(false) }
    var layer by remember { mutableStateOf(Layer.All) }
    var spec by remember { mutableStateOf(NavigationLensSpec()) }
    val layers = remember(layer, bounds) {
        fun shows(single: Layer) = layer == Layer.All || layer == single
        NavigationLensLayers(
            plate = shows(Layer.Plate), light = shows(Layer.Light), ink = shows(Layer.Ink),
            refraction = shows(Layer.Lens), rim = shows(Layer.Rim), shadow = shows(Layer.Shadow),
            overlay = { motion, tabs -> LabOverlay(motion, tabs, bounds, Modifier.matchParentSize()) },
        )
    }
    ModelAtlasTheme(darkTheme = dark, dynamicColor = false) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
                .verticalScroll(rememberScrollState()).padding(vertical = Spacing.PageGutter),
        ) {
            LensLabBar(spec, clock, layers)
            Column(Modifier.padding(Spacing.PageGutter), verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                FlowRow {
                    TextButton(onClick = { clock.paused = !clock.paused }) {
                        Text(stringResource(if (clock.paused) R.string.debug_resume else R.string.debug_pause))
                    }
                    TextButton(onClick = clock::step) { Text(stringResource(R.string.debug_step)) }
                    TextButton(onClick = { clock.hz = if (clock.hz == 60) 120 else 60 }) {
                        Text(stringResource(R.string.debug_hz, clock.hz))
                    }
                }
                DebugHeading(stringResource(R.string.debug_speed))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                    listOf(0.25f, 0.5f, 1f, 2f).forEach { speed ->
                        FilterChip(selected = speed == clock.speed, onClick = { clock.speed = speed; clock.paused = false },
                            label = { Text("${speed}×") })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                    FilterChip(bounds, { bounds = !bounds }, label = { Text(stringResource(R.string.debug_bounds)) })
                    FilterChip(dark, { dark = !dark }, label = { Text(stringResource(R.string.debug_dark)) })
                }
                if (bounds) Text(stringResource(R.string.debug_bounds_hint), style = MaterialTheme.typography.bodySmall)
                DebugHeading(stringResource(R.string.debug_layers))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
                    Layer.entries.forEach { item ->
                        FilterChip(item == layer, { layer = item }, label = { Text(stringResource(item.label)) })
                    }
                }
                DebugHeading(stringResource(R.string.debug_parameters))
            }
            LabSlider(stringResource(R.string.debug_stiffness), spec.travelStiffness, 180f..720f) { spec = spec.copy(travelStiffness = it) }
            LabSlider(stringResource(R.string.debug_damping), spec.travelDampingRatio, 0.7f..1f) { spec = spec.copy(travelDampingRatio = it) }
            LabSlider(stringResource(R.string.debug_stretch), spec.stretchLimit, 0.02f..0.20f) { spec = spec.copy(stretchLimit = it) }
            LabSlider(stringResource(R.string.debug_trail), spec.trailStretchRatio, 0.1f..0.8f) { spec = spec.copy(trailStretchRatio = it) }
            LabSlider(stringResource(R.string.debug_lift), spec.pressExpansion, 0f..0.3f) { spec = spec.copy(pressExpansion = it) }
        }
    }
}

@Composable
private fun LabOverlay(
    motion: NavigationLensMotion,
    tabs: NavigationTabGeometry,
    bounds: Boolean,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier) {
        val rect = motion.frame(tabs, constraints.maxHeight, with(LocalDensity.current) { NavigationCapsuleInset.roundToPx() })
        val optics = motion.optics
        Text(
            stringResource(R.string.debug_telemetry,
                motion.velocity, rect.width, rect.height, motion.lift, optics.displacement, optics.highlight, optics.tint,
            ),
            modifier = Modifier.offset(y = (-74).dp),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
        )
        if (bounds) Canvas(Modifier.matchParentSize()) {
            val lensSize = Size(rect.width.toFloat(), rect.height.toFloat())
            val stroke = Stroke(1.5f)
            translate(rect.left.toFloat(), rect.top.toFloat()) {
                val outline = motion.lensShape(tabs.direction).createOutline(lensSize, layoutDirection, this)
                drawOutline(outline, Color.Cyan, style = stroke)
                val margin = SamplePadding.toFloat()
                drawRect(Color.Magenta, Offset(-margin, -margin), Size(lensSize.width + 2 * margin, lensSize.height + 2 * margin), style = stroke)
                val field = lensSize * (LightRadiusFactor * 2f)
                drawOval(Color.Yellow, Offset((lensSize.width - field.width) / 2f, (lensSize.height - field.height) / 2f), field, style = stroke)
            }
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
    Column(Modifier.padding(horizontal = Spacing.PageGutter)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text("%.3f".format(value), style = MaterialTheme.typography.labelMedium)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}

@Composable
internal fun LensLabBar(
    spec: NavigationLensSpec,
    clock: LensLabClock,
    layers: NavigationLensLayers = NavigationLensLayers(),
) {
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
    Box(Modifier.fillMaxWidth().height(188.dp).testTag("lens-lab")) {
        HorizontalPager(
            state = pager,
            userScrollEnabled = false,
            modifier = Modifier.matchParentSize()
                .layerBackdrop(backdrop)
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF1B5E7A),
                            Color(0xFF5A3E7A),
                            Color(0xFF8A4B3A),
                        ),
                    ),
                ),
        ) { Box(Modifier.fillMaxSize()) }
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
            lensLayers = layers,
            frameDelta = remember(clock) { clock::next },
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(horizontal = Spacing.PageGutter).padding(bottom = 28.dp),
        )
    }
}
