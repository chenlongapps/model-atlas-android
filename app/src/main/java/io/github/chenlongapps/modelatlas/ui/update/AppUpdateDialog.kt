package io.github.chenlongapps.modelatlas.ui.update

import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.drawable.toBitmap
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ui.theme.Dimensions
import io.github.chenlongapps.modelatlas.ui.theme.Spacing
import io.github.chenlongapps.modelatlas.update.AppUpdateState
import io.github.chenlongapps.modelatlas.update.CheckError
import io.github.chenlongapps.modelatlas.update.Stage
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal data class UpdateRow(val title: Int, val summary: Int, val current: String, val badge: Boolean = false)

internal class UpdateEntry(val state: State<UpdateRow>, val open: () -> Unit) {
    val badge = derivedStateOf(structuralEqualityPolicy()) { state.value.badge }
}
internal val LocalUpdate = staticCompositionLocalOf<UpdateEntry?> { null }

@Composable
internal fun Modifier.updateBadge(visible: Boolean): Modifier {
    if (!visible) return this
    val color = MaterialTheme.colorScheme.primary
    val label = stringResource(R.string.update_available)
    return semantics { stateDescription = label }.drawWithContent {
        drawContent()
        val radius = Spacing.ExtraSmall.toPx()
        drawCircle(color, radius, Offset(if (layoutDirection == LayoutDirection.Ltr) size.width else 0f, radius))
    }
}

internal val Stage.label get() = when (this) {
    Stage.Idle -> R.string.update_check
    Stage.Checking -> R.string.update_checking
    Stage.Current -> R.string.update_current
    Stage.CheckFailed -> R.string.update_error
    Stage.Available -> R.string.update_available
    Stage.Downloading -> R.string.update_downloading
    Stage.DownloadFailed -> R.string.update_failed
    Stage.Verifying -> R.string.update_verifying
    Stage.Invalid -> R.string.update_invalid
    Stage.Saved -> R.string.update_saved
    Stage.ReadyToInstall -> R.string.update_ready
    Stage.PermissionDenied -> R.string.update_denied
    Stage.InstallFailed -> R.string.update_install_failed
}

@Composable
internal fun AppUpdateDialog(
    state: AppUpdateState,
    dismiss: () -> Unit,
    later: () -> Unit,
    check: () -> Unit,
    download: () -> Unit,
    cancel: () -> Unit,
    install: (() -> Unit)?,
    downloadLabel: Int = R.string.update_now,
    targetLabel: Int = R.string.update_target,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    // 点击检查到本地版本读出之间，不先显示一帧可操作的空闲态。
    val stage = if (state.stage == Stage.Idle) Stage.Checking else state.stage
    val release = state.release
    val busy = stage == Stage.Checking || stage == Stage.Verifying || stage == Stage.Downloading
    val resources = LocalResources.current
    val visibility = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val close = { closing = true }
    val onDismiss by rememberUpdatedState(dismiss)
    Dialog(onDismissRequest = close) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.setWindowAnimations(0)
            onDispose { }
        }
        LaunchedEffect(closing) {
            if (closing) {
                visibility.animateTo(0f, tween(120, easing = FastOutLinearInEasing))
                onDismiss()
            } else {
                visibility.animateTo(1f, tween(180, easing = LinearOutSlowInEasing))
            }
        }
        CompositionLocalProvider(LocalResources provides resources) {
            Surface(
                modifier = Modifier.graphicsLayer {
                    alpha = visibility.value
                    scaleX = 0.96f + 0.04f * visibility.value
                    scaleY = scaleX
                }.testTag("update-dialog"),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(
                    Modifier.fillMaxWidth().animateContentSize(tween(160)).verticalScroll(rememberScrollState())
                        .padding(Spacing.DoubleExtraLarge),
                    verticalArrangement = Arrangement.spacedBy(Spacing.RelatedGroupGap),
                ) {
                    val icon = remember(context) {
                        context.applicationInfo.loadIcon(context.packageManager).toBitmap(160, 160).asImageBitmap()
                    }
                    Image(icon, null, Modifier.size(Dimensions.StatusIcon))
                    Text(
                        release?.let { stringResource(targetLabel, it.name) } ?: stringResource(R.string.update_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        if (state.current.isBlank()) "" else stringResource(R.string.update_version, state.current),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (release != null) {
                        val date = remember(release.published, locale) {
                            release.published?.let {
                                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                                    .withLocale(locale).withZone(ZoneId.systemDefault()).format(Instant.parse(it))
                            }
                        }
                        Text(listOfNotNull(Formatter.formatFileSize(context, release.size), date).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    AnimatedContent(stage, transitionSpec = { (fadeIn(tween(130)) togetherWith fadeOut(tween(90))).using(null) }, label = "Update status") {
                        val label = if (it != Stage.CheckFailed) it.label else when (state.checkError) {
                            CheckError.Network -> R.string.update_network_error
                            CheckError.Service -> R.string.update_service_error
                            CheckError.RateLimit -> R.string.update_rate_limit
                            CheckError.InvalidMetadata -> R.string.update_metadata_error
                            null -> it.label
                        }
                        Text(stringResource(label), color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleMedium)
                    }
                    if (stage == Stage.Downloading && release != null) {
                        val progress = state.bytes.toFloat() / release.size
                        LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
                        Text(stringResource(R.string.update_progress, NumberFormat.getPercentInstance(locale).format(progress),
                            Formatter.formatShortFileSize(context, state.bytes), Formatter.formatShortFileSize(context, release.size)))
                    } else if (busy && release != null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    if (stage == Stage.Downloading) {
                        OutlinedButton(cancel, Modifier.fillMaxWidth(), enabled = !closing) { Text(stringResource(R.string.update_cancel)) }
                    } else if (!busy || release == null) {
                        if (release != null && stage != Stage.Saved) {
                            val ready = stage in setOf(Stage.ReadyToInstall, Stage.PermissionDenied, Stage.InstallFailed)
                            Button(if (ready) requireNotNull(install) else download, Modifier.fillMaxWidth().testTag("update-primary"), enabled = !closing) {
                                Text(stringResource(when {
                                    ready -> R.string.update_install
                                    stage == Stage.DownloadFailed || stage == Stage.Invalid -> R.string.retry
                                    else -> downloadLabel
                                }))
                            }
                        }
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            // 检查中保留同一操作行，结果返回后无需再展开弹窗。
                            TextButton(check, enabled = !busy && !closing) { Text(stringResource(R.string.update_check)) }
                            TextButton(
                                onClick = {
                                    if (release != null) later()
                                    close()
                                },
                                enabled = !closing,
                            ) {
                                Text(stringResource(if (release == null) R.string.close else R.string.update_later))
                            }
                        }
                    }
                    if (!release?.notes.isNullOrBlank()) {
                        HorizontalDivider()
                        Text(stringResource(R.string.update_notes), style = MaterialTheme.typography.titleMedium)
                        Text(release.notes, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
