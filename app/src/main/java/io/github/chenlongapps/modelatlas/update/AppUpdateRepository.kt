package io.github.chenlongapps.modelatlas.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import okhttp3.OkHttpClient

/** 在 IO 调度器首次访问，避免启动时解析包或构建 Retrofit。 */
internal class AppUpdateRepository(
    val directory: () -> File,
    installed: () -> Device,
    provider: (Device) -> UpdateProvider,
    val download: suspend (AppRelease, File, (Long) -> Unit) -> Unit,
    val verify: suspend (File, AppRelease) -> Unit,
) {
    val device by lazy(installed)
    val source by lazy { provider(device) }

    @Inject constructor(@ApplicationContext context: Context, client: OkHttpClient) : this(
        directory = { File(context.cacheDir, "updates") },
        installed = { installedDevice(context) },
        provider = { GitHubProvider(updateClient(client), it) },
        download = { release, file, progress ->
            ApkDownloader(updateClient(client)).download(release, file, progress)
        },
        verify = { file, release ->
            ApkVerifier(context.packageManager, installedDevice(context)).verify(file, release)
        },
    )
}

private fun installedDevice(context: Context): Device {
    val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    return Device(info.packageName, info.longVersionCode, Build.VERSION.SDK_INT,
        Build.SUPPORTED_ABIS.toList(), info.versionName.orEmpty())
}
