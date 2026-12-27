package io.github.chenlongapps.modelatlas.update

import android.content.Context
import java.io.File

internal fun Device.updateTarget() = this

internal fun updateVerifier(context: Context): suspend (File, AppRelease) -> Unit = { file, release ->
    ApkVerifier(context.packageManager, installedDevice(context)).verify(file, release)
}

internal fun updateExport(context: Context): (suspend (File, AppRelease) -> Unit)? = null
