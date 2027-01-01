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
