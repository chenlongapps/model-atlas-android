package io.github.chenlongapps.modelatlas.ui.update

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import io.github.chenlongapps.modelatlas.update.AppRelease
import io.github.chenlongapps.modelatlas.update.verifyDigest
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
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "ModelAtlas-v${release.name}.apk")
            put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { output ->
                temp.inputStream().use { input -> check(input.copyTo(output) == release.size) }
            }
            currentCoroutineContext().ensureActive()
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) == 1)
            return uri
        } catch (failure: Exception) {
            resolver.delete(uri, null, null)
            throw failure
        }
    } finally {
        temp.delete()
    }
}
