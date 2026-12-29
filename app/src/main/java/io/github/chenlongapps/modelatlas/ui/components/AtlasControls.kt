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
    val pressScale by animateFloatAsState(if (pressed) .98f else 1f,
        MaterialTheme.motionScheme.fastSpatialSpec(), label = "Card press")
    val shape = MaterialTheme.shapes.large
    val tint = MaterialTheme.colorScheme.primary
    return drawWithContent {
        scale(pressScale) {
            this@drawWithContent.drawContent()
            if (hovered || focused || pressed) drawOutline(
                shape.createOutline(size, layoutDirection, this), tint,
                alpha = if (pressed || focused) .12f else .08f,
            )
        }
    }.clickable(interactionSource = source, indication = null, role = Role.Button,
        onClickLabel = label, onClick = onClick)
}
