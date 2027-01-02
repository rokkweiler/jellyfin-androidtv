package org.jellyfin.androidtv.ui.starr

import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.integration.starr.StarrDiscover
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.home.HomePreviewItem
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.poster.ItemPosterCard
import org.jellyfin.androidtv.ui.poster.PosterGrid
import org.jellyfin.androidtv.ui.poster.PosterGridLayout
import org.jellyfin.androidtv.ui.poster.PosterGridState
import org.jellyfin.androidtv.ui.shared.toolbar.MainTabPage
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.koin.android.ext.android.inject

private val modes = listOf("best" to "Best match", "gems" to "Gems", "variety" to "Variety",
    "explore" to "Explore", "different" to "Different", "genre" to "Genre", "browse" to "All")
private val genres = listOf(28 to "Action",12 to "Adventure",16 to "Animation",35 to "Comedy",
    80 to "Crime",99 to "Documentary",18 to "Drama",10751 to "Family",14 to "Fantasy",36 to "History",
    27 to "Horror",10402 to "Music",9648 to "Mystery",10749 to "Romance",878 to "Science fiction",
    10770 to "TV movie",53 to "Thriller",10752 to "War",37 to "Western")

class StarrDiscoverFragment : Fragment() {
    private val navigation by inject<NavigationRepository>()
    private val background by inject<BackgroundService>()

    // Everything here is kept while a film is opened, so returning shows the same films with the same one selected.
    private val gridState = PosterGridState()
    private var mode by mutableStateOf("best")
    private var genre by mutableStateOf<Int?>(null)
    private var retry by mutableIntStateOf(0)
    private var films by mutableStateOf<List<HomePreviewItem>>(emptyList())
    private var loadedSelection: Pair<String, Int?>? = null
    private var nextPage = 0
    private var exhausted by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)

    override fun onResume() {
        super.onResume()
        background.clearBackgrounds()
    }

    /** One sequential paginator: keep Starr's order and add pages when the selection approaches the end. */
    private suspend fun loadFilms(context: Context) {
        if (loadedSelection != mode to genre) {
            loadedSelection = mode to genre
            films = emptyList()
            nextPage = 0
            exhausted = false
            gridState.selected = 0
            gridState.grid.requestScrollToItem(0) // the suspending version waits for a grid to exist
        }
        error = null
        try {
            while (!exhausted) {
                if (films.isNotEmpty()) {
                    val threshold = (films.size - 20).coerceAtLeast(0)
                    snapshotFlow { gridState.grid.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } ?: -1 }
                        .first { it >= threshold }
                }
                val loaded = StarrDiscover.page(context, mode, nextPage, genre)
                val known = films.mapNotNull { it.film?.id }.toMutableSet()
                films = films + loaded.films.filter { known.add(it.id) }.map(HomePreviewItem::discovery)
                exhausted = loaded.films.isEmpty() || loaded.page != nextPage ||
                    (loaded.page + 1) * loaded.pageSize >= loaded.total
                nextPage++
                if (films.isEmpty() && !loaded.libraryAvailable)
                    error = "Radarr unavailable. Check Starr's library connection."
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message?.takeIf { e is java.io.IOException || e is IllegalStateException }
                ?: "Could not load Starr Discover."
        }
    }

    private fun chooseMode() {
        AlertDialog.Builder(requireContext()).setTitle("Discover")
            .setSingleChoiceItems(modes.map { it.second }.toTypedArray(), modes.indexOfFirst { it.first == mode }) { dialog, index ->
                dialog.dismiss()
                if (modes[index].first == "genre") chooseGenre()
                else {
                    genre = null
                    mode = modes[index].first
                    gridState.focus(0)
                }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun chooseGenre() {
        AlertDialog.Builder(requireContext()).setTitle("Choose genre")
            .setItems(genres.map { it.second }.toTypedArray()) { _, index ->
                genre = genres[index].first
                mode = "genre"
                gridState.focus(0)
            }.show()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
        val context = LocalContext.current
        val layout = remember { PosterGridLayout.load(context) }
        LaunchedEffect(mode, genre, retry) { loadFilms(context) }

        MainTabPage(
            active = MainToolbarActiveButton.Discover,
            actions = {
                Button(onClick = ::chooseMode) {
                    Text((genres.firstOrNull { it.first == genre } ?: modes.first { it.first == mode }).second + "  ▾")
                }
            },
        ) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(bottom = 4.dp)) {
                if (films.isEmpty()) Text(
                    text = error ?: if (exhausted) "No films match Starr's filters." else "Loading films…",
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                ) else PosterGrid(
                    items = films,
                    state = gridState,
                    layout = layout,
                    onClick = { item -> item.film?.let { navigation.navigate(Destinations.starrDetails(it.json)) } },
                ) { item, focused, size ->
                    ItemPosterCard(item = item, focused = focused, size = size)
                }

                if (error != null) Button(
                    onClick = {
                        StarrDiscover.clearCache()
                        retry++
                    },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                ) {
                    Text(if (films.isEmpty()) "Retry" else "Couldn't load more films • Retry")
                }
            }
        }
    }
}
