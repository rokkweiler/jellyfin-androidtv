package org.jellyfin.androidtv.ui.starr

import android.app.AlertDialog
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.integration.starr.StarrDiscover
import org.jellyfin.androidtv.integration.starr.StarrFilm
import org.jellyfin.androidtv.ui.TextUnderButton
import org.json.JSONArray
import org.jellyfin.sdk.api.client.extensions.itemsApi

/** Uses Radarr's real profiles and root folders, and Starr's shared import routine. */
fun showStarrDownloadDialog(fragment: Fragment, film: StarrFilm, button: TextUnderButton) {
    if (!button.isEnabled) return
    button.isEnabled = false
    fragment.viewLifecycleOwner.lifecycleScope.launch {
        fun say(message: String) { fragment.context?.let { Toast.makeText(it, message, Toast.LENGTH_LONG).show() } }
        try {
            val options = StarrDiscover.options(fragment.requireContext())
            val profilesArray = options.getJSONArray("profiles")
            val rootsArray = options.getJSONArray("roots")
            val profiles = (0 until profilesArray.length()).map { profilesArray.getJSONObject(it) }
            val roots = (0 until rootsArray.length()).map { rootsArray.getJSONObject(it).getString("path") }
            if (profiles.isEmpty() || roots.isEmpty()) error("Radarr needs a quality profile and root folder.")
            val defaults = options.optJSONObject("defaults")
            val context = fragment.requireContext()
            val layout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val pad = (18 * resources.displayMetrics.density).toInt()
                setPadding(pad, pad, pad, pad)
            }
            fun selector(label: String, choices: List<String>, selection: Int): Spinner {
                layout.addView(TextView(context).apply { text = label })
                return Spinner(context).apply {
                    adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, choices)
                    setSelection(selection.coerceAtLeast(0))
                    layout.addView(this)
                }
            }
            val profileSpinner = selector("Quality profile", profiles.map { it.getString("name") },
                profiles.indexOfFirst { it.optInt("id") == defaults?.optInt("profile") })
            val rootSpinner = selector("Root folder", roots, roots.indexOf(defaults?.optString("root").orEmpty()))
            val tags = defaults?.optJSONArray("tags") ?: JSONArray()
            val tagsText = (0 until tags.length()).map { tags.optString(it) }.joinToString(", ")
            layout.addView(TextView(context).apply { text = "Tags (comma separated)" })
            val tagInput = android.widget.EditText(context).apply {
                setSingleLine(true)
                setText(tagsText)
            }
            layout.addView(tagInput)
            val dialog = AlertDialog.Builder(context).setTitle("Download ${film.title}?")
                .setView(layout)
                .setNegativeButton("Cancel") { _, _ -> button.isEnabled = true }
                .setPositiveButton("Download") { _, _ ->
                    val profile = profiles[profileSpinner.selectedItemPosition].getInt("id")
                    val root = roots[rootSpinner.selectedItemPosition]
                    button.setLabel("Adding…")
                    fragment.viewLifecycleOwner.lifecycleScope.launch {
                        try {
                            val result = StarrDiscover.download(fragment.requireContext(), film, profile, root,
                                JSONArray(tagInput.text.toString().split(',').map { it.trim() }.filter { it.isNotBlank() }))
                            if (!result.optBoolean("ok")) error("Starr could not add this film.")
                            bindViewDownloads(fragment, film, button)
                            say(if (result.optBoolean("existing")) "Already in Radarr." else "Added to Radarr.")
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            button.setLabel("Download")
                            say("Could not confirm the download. Check Starr or Radarr before retrying.")
                        } finally { button.isEnabled = true }
                    }
                }.create()
            dialog.setOnCancelListener { button.isEnabled = true }
            dialog.show()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            button.isEnabled = true
            say(e.message?.takeIf { e is java.io.IOException || e is IllegalStateException } ?: "Could not load Radarr options.")
        }
    }
}

/** A real Jellyfin item is opened only when its provider ID matches. */
fun openStarrLibraryFilm(fragment: Fragment, film: StarrFilm) {
    fragment.viewLifecycleOwner.lifecycleScope.launch {
        try {
            val api = org.koin.core.context.GlobalContext.get().get<org.jellyfin.sdk.api.client.ApiClient>()
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                api.itemsApi.getItems(org.jellyfin.sdk.model.api.request.GetItemsRequest(
                    searchTerm = film.title, recursive = true,
                    includeItemTypes = setOf(org.jellyfin.sdk.model.api.BaseItemKind.MOVIE),
                    fields = setOf(org.jellyfin.sdk.model.api.ItemFields.PROVIDER_IDS)
                )).content
            }
            val match = result.items.firstOrNull { item ->
                item.providerIds?.entries?.any { it.key.equals("Tmdb", true) && it.value == film.id.toString() } == true
            }
            if (match != null) org.koin.core.context.GlobalContext.get().get<org.jellyfin.androidtv.ui.navigation.NavigationRepository>()
                .navigate(org.jellyfin.androidtv.ui.navigation.Destinations.itemDetails(match.id))
            else Toast.makeText(fragment.requireContext(), "Not yet available in Jellyfin.", Toast.LENGTH_LONG).show()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { fragment.context?.let { Toast.makeText(it, "Could not check Jellyfin.", Toast.LENGTH_LONG).show() } }
    }
}


private fun bindViewDownloads(fragment: Fragment, film: StarrFilm, button: TextUnderButton, hash: String? = film.downloadHash) {
    button.setLabel("View in downloads")
    button.setOnClickListener {
        org.koin.core.context.GlobalContext.get().get<org.jellyfin.androidtv.ui.navigation.NavigationRepository>()
            .navigate(org.jellyfin.androidtv.ui.navigation.Destinations.starrDownloads(film.id, hash))
    }
}

fun bindStarrQueueButton(fragment: Fragment, film: StarrFilm, button: TextUnderButton) {
    if (film.downloading) bindViewDownloads(fragment, film, button)
    fragment.viewLifecycleOwner.lifecycleScope.launch {
        try {
            val queue = org.jellyfin.androidtv.integration.starr.StarrDownloads.snapshot(fragment.requireContext())
            val match = queue.items.firstOrNull { it.film?.id == film.id }
            if (match != null) bindViewDownloads(fragment, film, button, match.hash)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Older Starr or unavailable queue: keep the existing action. */ }
    }
}
