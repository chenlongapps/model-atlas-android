package io.github.chenlongapps.modelatlas.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight

@Composable
internal fun AtlasPageTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold)
}

@Composable
internal fun atlasSearchColors() = TextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
)

/** 共享转场卡片只缩放绘制，保持列表测量和触摸边界不变。 */
@Composable
internal fun Modifier.atlasCardAction(label: String, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val hovered by source.collectIsHoveredAsState()
    // 松手与详情挂载可能在同一帧；着色跟随缩放回落，避免共享层接管前突然褪色。
    val pressProgress by animateFloatAsState(if (pressed) 1f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(), label = "Card press")
    val shape = MaterialTheme.shapes.large
    val tint = MaterialTheme.colorScheme.primary
    return drawWithContent {
        val progress = pressProgress.coerceIn(0f, 1f)
        val interactionAlpha = when {
            focused -> .12f
            hovered -> .08f
            else -> 0f
        }
        val tintAlpha = maxOf(interactionAlpha, .12f * progress)
        scale(1f - .02f * progress) {
            this@drawWithContent.drawContent()
            if (tintAlpha > 0f) drawOutline(
                shape.createOutline(size, layoutDirection, this), tint,
                alpha = tintAlpha,
            )
        }
    }.clickable(interactionSource = source, indication = null, role = Role.Button,
        onClickLabel = label, onClick = onClick)
}
