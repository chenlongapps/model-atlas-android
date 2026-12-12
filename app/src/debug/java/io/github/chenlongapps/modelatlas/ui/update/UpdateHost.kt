package io.github.chenlongapps.modelatlas.ui.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State

@Composable
internal fun UpdateHost(firstDraw: State<Boolean>, content: @Composable () -> Unit) = content()
