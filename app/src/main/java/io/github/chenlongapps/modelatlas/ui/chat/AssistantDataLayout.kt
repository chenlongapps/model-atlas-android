package io.github.chenlongapps.modelatlas.ui.chat

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.modellist.LabLogo
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Spacing

internal const val NoAssistantData = "—"
private val IdentityLogoSize = 20.dp
internal val AssistantDataIdentitySpace = IdentityLogoSize + Spacing.ComponentGap

@Composable
internal fun AssistantDataPanel(
    @StringRes title: Int,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(Spacing.CompactCardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.ComponentGap)) {
            Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
internal fun AssistantDataDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

@Composable
internal fun AssistantDataIdentity(
    modelId: String,
    modelName: String,
    modifier: Modifier = Modifier,
    provider: String? = null,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap),
    ) {
        LabLogo(modelId.substringBefore('/', "").takeIf(String::isNotBlank), size = IdentityLogoSize, modelId = modelId)
        Column {
            Text(modelName, style = MaterialTheme.typography.titleSmall)
            if (provider != null) {
                Text(provider, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun AssistantDataRow(
    modifier: Modifier = Modifier,
    interactive: Boolean,
    @StringRes expandLabel: Int,
    @StringRes collapseLabel: Int,
    details: (@Composable () -> Unit)?,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val interaction = if (details != null) {
        val state = stringResource(if (expanded) R.string.chat_reasoning_expanded else R.string.chat_reasoning_collapsed)
        Modifier.clickable(
            enabled = interactive,
            onClickLabel = stringResource(if (expanded) collapseLabel else expandLabel),
            role = Role.Button,
            onClick = { expanded = !expanded },
        ).semantics { stateDescription = state }
    } else Modifier

    Column {
        Row(
            modifier.fillMaxWidth().heightIn(min = if (details != null) Dimensions.MinTouchTarget else 32.dp)
                .then(interaction).padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) { content() }
            Box(Modifier.width(Dimensions.Icon), contentAlignment = Alignment.CenterEnd) {
                if (details != null) ChatExpandIndicator(expanded)
            }
        }
        if (details != null) {
            ChatActivityDetails(expanded) {
                Box(Modifier.fillMaxWidth().padding(bottom = 10.dp)) { details() }
            }
        }
    }
}

@Composable
internal fun AssistantDataCaption(value: String, modifier: Modifier = Modifier) {
    Text(value, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

internal fun TextMeasurer.assistantDataTextWidth(text: String, style: TextStyle): Int =
    measure(text, style = style, softWrap = false).size.width

@Composable
internal fun assistantDataEndAlignment(): TextAlign =
    if (LocalLayoutDirection.current == LayoutDirection.Ltr) TextAlign.Right else TextAlign.Left
