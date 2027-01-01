package org.jellyfin.androidtv.ui.browsing

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.fragment.app.Fragment
import androidx.fragment.compose.AndroidFragment
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.shared.toolbar.MainTabPage
import org.jellyfin.androidtv.ui.shared.toolbar.libraryTabTitle
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.android.ext.android.inject

/** Reuses the actual library grid, preferences, filters and sort menu. */
class FilmsFragment : Fragment() {
    private val userViews by inject<UserViewsRepository>()
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
        var movieLibrary by remember { mutableStateOf<BaseItemDto?>(null) }
        var error by remember { mutableStateOf(false) }
        var retry by remember { mutableIntStateOf(0) }
        LaunchedEffect(retry) {
            try {
                val id = arguments?.getString("libraryId")
                movieLibrary = userViews.views.first().firstOrNull { if (id != null) it.id.toString() == id else it.collectionType == CollectionType.MOVIES }
                error = movieLibrary == null
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
        }
        val active = movieLibrary?.let { MainToolbarActiveButton.Library(it.id.toString(), libraryTabTitle(it.name, it.collectionType)) }
            ?: MainToolbarActiveButton.Films
        MainTabPage(active) {
            val folder = movieLibrary
            if (folder != null) {
                val args = remember(folder) { Destinations.libraryBrowser(folder).arguments.apply { putBoolean("MainFilmsTab", true) } }
                if (userViews.allowGridView(folder.collectionType)) {
                    AndroidFragment<BrowseGridFragment>(modifier = Modifier.fillMaxSize(), arguments = args,
                        maxLifecycle = Lifecycle.State.RESUMED)
                } else {
                    val smartArgs = remember(folder) { Destinations.librarySmartScreen(folder).arguments }
                    AndroidFragment<BrowseViewFragment>(modifier = Modifier.fillMaxSize(), arguments = smartArgs,
                        maxLifecycle = Lifecycle.State.RESUMED)
                }
            } else if (error) {
                Text("Library unavailable.")
                Button(onClick = { error = false; retry++ }) { Text("Retry") }
            } else Text("Loading library…")
        }
    }
}
