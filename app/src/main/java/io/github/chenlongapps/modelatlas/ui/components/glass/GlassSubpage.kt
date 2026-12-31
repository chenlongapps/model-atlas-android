package io.github.chenlongapps.modelatlas.ui.components.glass

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Layout
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

/** 调用方处理系统安全区。把实测栏高交给滚动容器作为内容留白，首项可完整滚出玻璃区域。 */
@Composable
internal fun GlassSubpage(
    title: String?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = true,
    action: @Composable (() -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val background = MaterialTheme.colorScheme.surfaceContainerLowest
    val backdrop = rememberGlassBackdrop(background)
    val density = LocalDensity.current
    var height by remember { mutableStateOf(Dimensions.MinTouchTarget + Spacing.Small * 2) }
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().drawWithContent {
            drawContent()
            val edge = height.toPx().coerceAtMost(size.height)
            if (edge > 0f) drawRect(
                Brush.verticalGradient(listOf(background, Color.Transparent), endY = edge),
                size = Size(size.width, edge),
            )
        }.captureGlassBackdrop(backdrop)) {
            content(PaddingValues(start = Spacing.PageGutter, end = Spacing.PageGutter,
                top = height, bottom = Spacing.SubpageBottom))
        }
        Row(
            Modifier.fillMaxWidth().testTag("glass-subpage-header")
                .onSizeChanged { height = with(density) { it.height.toDp() } }
                .padding(Layout.SubpageHeaderPadding),
            horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, enabled = backEnabled,
                modifier = Modifier.size(Dimensions.MinTouchTarget).glassControl(backdrop)) {
                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_back))
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (title != null) Text(title, Modifier.glassControl(backdrop, MaterialTheme.shapes.large)
                    .padding(horizontal = Spacing.Large, vertical = Spacing.Small).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            }
            Box(Modifier.size(Dimensions.MinTouchTarget), contentAlignment = Alignment.Center) {
                if (action != null) Box(Modifier.glassControl(backdrop)) { action() }
            }
        }
    }
}
