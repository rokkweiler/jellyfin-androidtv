package org.jellyfin.androidtv.ui.settings.screen

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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

private const val UPDATE_REPO = "rokkweiler/jellyfin-androidtv"
private const val APK_NAME = "jellyfin-audio-sync.apk"
private const val MAX_APK_SIZE = 150L * 1024 * 1024

private data class SyncRelease(val version: Int, val url: String)

@Composable
internal fun AudioSyncUpdateButton() {
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Installed: " + BuildConfig.VERSION_NAME) }
    var pendingApk by remember { mutableStateOf<File?>(null) }

    fun install(file: File) {
        if (activity == null || activity.isFinishing) return
        try {
            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".updates", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(intent)
            pendingApk = null
            status = "Confirm the update in Android's installer."
        } catch (e: Exception) {
            status = "Could not open the installer."
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val file = pendingApk
        if (file != null && activity != null && Build.VERSION.SDK_INT >= 26 &&
            activity.packageManager.canRequestPackageInstalls()) {
            install(file)
        } else {
            status = "Allow installs from Jellyfin Audio Sync to update."
        }
    }

    fun requestInstall(file: File) {
        if (activity == null || activity.isFinishing) return
        pendingApk = file
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            try {
                permissionLauncher.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.packageName)))
            } catch (e: Exception) {
                status = "Enable installs from this app in Android settings, then check again."
            }
        } else install(file)
    }

    ListButton(
        leadingContent = { Icon(painterResource(R.drawable.ic_upload), contentDescription = null) },
        headingContent = { Text("Check for updates") },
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
                        } else if (activity.isFinishing || activity.isDestroyed) {
                            busy = false
                        } else {
                            status = "Update available."
                            AlertDialog.Builder(activity)
                                .setTitle("Update available")
                                .setMessage("Install the new Jellyfin Audio Sync build? Your settings and login will be kept.")
                                .setNegativeButton("Later") { _, _ -> busy = false }
                                .setOnCancelListener { busy = false }
                                .setPositiveButton("Download") { _, _ ->
                                    status = "Downloading and verifying…"
                                    scope.launch {
                                        try {
                                            val apk = withContext(Dispatchers.IO) { downloadAndVerify(activity, release) }
                                            requestInstall(apk)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            status = "Update rejected: " + (e.message ?: e.javaClass.simpleName)
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }.show()
                        }
                    } catch (e: CancellationException) {
                        busy = false
                        throw e
                    } catch (e: Exception) {
                        status = "Update check failed: " + (e.message ?: e.javaClass.simpleName)
                        busy = false
                    }
                }
            }
        },
    )
}

private fun findUpdate(): SyncRelease? {
    val connection = connect("https://api.github.com/repos/$UPDATE_REPO/releases/latest")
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
        val target = File(dir, APK_NAME)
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

private fun connect(address: String): HttpURLConnection {
    var url = URL(address)
    repeat(6) {
        if (url.protocol != "https" || url.host !in setOf(
                "api.github.com", "github.com", "release-assets.githubusercontent.com",
                "objects.githubusercontent.com", "github-releases.githubusercontent.com"
            ) || url.userInfo != null) throw IOException("Untrusted download host")
        val connection = url.openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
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
