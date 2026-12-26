package com.chencohensolution.journal.work

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.chencohensolution.journal.MainActivity
import com.chencohensolution.journal.R
import com.chencohensolution.journal.ui.library.JournalCast
import com.chencohensolution.journal.update.AppRelease
import com.chencohensolution.journal.update.AppUpdate
import com.chencohensolution.journal.update.ConfirmBy
import com.chencohensolution.journal.update.InstallerStatus
import com.chencohensolution.journal.update.UnattendedStep
import com.chencohensolution.journal.update.UpdateMachine
import com.chencohensolution.journal.update.UpdateState
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The app updating itself from the repository's GitHub releases (asked Dec 26, 2026; docs/releases.md, "Updates on the
 * phone"), copied from the Talk app. Every push to main that changes the app makes a release; the phone looks for it
 * each hour and when the app comes to the screen, downloads the APK, checks its SHA-256, that it is this app, newer
 * and signed with the same key, and installs it with [PackageInstaller] when Journal isn't in use. Android asks once
 * per phone to turn on "Install unknown apps" for Journal; after that an update needs no tap.
 *
 * Only the release build does it (`R.bool.self_update`): the others are signed with another key.
 */
object AppUpdates {
    private const val TAG = "AppUpdates"
    private const val LATEST = "https://api.github.com/repos/chencohensolutions/journal-client-kmp/releases/latest"
    private const val PREFS = "app_updates"
    private const val KEY_LAST_CHECK = "last_check"
    private const val KEY_NOTIFIED = "notified_version"
    private const val KEY_AUTOMATIC = "install_automatically"

    /** The version being installed: "Journal updated to …" once Android has replaced the app. */
    private const val KEY_INSTALLING = "installing_version"

    /** The version an install in the background ended without installing (UpdateMachine.unattended). */
    private const val KEY_REFUSED = "refused_version"
    private const val HOURLY_WORK = "app-update-hourly"
    private const val INSTALL_WORK = "app-update-install"
    private const val CHANNEL = "app_updates"
    private const val AVAILABLE_ID = 1101
    private const val UPDATED_ID = 1102

    /** The notification's tap: [MainActivity] calls [updateFromNotification]. */
    const val ACTION_UPDATE = "com.chencohensolution.journal.UPDATE"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Latest(0))
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _automatic = MutableStateFlow(true)

    /** Settings › App updates › Install updates automatically; on unless turned off. */
    val automatic: StateFlow<Boolean> = _automatic.asStateFlow()

    /** When this run of the app last asked GitHub. */
    private var lastLook = 0L

    /** The install under way was started by [UpdateWorker], with nobody looking: Android's screen isn't opened over them. */
    @Volatile
    private var unattended = false

    fun selfUpdating(context: Context): Boolean = context.resources.getBoolean(R.bool.self_update)

    fun setAutomatic(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTOMATIC, on).apply()
        _automatic.value = on
        if (on && _state.value is UpdateState.Available) installSoon(context)
    }

    /** The app came to the screen: looks for a release, and goes on with an update that waited for Android's permission. */
    fun cameToFront(context: Context) {
        if (!selfUpdating(context)) return
        val app = context.applicationContext
        load(app)
        lookHourly(app)
        val waiting = _state.value as? UpdateState.NeedsPermission
        if (waiting != null) {
            if (app.packageManager.canRequestPackageInstalls()) update(app, waiting.release)
            return
        }
        if (UpdateMachine.lookNow(_state.value, lastLook, System.currentTimeMillis())) check(app)
    }

    /** Looks for a release now (Settings, or the app came to the screen). One found installs once the app is left. */
    fun check(context: Context, then: (AppRelease?) -> Unit = {}) {
        val app = context.applicationContext
        if (!selfUpdating(app) || UpdateMachine.busy(_state.value)) return
        val before = _state.value
        _state.value = UpdateState.Checking
        scope.launch {
            val offer = try {
                val found = findOffer(app)
                _state.value = UpdateMachine.checked(found, System.currentTimeMillis())
                found
            } catch (e: Exception) {
                Log.w(TAG, "looking for a release", e)
                _state.value = UpdateMachine.checkFailed(before, app.getString(R.string.update_failed_check))
                null
            }
            if (offer != null && _automatic.value) installSoon(app)
            then(offer)
        }
    }

    /** Update tapped: downloads and installs [release], or opens Android's "Install unknown apps" for Journal first. */
    fun update(context: Context, release: AppRelease) {
        val app = context.applicationContext
        if (!selfUpdating(app) || UpdateMachine.busy(_state.value)) return
        _state.value = UpdateMachine.update(release, app.packageManager.canRequestPackageInstalls())
        if (_state.value is UpdateState.NeedsPermission) {
            app.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        unattended = false
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { download(app, release) }
                _state.value = UpdateState.Installing(release)
                withContext(Dispatchers.IO) { install(app, file, release) }
            } catch (e: Exception) {
                Log.w(TAG, "updating to ${release.version}", e)
                _state.value = UpdateState.Failed(e.message ?: app.getString(R.string.update_failed_install), release)
            }
        }
    }

    /** The notification's tap: updates to what is offered, or looks again first. */
    fun updateFromNotification(context: Context) {
        val app = context.applicationContext
        if (!selfUpdating(app)) return
        notifications(app).cancel(AVAILABLE_ID)
        val offered = (_state.value as? UpdateState.Available)?.release
        if (offered != null) update(app, offered) else check(app) { if (it != null) update(app, it) }
    }

    /** [UpdateWorker]'s run: false to try again later. */
    internal suspend fun installUnattended(app: Context): Boolean {
        if (!selfUpdating(app)) return true
        load(app)
        val offer = findOffer(app)
        val busy = UpdateMachine.busy(_state.value)
        val refused = prefs(app).getString(KEY_REFUSED, null)
        when (UpdateMachine.unattended(_automatic.value, offer, refused, app.packageManager.canRequestPackageInstalls(), busy, inUse(app))) {
            UnattendedStep.NOTHING -> return true
            UnattendedStep.NOTIFY_ONCE -> {
                notifyOnce(app, offer!!)
                return true
            }
            UnattendedStep.LATER -> {
                Log.i(TAG, "${offer!!.version} waits: Journal is in use")
                return false
            }
            UnattendedStep.DOWNLOAD -> {}
        }
        offer!!
        _state.value = UpdateState.Downloading(offer, 0)
        try {
            val file = withContext(Dispatchers.IO) { download(app, offer) }
            if (inUse(app)) {
                _state.value = UpdateState.Available(offer)
                return false
            }
            unattended = true
            _state.value = UpdateState.Installing(offer)
            withContext(Dispatchers.IO) { install(app, file, offer) }
        } catch (e: Exception) {
            _state.value = UpdateState.Available(offer)
            throw e
        }
        return true
    }

    /** Installing restarts the app: not while it is on screen, backing up, freeing up space or casting. */
    private suspend fun inUse(app: Context): Boolean {
        val process = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(process)
        if (process.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return true
        if (withContext(Dispatchers.Main) { JournalCast.casting() }) return true
        return withContext(Dispatchers.IO) {
            val work = WorkManager.getInstance(app)
            listOf(BackupWorker::class.java, FreeUpWorker::class.java).any { worker ->
                work.getWorkInfosByTag(worker.name).get().any { it.state == WorkInfo.State.RUNNING }
            }
        }
    }

    private fun load(app: Context) {
        _automatic.value = prefs(app).getBoolean(KEY_AUTOMATIC, true)
        if (_state.value == UpdateState.Latest(0)) _state.value = UpdateState.Latest(prefs(app).getLong(KEY_LAST_CHECK, 0))
    }

    /** The hourly look; also with automatic updates off, for the notification. */
    fun lookHourly(app: Context) {
        val request = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.HOURS)
            .setConstraints(constraints())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 5, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(app).enqueueUniquePeriodicWork(HOURLY_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** A release was found with the app open: installs it a little after the app is left. */
    private fun installSoon(app: Context) {
        val request = OneTimeWorkRequestBuilder<UpdateWorker>()
            .setConstraints(constraints())
            .setInitialDelay(1, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 2, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(INSTALL_WORK, ExistingWorkPolicy.KEEP, request)
    }

    /** By itself only on Wi-Fi (an APK is about 36 MB); a tap on Update uses any network. */
    private fun constraints() = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.UNMETERED)
        .setRequiresBatteryNotLow(true)
        .build()

    /** GitHub's latest release, when it is newer than this app. */
    private suspend fun findOffer(app: Context): AppRelease? = withContext(Dispatchers.IO) {
        val connection = open(LATEST, "application/vnd.github+json")
        val body = try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val offer = AppUpdate.offer(body, packageInfo(app).longVersionCode)
        lastLook = System.currentTimeMillis()
        prefs(app).edit().putLong(KEY_LAST_CHECK, lastLook).apply()
        if (offer != null) Log.i(TAG, "release ${offer.version} is newer")
        offer
    }

    private fun download(app: Context, release: AppRelease): File {
        val folder = File(app.cacheDir, "updates").apply { mkdirs() }
        val file = File(folder, "journal-${release.version}.apk")
        // Downloaded already by a run that found the app in use.
        if (file.exists() && sha256(file) == release.sha256) return file
        folder.listFiles()?.forEach { it.delete() }
        val connection = open(release.apkUrl, "application/octet-stream")
        try {
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: release.size
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var shown = 0
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        val percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
                        if (percent != shown) {
                            shown = percent
                            _state.value = UpdateState.Downloading(release, percent)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (sha256(file) != release.sha256) {
            file.delete()
            error(app.getString(R.string.update_failed_checksum))
        }
        // The same app, newer, and signed with the same key: Android would refuse it otherwise.
        val downloaded = app.packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
        val own = packageInfo(app, PackageManager.GET_SIGNING_CERTIFICATES)
        if (downloaded == null || downloaded.packageName != app.packageName ||
            downloaded.longVersionCode <= own.longVersionCode || signers(downloaded) != signers(own)
        ) {
            file.delete()
            error(app.getString(R.string.update_failed_signature))
        }
        return file
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun signers(info: PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()

    private fun install(app: Context, file: File, release: AppRelease) {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(file.length())
            // No confirmation: Android allows it to an app updating itself that holds UPDATE_PACKAGES_WITHOUT_USER_ACTION.
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            setPackageSource(PackageInstaller.PACKAGE_SOURCE_OTHER)
            // Journal keeps its own updates, so no store takes them over.
            setRequestUpdateOwnership(true)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("journal.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val answer = PendingIntent.getBroadcast(
                app, id, Intent(app, UpdateInstallReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            // Written at once: a successful install ends this process.
            prefs(app).edit().putString(KEY_INSTALLING, release.version).commit()
            session.commit(answer.intentSender)
        }
        Log.i(TAG, "installing ${release.version}")
    }

    /** Android's answer to an install: its confirm screen to show, or how it ended (a success restarts the app). */
    internal fun installed(context: Context, intent: Intent) {
        val code = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val status = when (code) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> InstallerStatus.NEEDS_USER
            PackageInstaller.STATUS_SUCCESS -> InstallerStatus.SUCCESS
            PackageInstaller.STATUS_FAILURE_ABORTED -> InstallerStatus.ABORTED
            else -> InstallerStatus.FAILED
        }
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Log.i(TAG, "installer: $status ($code) ${message.orEmpty()}")
        if (status == InstallerStatus.ABORTED || status == InstallerStatus.FAILED) {
            val version = prefs(context).getString(KEY_INSTALLING, null)
            prefs(context).edit().remove(KEY_INSTALLING).apply { if (unattended) putString(KEY_REFUSED, version) }.apply()
        }
        val release = (_state.value as? UpdateState.Installing)?.release
        val (next, confirmBy) = UpdateMachine.installed(_state.value, status, unattended, message ?: context.getString(R.string.update_failed_install))
        if (next != null) _state.value = next
        val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) ?: return
        when (confirmBy) {
            ConfirmBy.SCREEN -> context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ConfirmBy.NOTIFICATION -> notifyAvailable(
                context, release!!,
                PendingIntent.getActivity(context, AVAILABLE_ID, confirm, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
            ConfirmBy.NONE -> {}
        }
    }

    /** Android replaced the app: after an update it installed itself, says so. One installed by hand shows nothing. */
    internal fun replaced(context: Context) {
        if (!selfUpdating(context)) return
        lookHourly(context.applicationContext)
        val version = prefs(context).getString(KEY_INSTALLING, null) ?: return
        prefs(context).edit().remove(KEY_INSTALLING).apply()
        File(context.cacheDir, "updates").deleteRecursively()
        notifications(context).cancel(AVAILABLE_ID)
        notify(
            context, UPDATED_ID, context.getString(R.string.update_done, version), null,
            PendingIntent.getActivity(context, UPDATED_ID, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
        )
    }

    private fun notifyOnce(app: Context, offer: AppRelease) {
        if (prefs(app).getString(KEY_NOTIFIED, null) == offer.version) return
        prefs(app).edit().putString(KEY_NOTIFIED, offer.version).apply()
        val update = Intent(app, MainActivity::class.java).setAction(ACTION_UPDATE)
        notifyAvailable(app, offer, PendingIntent.getActivity(app, AVAILABLE_ID, update, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    private fun notifyAvailable(context: Context, release: AppRelease, tap: PendingIntent) = notify(
        context, AVAILABLE_ID, context.getString(R.string.update_available, release.version), context.getString(R.string.update_tap), tap,
    )

    private fun notify(context: Context, id: Int, title: String, text: String?, tap: PendingIntent) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        notifications(context).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.update_title), NotificationManager.IMPORTANCE_LOW),
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        notifications(context).notify(id, notification)
    }

    private fun notifications(context: Context) = context.getSystemService(NotificationManager::class.java)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun packageInfo(context: Context, flags: Int = 0): PackageInfo =
        context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))

    private fun open(url: String, accept: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("Accept", accept)
        setRequestProperty("User-Agent", "Journal-Android")
        if (responseCode !in 200..299) {
            disconnect()
            error("HTTP $responseCode")
        }
    }
}

/** Android's answers to an update's install ([AppUpdates]). */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = AppUpdates.installed(context, intent)
}

/** The app was replaced by another version of itself ([AppUpdates]). */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) AppUpdates.replaced(context)
    }
}

/** Looks for a release and installs it when Journal isn't in use ([AppUpdates]). */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        if (AppUpdates.installUnattended(applicationContext)) Result.success() else Result.retry()
    } catch (e: Exception) {
        // The next hourly run tries again.
        Log.w("AppUpdates", "updating in the background", e)
        Result.success()
    }
}
