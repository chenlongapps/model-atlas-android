package io.github.chenlongapps.modelatlas.ui.preview

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.window.DialogProperties
import io.github.chenlongapps.modelatlas.ui.theme.ModelAtlasTheme
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import kotlinx.coroutines.awaitCancellation

private const val PhoneWidth = 400
private const val PhoneHeight = 800

@Target(AnnotationTarget.FUNCTION)
@Preview(name = "Light", widthDp = PhoneWidth, heightDp = PhoneHeight)
@Preview(name = "Dark", widthDp = PhoneWidth, heightDp = PhoneHeight, uiMode = Configuration.UI_MODE_NIGHT_YES)
internal annotation class AtlasScreenPreview

@Target(AnnotationTarget.FUNCTION)
@Preview(name = "Light", widthDp = PhoneWidth)
@Preview(name = "Dark", widthDp = PhoneWidth, uiMode = Configuration.UI_MODE_NIGHT_YES)
internal annotation class AtlasComponentPreview

@Target(AnnotationTarget.FUNCTION)
@Preview(widthDp = PhoneWidth, heightDp = PhoneHeight)
internal annotation class AtlasScreenStatePreview

@Target(AnnotationTarget.FUNCTION)
@Preview(name = "Narrow · large font", widthDp = 320, fontScale = 2f)
internal annotation class AtlasCompactPreview

@Target(AnnotationTarget.FUNCTION)
@Preview(widthDp = PhoneWidth)
internal annotation class AtlasComponentStatePreview

@Composable
internal fun AtlasPreviewTheme(content: @Composable () -> Unit) {
    ModelAtlasTheme(dynamicColor = false) {
        // 静态画布只检查编辑器自身，避免宿主自动打开软键盘遮住正文或面板按钮。
        InterceptPlatformTextInput(interceptor = { _, _ -> awaitCancellation() }) {
            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLowest, content = content)
        }
    }
}

/** 静态面板预览直接显示内容，避免依赖窗口和从 Hidden 开始的入场动画。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AtlasSheetPreviewFrame(
    modifier: Modifier = Modifier,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Surface(modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surface, content = content)
    }
}

/** Layoutlib 不捕获独立窗口；在预览中使用同一组内容槽。 */
@Composable
internal fun PreviewableAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    if (LocalInspectionMode.current) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.DoubleExtraLarge),
            shape = AlertDialogDefaults.shape,
            color = AlertDialogDefaults.containerColor,
        ) {
            Column(Modifier.padding(Spacing.DoubleExtraLarge)) {
                CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.titleContentColor) {
                    ProvideTextStyle(MaterialTheme.typography.headlineSmall, content = title)
                }
                Box(Modifier.padding(top = Spacing.Medium, bottom = Spacing.DoubleExtraLarge)) {
                    CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.textContentColor) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium, content = text)
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.ComponentGap, Alignment.End)) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    } else {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            title = title,
            text = text,
            confirmButton = confirmButton,
            dismissButton = dismissButton,
            properties = properties,
        )
    }
}
