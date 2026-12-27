package io.github.chenlongapps.modelatlas.update

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import java.io.File
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import retrofit2.HttpException

internal enum class Stage {
    Idle, Checking, Current, CheckFailed, Available, Downloading, DownloadFailed,
    Verifying, Invalid, Saved, ReadyToInstall, PermissionDenied, InstallFailed,
}

internal enum class CheckError { Network, RateLimit, InvalidMetadata, Service }

internal data class AppUpdateState(
    val current: String = "",
    val stage: Stage = Stage.Idle,
    val release: AppRelease? = null,
    val bytes: Long = 0,
    val badge: Boolean = false,
    val checkError: CheckError? = null,
)

private val lastCheck = longPreferencesKey("update_checked")
private val failedAt = longPreferencesKey("update_failed_at")
private val discovered = stringPreferencesKey("update_release")
private val remindedCode = longPreferencesKey("update_later_code")
private val remindedAt = longPreferencesKey("update_later_at")
internal const val DAY = 86_400_000L
internal fun recent(now: Long, timestamp: Long?) = timestamp != null && now - timestamp in 0 until DAY

/** 仅由主线程接受操作。进程作用域保留在途下载，重启后仅复用重新验证的完整包。 */
@Singleton
internal class AppUpdateManager @Inject constructor(
    private val repository: AppUpdateRepository,
    private val preferences: DataStore<Preferences>,
    private val clock: Clock,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(AppUpdateState())
    val state = mutable.asStateFlow()
    private var started = false
    private var task: Job? = null
    private var manual = false
    private val root by lazy(repository.directory)
    private var reminder: Job? = null

    private fun verified(release: AppRelease) = File(root, "verified/${release.sha256}.apk")

    fun start() {
        if (!started) checkNow(automatic = true)
    }

    fun checkNow(automatic: Boolean = false) {
        if (!automatic) manual = true
        if (task?.isActive == true) return
        started = true
        task = scope.launch {
            val previous = mutable.value
            var restored = previous
            var reminderDelay = DAY
            val result = try {
                val device = withContext(io) { repository.device }
                val prefs = try { preferences.data.first() } catch (_: java.io.IOException) { null }
                val now = clock.millis()
                val reminderTime = prefs?.get(remindedAt)
                if (reminderTime != null && recent(now, reminderTime)) reminderDelay = DAY - (now - reminderTime)
                val cached = prefs?.get(discovered)?.let { raw ->
                    runCatching {
                        Json.decodeFromString<AppRelease>(raw).also {
                            require(it.code > device.code && stableName.matches(it.name) && shaPattern.matches(it.sha256))
                            require(it.size in 1..MAX_APK_BYTES)
                            it.published?.let(Instant::parse)
                        }
                    }.getOrNull()
                }
                fun show(release: AppRelease?) = AppUpdateState(
                    current = device.version,
                    stage = if (release == null) Stage.Current else Stage.Available,
                    release = release,
                    badge = release != null && !(prefs?.get(remindedCode) == release.code && recent(now, prefs[remindedAt])),
                )
                restored = show(previous.release ?: cached).let {
                    if (it.release == null) it.copy(stage = Stage.Idle) else it
                }
                withContext(io) {
                    root.listFiles()?.filter { it.isFile }?.forEach { it.delete() }
                    cleanExcept(restored.release)
                }
                val coolingDown = prefs?.get(failedAt)?.let { now - it in 0 until DAY / 24 }
                    ?: recent(now, prefs?.get(lastCheck))
                if (!manual && coolingDown) {
                    restored
                } else {
                    mutable.value = restored.copy(stage = Stage.Checking)
                    val latest = withContext(io) { repository.source.latest() }
                    save {
                        it[lastCheck] = now
                        it.remove(failedAt)
                        if (latest == null) it.remove(discovered)
                        else it[discovered] = Json.encodeToString(latest)
                    }
                    withContext(io) { cleanExcept(latest) }
                    show(latest)
                }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                save { it[failedAt] = clock.millis() }
                val reason = when (failure) {
                    is HttpException -> if (failure.code() == 429 ||
                        failure.response()?.headers()?.get("X-RateLimit-Remaining") == "0"
                    ) CheckError.RateLimit else CheckError.Service
                    is java.io.IOException -> CheckError.Network
                    is IllegalArgumentException, is NoSuchElementException,
                    is java.time.format.DateTimeParseException -> CheckError.InvalidMetadata
                    else -> null
                }
                if (manual) restored.copy(stage = Stage.CheckFailed, checkError = reason) else restored
            }
            val release = result.release
            if (release != null && !result.badge) scheduleReminder(release, reminderDelay)
            if (release != null && repository.export == null && withContext(io) { verified(release).isFile }) {
                mutable.value = result.copy(stage = Stage.Verifying)
                verify(release, verified(release))
            } else {
                mutable.value = result
            }
        }
    }

    private fun cleanExcept(release: AppRelease?) {
        val keep = release?.let(::verified)
        File(root, "verified").listFiles()?.filter { it != keep }?.forEach { it.delete() }
    }

    private suspend fun save(edit: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        try {
            preferences.edit { edit(it) }
        } catch (_: java.io.IOException) {
            // 存储不可写时仍可手动更新。
        }
    }

    fun later() {
        val release = mutable.value.release ?: return
        mutable.update { it.copy(badge = false) }
        scope.launch {
            save {
                it[remindedCode] = release.code
                it[remindedAt] = clock.millis()
            }
        }
        scheduleReminder(release, DAY)
    }

    private fun scheduleReminder(release: AppRelease, remaining: Long) {
        reminder?.cancel()
        reminder = scope.launch {
            delay(remaining)
            mutable.update { if (it.release == release) it.copy(badge = true) else it }
        }
    }

    fun download() {
        val release = mutable.value.release ?: return
        if (task?.isActive == true || mutable.value.stage !in setOf(
                Stage.Available, Stage.DownloadFailed, Stage.Invalid, Stage.CheckFailed,
            )
        ) return
        mutable.update { it.copy(stage = Stage.Downloading, bytes = 0) }
        task = scope.launch {
            var temp: File? = null
            try {
                withContext(io) {
                    root.mkdirs()
                    val file = File.createTempFile("download", ".apk", root)
                    temp = file
                    val job = currentCoroutineContext().job
                    repository.download(release, file) { count ->
                        mutable.update { if (job.isActive) it.copy(bytes = count) else it }
                    }
                }
                mutable.update { it.copy(stage = Stage.Verifying) }
                verify(release, requireNotNull(temp))
            } catch (_: CancellationException) {
                mutable.update { it.copy(stage = Stage.Available, bytes = 0) }
            } catch (_: Exception) {
                mutable.update { it.copy(stage = Stage.DownloadFailed) }
            } finally {
                withContext(NonCancellable + io) { temp?.delete() }
            }
        }
    }

    fun cancel() {
        if (mutable.value.stage == Stage.Downloading) task?.cancel()
    }

    private suspend fun verify(release: AppRelease, file: File) {
        try {
            withContext(io) {
                repository.verify(file, release)
                if (repository.export != null) return@withContext
                val target = verified(release)
                if (target != file) {
                    target.parentFile!!.mkdirs()
                    check(file.setReadOnly() && file.renameTo(target))
                }
            }
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            withContext(io) { file.delete() }
            mutable.update { it.copy(stage = Stage.Invalid) }
            return
        }
        val export = repository.export
        if (export != null) withContext(io) { export(file, release) }
        mutable.update { it.copy(stage = if (export == null) Stage.ReadyToInstall else Stage.Saved) }
    }

    fun installFile(): File? {
        val current = mutable.value
        if (current.stage !in setOf(Stage.ReadyToInstall, Stage.InstallFailed, Stage.PermissionDenied)) return null
        val file = verified(current.release ?: return null)
        if (file.isFile && file.length() == current.release.size) return file
        mutable.update { it.copy(stage = Stage.Invalid) }
        return null
    }

    fun installResult(stage: Stage) {
        require(stage in setOf(Stage.ReadyToInstall, Stage.InstallFailed, Stage.PermissionDenied))
        if (installFile() != null) mutable.update { it.copy(stage = stage) }
    }
}
