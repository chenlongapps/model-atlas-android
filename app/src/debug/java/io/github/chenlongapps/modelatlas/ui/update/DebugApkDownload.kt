package io.github.chenlongapps.modelatlas.ui.update

import android.content.Context
import android.net.Uri
import io.github.chenlongapps.modelatlas.update.AppRelease
import io.github.chenlongapps.modelatlas.update.verifyDigest
import io.github.chenlongapps.modelatlas.update.publishDebugApk
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class DebugDownload { Idle, Downloading, Verifying, Saved, Invalid, Failed }

/** 在 IO 线程调用。只有与清单匹配且写入完整的文件才出现在系统下载目录。 */
internal suspend fun saveDebugApk(
    context: Context,
    release: AppRelease,
    download: suspend (File) -> Unit,
    onVerifying: () -> Unit,
): Uri {
    val temp = File.createTempFile("debug-update-", ".part", context.cacheDir)
    try {
        download(temp)
        currentCoroutineContext().ensureActive()
        onVerifying()
        verifyDigest(temp, release)
        return publishDebugApk(context, temp, release)
    } finally {
        temp.delete()
    }
}
