package org.jellyfin.androidtv.ui.settings.screen

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.integration.starr.StarrClient
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

private fun editValue(context: Context, title: String, value: String, password: Boolean, done: (String) -> Unit) {
    val input = EditText(context).apply {
        setSingleLine(true)
        inputType = InputType.TYPE_CLASS_TEXT or
            (if (password) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_VARIATION_URI)
        setText(value)
        setSelection(text.length)
        if (!password) hint = "http://NAS-IP:8787"
    }
    val pad = (20 * context.resources.displayMetrics.density).toInt()
    val container = FrameLayout(context).apply {
        setPadding(pad, 0, pad, 0)
        addView(input, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
    }
    val dialog = AlertDialog.Builder(context).setTitle(title).setView(container)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(android.R.string.ok) { _, _ -> done(input.text.toString()) }.create()
    input.requestFocus()
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    dialog.show()
}

@Composable
fun SettingsStarrScreen() {
    val context = LocalContext.current
    val session by koinInject<SessionRepository>().currentSession.collectAsState()
    val profile = StarrClient.profile(session)
    val coroutine = rememberCoroutineScope()
    var address by remember(profile) { mutableStateOf("") }
    var code by remember(profile) { mutableStateOf("") }
    var connected by remember(profile) { mutableStateOf(false) }
    var busy by remember(profile) { mutableStateOf(false) }
    var status by remember(profile) { mutableStateOf("") }

    LaunchedEffect(profile) {
        val saved = profile?.let { StarrClient.load(context, it) }
        address = saved?.address.orEmpty()
        code = saved?.code.orEmpty()
        connected = saved != null
        status = if (connected) "Saved connection" else "Generate a code in Starr → Settings → Jellyfin ratings API."
    }
    SettingsColumn {
        item {
            ListSection(
                overlineContent = { Text("SETTINGS") },
                headingContent = { Text("Starr") },
                captionContent = { Text("Personal film ratings and predictions. Connect directly to Starr.") },
            )
        }
        item {
            ListButton(
                headingContent = { Text("Server address") },
                captionContent = { Text(address.ifBlank { "IP address or URL (port 8787 by default)" }) },
                enabled = !busy && profile != null,
                onClick = { editValue(context, "Starr server address", address, false) { address = it; status = "Not yet saved" } },
                modifier = Modifier.focusKey("starr_address"),
            )
        }
        item {
            ListButton(
                headingContent = { Text("Authentication code") },
                captionContent = { Text(if (code.isBlank()) "Not configured" else "Code entered") },
                enabled = !busy && profile != null,
                onClick = { editValue(context, "Starr authentication code", code, true) { code = it; status = "Not yet saved" } },
                modifier = Modifier.focusKey("starr_code"),
            )
        }
        item {
            ListButton(
                headingContent = { Text(if (busy) "Connecting…" else "Test & save connection") },
                captionContent = { Text(status) },
                enabled = !busy && profile != null,
                onClick = {
                    val current = profile ?: return@ListButton
                    coroutine.launch {
                        busy = true
                        try {
                            val connection = StarrClient.connection(address, code)
                            StarrClient.test(connection)
                            StarrClient.save(context, current, connection)
                            address = connection.address
                            connected = true
                            status = "Connected to Starr"
                        } catch (e: CancellationException) { throw e }
                        catch (e: IllegalArgumentException) { status = e.message ?: "Invalid connection details." }
                        catch (_: Exception) { status = "Connection failed. Check the address, code and Starr update." }
                        finally { busy = false }
                    }
                },
                modifier = Modifier.focusKey("starr_connect"),
            )
        }
        if (connected) item {
            ListButton(
                headingContent = { Text("Disconnect") },
                captionContent = { Text("Remove the code from this Jellyfin profile.") },
                enabled = !busy,
                onClick = {
                    val current = profile ?: return@ListButton
                    coroutine.launch {
                        StarrClient.disconnect(context, current)
                        code = ""; address = ""; connected = false; status = "Disconnected"
                    }
                },
                modifier = Modifier.focusKey("starr_disconnect"),
            )
        }
        if (address.isNotBlank() && !address.startsWith("https://")) item {
            ListSection(headingContent = { Text("Connection privacy") },
                captionContent = { Text("Use only a trusted local network with HTTP. HTTPS encrypts the code in transit.") })
        }
    }
}
