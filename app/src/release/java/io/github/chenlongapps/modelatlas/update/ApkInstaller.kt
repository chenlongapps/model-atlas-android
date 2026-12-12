package io.github.chenlongapps.modelatlas.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

class UpdateFileProvider : FileProvider()

internal class ApkInstaller(private val context: Context) {
    fun launch(
        updates: AppUpdateManager,
        requestPermission: ((Intent) -> Unit)?,
        install: (Intent) -> Unit,
    ): Boolean {
        val file = updates.installFile() ?: return false
        return try {
            when {
                authorized() -> {
                    updates.installResult(Stage.ReadyToInstall)
                    install(installIntent(file))
                }
                requestPermission != null -> requestPermission(permissionIntent())
                else -> {
                    updates.installResult(Stage.PermissionDenied)
                    return false
                }
            }
            true
        } catch (_: RuntimeException) {
            updates.installResult(Stage.InstallFailed)
            false
        }
    }

    private fun authorized() = context.packageManager.canRequestPackageInstalls()

    private fun permissionIntent() = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null),
    ).systemOnly()

    private fun installIntent(file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .systemOnly()
    }

    private fun Intent.systemOnly(): Intent {
        val flags = PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY
        val target = context.packageManager.queryIntentActivities(
            this, PackageManager.ResolveInfoFlags.of(flags.toLong()),
        ).first { it.activityInfo.exported }.activityInfo
        return setClassName(target.packageName, target.name)
    }
}
