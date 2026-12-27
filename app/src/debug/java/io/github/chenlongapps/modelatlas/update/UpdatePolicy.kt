package io.github.chenlongapps.modelatlas.update

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun Device.updateTarget() = copy(packageName = packageName.removeSuffix(".debug"))

internal fun updateVerifier(context: Context): suspend (File, AppRelease) -> Unit = ::verifyDigest

internal fun updateExport(context: Context): suspend (File, AppRelease) -> Unit = { file, release ->
    publishDebugApk(context, file, release)
}

internal suspend fun publishDebugApk(context: Context, file: File, release: AppRelease): Uri {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "ModelAtlas-v${release.name}.apk")
        put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
    try {
        checkNotNull(resolver.openOutputStream(uri)).use { output ->
            file.inputStream().use { input -> check(input.copyTo(output) == release.size) }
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
}
