package org.jellyfin.androidtv.ui.settings.screen

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

private const val UPDATE_REPO = "rokkweiler/jellyfin-androidtv"
private const val APK_NAME = "jellyfin-audio-sync.apk"
private const val MAX_APK_SIZE = 150L * 1024 * 1024

private data class SyncRelease(val version: Int, val url: String)

private const val UPDATE_PREFS = "audio_sync_updates"
private const val AUTO_UPDATE = "auto_update"
private const val LAST_CHECK = "last_auto_check"
private const val CHECK_INTERVAL_MS = 15 * 60 * 1000L
private const val INSTALL_ACTION = "org.jellyfin.androidtv.audiosync.INSTALL_RESULT"

private fun preferences(context: Context) = context.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE)

private fun Activity.isReadyForUpdate(): Boolean =
    !isFinishing && !isDestroyed &&
        (this as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true

private fun Activity.openLegacyInstaller(file: File) {
    val uri = FileProvider.getUriForFile(this, packageName + ".updates", file)
    startActivity(Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    })
}

private enum class InstallResult { SUCCESS, CONFIRMATION_REQUIRED, CANCELLED }

/**
 * Private, explicit callback for our own PackageInstaller sessions. It is not
 * exported; only the system-held PendingIntent can deliver the install result.
 */
class AudioSyncInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != INSTALL_ACTION) return
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val receiver = callbacks[id]
        if (receiver != null) {
            receiver.trySend(intent)
        } else if (id >= 0 && intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE) ==
            PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // The initiating screen/process is gone. Do not pop up unsolicited confirmation.
            runCatching { context.packageManager.packageInstaller.abandonSession(id) }
        }
    }

    companion object {
        internal val callbacks = ConcurrentHashMap<Int, Channel<Intent>>()
    }
}

/** Stage only an already-verified self-update; Android additionally verifies the APK on commit. */
private suspend fun installWithSession(
    activity: Activity,
    file: File,
    allowConfirmation: Boolean,
): InstallResult {
    check(Build.VERSION.SDK_INT >= 31)
    if (!activity.isReadyForUpdate()) return InstallResult.CANCELLED
    val installer = activity.packageManager.packageInstaller
    if (installer.mySessions.any { it.appPackageName == activity.packageName }) {
        throw IOException("An update is already in progress. Try again shortly.")
    }
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(activity.packageName)
        setSize(file.length())
        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
    }
    val id = installer.createSession(params)
    val results = Channel<Intent>(Channel.UNLIMITED)
    AudioSyncInstallReceiver.callbacks[id] = results
    var callback: PendingIntent? = null
    var completed = false
    try {
        // Copy outside the UI thread. Keep the session uncommitted until staging ends.
        withContext(Dispatchers.IO) {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { output ->
                    file.inputStream().use { input -> input.copyTo(output) }
                    session.fsync(output)
                }
            }
        }
        if (!activity.isReadyForUpdate()) return InstallResult.CANCELLED
        val intent = Intent(activity, AudioSyncInstallReceiver::class.java).apply {
            action = INSTALL_ACTION
        }
        // A mutable, explicit PendingIntent is required by Android 15+ so the
        // installer can add EXTRA_STATUS and the optional confirmation intent.
        val pending = PendingIntent.getBroadcast(activity, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        callback = pending
        installer.openSession(id).use { session -> session.commit(pending.intentSender) }

        val result = withTimeoutOrNull(if (allowConfirmation) 180_000L else 60_000L) {
            var finalResult: InstallResult? = null
            while (finalResult == null) {
                val response = results.receive()
                when (response.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        if (!allowConfirmation || !activity.isReadyForUpdate()) {
                            finalResult = InstallResult.CONFIRMATION_REQUIRED
                        } else {
                            @Suppress("DEPRECATION")
                            val confirmation = if (Build.VERSION.SDK_INT >= 33)
                                response.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                            else response.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                            if (confirmation == null) throw IOException("Android did not provide an installer confirmation")
                            activity.startActivity(confirmation)
                        }
                    }
                    PackageInstaller.STATUS_SUCCESS -> {
                        completed = true
                        finalResult = InstallResult.SUCCESS
                    }
                    PackageInstaller.STATUS_FAILURE_ABORTED -> {
                        completed = true
                        finalResult = InstallResult.CANCELLED
                    }
                    else -> {
                        completed = true
                        throw IOException(response.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                            ?: "Android could not install the update")
                    }
                }
            }
            finalResult
        } ?: throw IOException("Install timed out. Please check again.")
        return result
    } finally {
        if (!completed) runCatching { installer.abandonSession(id) }
        AudioSyncInstallReceiver.callbacks.remove(id)
        results.close()
        callback?.cancel()
    }
}

@Composable
internal fun AudioSyncUpdateButton() {
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Installed: " + BuildConfig.VERSION_NAME) }
    var pendingApk by remember { mutableStateOf<File?>(null) }

    fun install(file: File) {
        if (activity == null || activity.isFinishing) {
            busy = false
            return
        }
        pendingApk = null
        status = "Installing update…"
        scope.launch {
            try {
                if (Build.VERSION.SDK_INT >= 31) {
                    status = when (installWithSession(activity, file, allowConfirmation = true)) {
                        InstallResult.SUCCESS -> "Updated. Reopen Jellyfin if it closes."
                        InstallResult.CONFIRMATION_REQUIRED -> "Android requires confirmation. Check again."
                        InstallResult.CANCELLED -> "Update cancelled."
                    }
                } else {
                    activity.openLegacyInstaller(file)
                    status = "Confirm the update in Android's installer."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "Install failed: " + (e.message ?: e.javaClass.simpleName)
            } finally {
                busy = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val file = pendingApk
        pendingApk = null
        if (file != null && activity != null && Build.VERSION.SDK_INT >= 26 &&
            activity.packageManager.canRequestPackageInstalls()) {
            install(file)
        } else {
            status = "Allow installs from Jellyfin Audio Sync to update."
            busy = false
        }
    }

    fun requestInstall(file: File) {
        if (activity == null || activity.isFinishing) {
            busy = false
            return
        }
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            pendingApk = file
            try {
                permissionLauncher.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.packageName)))
            } catch (e: Exception) {
                pendingApk = null
                status = "Enable installs from this app in Android settings, then check again."
                busy = false
            }
        } else install(file)
    }

    ListButton(
        leadingContent = { Icon(painterResource(R.drawable.ic_upload), contentDescription = null) },
        headingContent = { Text("Check & install update") },
        captionContent = { Text(status) },
        onClick = {
            if (!busy && activity != null) {
                busy = true
                status = "Checking for updates…"
                scope.launch {
                    try {
                        val release = withContext(Dispatchers.IO) { findUpdate() }
                        if (release == null) {
                            status = "You're up to date (" + BuildConfig.VERSION_NAME + ")."
                            busy = false
                        } else {
                            status = "Downloading and verifying…"
                            val apk = withContext(Dispatchers.IO) { downloadAndVerify(activity, release) }
                            requestInstall(apk)
                        }
                    } catch (e: CancellationException) {
                        busy = false
                        throw e
                    } catch (e: Exception) {
                        status = "Update failed: " + (e.message ?: e.javaClass.simpleName)
                        busy = false
                    }
                }
            }
        },
    )
}

@Composable
internal fun AudioSyncAutoUpdateButton() {
    val activity = LocalActivity.current ?: return
    if (Build.VERSION.SDK_INT < 31) return
    val prefs = preferences(activity)
    var enabled by remember { mutableStateOf(prefs.getBoolean(AUTO_UPDATE, false)) }
    ListButton(
        headingContent = { Text("Automatic updates") },
        captionContent = {
            Text(if (enabled) "On · Install at app launch when Android allows" else "Off · Check and install manually")
        },
        onClick = {
            enabled = !enabled
            prefs.edit().putBoolean(AUTO_UPDATE, enabled).remove(LAST_CHECK).apply()
            if (enabled && !activity.packageManager.canRequestPackageInstalls()) {
                Toast.makeText(activity, "Allow installs via Check & install update first.", Toast.LENGTH_LONG).show()
            }
        },
    )
}

/** Only called during a normal cold launch, before entering the browsing/player UI. */
internal suspend fun checkAutomaticUpdateAtStartup(activity: Activity) {
    if (Build.VERSION.SDK_INT < 31 || !activity.isReadyForUpdate()) return
    val prefs = preferences(activity)
    if (!prefs.getBoolean(AUTO_UPDATE, false) || !activity.packageManager.canRequestPackageInstalls()) return
    val now = System.currentTimeMillis()
    val since = now - prefs.getLong(LAST_CHECK, 0L)
    if (since in 0L until CHECK_INTERVAL_MS) return
    prefs.edit().putLong(LAST_CHECK, now).apply()
    try {
        val release = withContext(Dispatchers.IO) { findUpdate(4000, 5000) } ?: return
        if (!activity.isReadyForUpdate()) return
        Toast.makeText(activity, "Downloading Jellyfin update…", Toast.LENGTH_LONG).show()
        val apk = withContext(Dispatchers.IO) { downloadAndVerify(activity, release) }
        if (!activity.isReadyForUpdate() || !prefs.getBoolean(AUTO_UPDATE, false)) return
        when (installWithSession(activity, apk, allowConfirmation = false)) {
            InstallResult.CONFIRMATION_REQUIRED ->
                Toast.makeText(activity, "Update ready. Confirm it under Settings · Check & install update.", Toast.LENGTH_LONG).show()
            InstallResult.SUCCESS ->
                Toast.makeText(activity, "Jellyfin updated. Reopen the app if it closes.", Toast.LENGTH_LONG).show()
            InstallResult.CANCELLED -> Unit
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // An unavailable update server or denied auto-install must never prevent normal startup.
    }
}

private fun findUpdate(connectTimeout: Int = 15000, readTimeout: Int = 30000): SyncRelease? {
    val connection = connect("https://api.github.com/repos/$UPDATE_REPO/releases/latest", connectTimeout, readTimeout)
    try {
        if (connection.responseCode == 404) return null
        if (connection.responseCode != 200) throw IOException("GitHub HTTP " + connection.responseCode)
        val buffer = ByteArrayOutputStream()
        connection.inputStream.use { copyLimited(it, buffer, 1024 * 1024L) }
        val json = JSONObject(buffer.toString("UTF-8"))
        val tag = json.getString("tag_name")
        val version = tag.removePrefix("audio-sync-v").toIntOrNull()
            ?: throw IOException("Unrecognised update tag")
        if (tag != "audio-sync-v$version" || version <= 0) throw IOException("Invalid update tag")
        if (version <= BuildConfig.VERSION_CODE) return null
        val expected = "https://github.com/$UPDATE_REPO/releases/download/$tag/$APK_NAME"
        val assets = json.getJSONArray("assets")
        for (index in 0 until assets.length()) {
            val asset = assets.getJSONObject(index)
            if (asset.getString("name") == APK_NAME && asset.getString("browser_download_url") == expected) {
                return SyncRelease(version, expected)
            }
        }
        throw IOException("Missing expected APK")
    } finally {
        connection.disconnect()
    }
}

private fun downloadAndVerify(context: Context, release: SyncRelease): File {
    val dir = File(context.cacheDir, "updates")
    if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create update directory")
    val target = File(dir, APK_NAME)
    // Reuse a verified download if Android previously required approval.
    if (target.isFile && target.length() in 1L..MAX_APK_SIZE) {
        if (runCatching { verifyApk(context, target, release.version) }.isSuccess) return target
        target.delete()
    }
    val partial = File.createTempFile("update-", ".apk", dir)
    try {
        val connection = connect(release.url)
        try {
            if (connection.responseCode != 200) throw IOException("Download HTTP " + connection.responseCode)
            if (connection.contentLengthLong > MAX_APK_SIZE) throw IOException("APK too large")
            connection.inputStream.use { input ->
                partial.outputStream().use { output -> copyLimited(input, output, MAX_APK_SIZE) }
            }
        } finally {
            connection.disconnect()
        }
        verifyApk(context, partial, release.version)
        // Replace any stale cached APK only after verification.
        if (target.exists() && !target.delete()) throw IOException("Cannot replace old APK")
        if (!partial.renameTo(target)) throw IOException("Cannot save verified APK")
        return target
    } finally {
        if (partial.exists()) partial.delete()
    }
}

@Suppress("DEPRECATION")
private fun verifyApk(context: Context, apk: File, expectedVersion: Int) {
    val pm = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val installed = pm.getPackageInfo(context.packageName, flags)
    val candidate = pm.getPackageArchiveInfo(apk.absolutePath, flags)
        ?: throw IOException("Invalid APK")
    fun signers(info: PackageInfo): Set<Signature> =
        if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        else info.signatures?.toSet().orEmpty()
    val installedVersion = if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode else installed.versionCode.toLong()
    val candidateVersion = if (Build.VERSION.SDK_INT >= 28) candidate.longVersionCode else candidate.versionCode.toLong()
    val trusted = signers(installed)
    if (candidate.packageName != context.packageName ||
        candidateVersion != expectedVersion.toLong() ||
        candidateVersion <= installedVersion ||
        trusted.isEmpty() || signers(candidate) != trusted) {
        throw IOException("APK package, version or signature mismatch")
    }
}

private fun connect(address: String, connectTimeout: Int = 15000, readTimeout: Int = 30000): HttpURLConnection {
    var url = URL(address)
    repeat(6) {
        if (url.protocol != "https" || url.host !in setOf(
                "api.github.com", "github.com", "release-assets.githubusercontent.com",
                "objects.githubusercontent.com", "github-releases.githubusercontent.com"
            ) || url.userInfo != null) throw IOException("Untrusted download host")
        val connection = url.openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = connectTimeout
        connection.readTimeout = readTimeout
        connection.setRequestProperty("User-Agent", "JellyfinAudioSync-Android")
        if (connection.responseCode in listOf(301, 302, 303, 307, 308)) {
            val location = connection.getHeaderField("Location")
            connection.disconnect()
            if (location == null) throw IOException("Missing redirect")
            url = URL(url, location)
        } else return connection
    }
    throw IOException("Too many redirects")
}

private fun copyLimited(input: InputStream, output: OutputStream, max: Long) {
    val buffer = ByteArray(16384)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > max) throw IOException("Download too large")
        output.write(buffer, 0, read)
    }
}
