package org.jellyfin.androidtv.ui.starr

import android.widget.Toast
import android.widget.PopupMenu
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.integration.starr.StarrDiscover
import org.jellyfin.androidtv.integration.starr.StarrFilm
import org.jellyfin.androidtv.ui.TextUnderButton
import org.jellyfin.sdk.api.client.extensions.itemsApi

/** An anchored three-choice menu; Starr supplies the saved root and tags. */
fun showStarrDownloadDialog(fragment: Fragment, film: StarrFilm, button: TextUnderButton) {
    if (!button.isEnabled) return
    val menu = PopupMenu(fragment.requireContext(), button)
    val qualities = listOf("720p" to "720p", "1080p" to "1080p", "4k" to "4K UHD")
    qualities.forEachIndexed { index, (_, label) -> menu.menu.add(0, index, index, label) }
    menu.setOnMenuItemClickListener { selected ->
        val quality = qualities.getOrNull(selected.itemId)?.first ?: return@setOnMenuItemClickListener false
        button.isEnabled = false
        button.setLabel("Adding…")
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            fun say(message: String) { fragment.context?.let { Toast.makeText(it, message, Toast.LENGTH_LONG).show() } }
            try {
                val result = StarrDiscover.downloadQuality(fragment.requireContext(), film, quality)
                check(result.optBoolean("ok")) { "Starr could not add this film." }
                bindViewDownloads(fragment, film, button)
                say(if (result.optBoolean("existing")) "Already in Radarr." else "Added to Radarr.")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                button.setLabel("Download")
                say("Could not confirm download. Check Starr and Radarr settings before retrying.")
            } finally { button.isEnabled = true }
        }
        true
    }
    menu.show()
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


/** Resolve the manager record from the provider ID, not the display title or a filesystem path. */
fun showManagedLibraryDelete(fragment: Fragment, item: org.jellyfin.sdk.model.api.BaseItemDto): Boolean {
    val sessions = org.koin.core.context.GlobalContext.get().get<org.jellyfin.androidtv.auth.repository.SessionRepository>()
    if (!org.jellyfin.androidtv.integration.starr.StarrClient.hasConnection(fragment.requireContext(), sessions.currentSession.value)) return false
    val kind = when (item.type) {
        org.jellyfin.sdk.model.api.BaseItemKind.MOVIE -> "radarr"
        org.jellyfin.sdk.model.api.BaseItemKind.SERIES -> "sonarr"
        else -> return false
    }
    val provider = item.providerIds?.entries?.firstOrNull { it.key.equals(if (kind == "radarr") "Tmdb" else "Tvdb", true) }?.value
    if (provider.isNullOrBlank()) {
        Toast.makeText(fragment.requireContext(), "No verified manager ID for this item.", Toast.LENGTH_LONG).show()
        return true
    }
    val context = fragment.requireContext()
    fragment.viewLifecycleOwner.lifecycleScope.launch {
        try {
            val choices = org.jellyfin.androidtv.integration.starr.StarrDownloads.libraryDeletePlan(context, kind, provider)
            val manager = if (kind == "radarr") "Radarr" else "Sonarr"
            val labels = choices.map { if (it.action == "library-files") "Delete film file" else "Remove from $manager + delete files" }.toTypedArray()
            android.app.AlertDialog.Builder(context).setTitle(item.name.orEmpty()).setItems(labels) { _, index ->
                val choice = choices[index]
                val message = if (choice.action == "library-files") "Permanently delete the imported film file?"
                    else if (kind == "sonarr") "Remove the entire series from Sonarr and permanently delete all its library files?"
                    else "Remove the film from Radarr and permanently delete its library files?"
                android.app.AlertDialog.Builder(context).setTitle("Confirm deletion").setMessage(message)
                    .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                        fragment.viewLifecycleOwner.lifecycleScope.launch {
                            try {
                                org.jellyfin.androidtv.integration.starr.StarrDownloads.deleteLibrary(context, choice.token)
                                Toast.makeText(context, "Deleted via $manager. Jellyfin will update after scanning.", Toast.LENGTH_LONG).show()
                                fragment.activity?.onBackPressedDispatcher?.onBackPressed()
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { Toast.makeText(context, "Deletion not confirmed. Check Starr before retrying.", Toast.LENGTH_LONG).show() }
                        }
                    }.show()
            }.setNegativeButton("Cancel", null).show()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { Toast.makeText(context, "No verified deletion choice. Check Starr permissions and manager connection.", Toast.LENGTH_LONG).show() }
    }
    return true
}

fun showStarrTrailers(fragment: Fragment, film: StarrFilm) {
    fragment.viewLifecycleOwner.lifecycleScope.launch {
        val context = fragment.requireContext()
        try {
            val response = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                org.jellyfin.androidtv.integration.starr.StarrClient.request(StarrDiscover.connection(context),
                    "/movies/${film.id}/trailers", timeout = 30000)
            }
            val array = response.getJSONArray("trailers")
            val options = (0 until array.length()).mapNotNull { i ->
                val row = array.getJSONObject(i)
                val key = row.optString("key")
                val url = when {
                    row.optString("site") == "YouTube" && key.matches(Regex("[A-Za-z0-9_-]{11}")) -> "https://www.youtube.com/watch?v=$key"
                    row.optString("site") == "Vimeo" && key.matches(Regex("[0-9]{1,15}")) -> "https://vimeo.com/$key"
                    else -> null
                }
                url?.let { row.optString("name", "Trailer") to it }
            }
            if (options.isEmpty()) Toast.makeText(context, "No trailers available.", Toast.LENGTH_SHORT).show()
            else android.app.AlertDialog.Builder(context).setTitle("Trailers")
                .setItems(options.map { it.first }.toTypedArray()) { _, i ->
                    try { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(options[i].second))) }
                    catch (_: Exception) { Toast.makeText(context, "No app available to play this trailer.", Toast.LENGTH_LONG).show() }
                }.setNegativeButton("Cancel", null).show()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { Toast.makeText(context, "Trailers unavailable just now.", Toast.LENGTH_SHORT).show() }
    }
}

fun canManageLibraryDelete(fragment: Fragment, item: org.jellyfin.sdk.model.api.BaseItemDto): Boolean {
    if (item.type !in setOf(org.jellyfin.sdk.model.api.BaseItemKind.MOVIE, org.jellyfin.sdk.model.api.BaseItemKind.SERIES)) return false
    val sessions = org.koin.core.context.GlobalContext.get().get<org.jellyfin.androidtv.auth.repository.SessionRepository>()
    return org.jellyfin.androidtv.integration.starr.StarrClient.hasConnection(fragment.requireContext(), sessions.currentSession.value)
}
