package org.jellyfin.androidtv.ui.starr

import android.app.AlertDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import kotlinx.coroutines.CancellationException
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.integration.starr.StarrDiscover
import org.jellyfin.androidtv.integration.starr.StarrFilm
import org.jellyfin.androidtv.integration.starr.StarrPage
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.browsing.composable.inforow.BaseItemInfoRow
import org.jellyfin.androidtv.ui.composable.AsyncImage
import org.jellyfin.androidtv.ui.composable.item.ItemCard
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.util.isHandheldDevice
import org.koin.android.ext.android.inject

class StarrDiscoverFragment : Fragment() {
    private val navigation by inject<NavigationRepository>()
    private val background by inject<BackgroundService>()
    private val modes = listOf("best" to "Best match", "gems" to "Gems", "variety" to "Variety",
        "explore" to "Explore", "different" to "Different", "genre" to "Genre", "browse" to "All")
    private val genres = listOf(28 to "Action",12 to "Adventure",16 to "Animation",35 to "Comedy",
        80 to "Crime",99 to "Documentary",18 to "Drama",10751 to "Family",14 to "Fantasy",36 to "History",
        27 to "Horror",10402 to "Music",9648 to "Mystery",10749 to "Romance",878 to "Science fiction",
        10770 to "TV movie",53 to "Thriller",10752 to "War",37 to "Western")

    override fun onResume() {
        super.onResume()
        background.clearBackgrounds()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
        val context = LocalContext.current
        val handheld = context.isHandheldDevice()
        var mode by rememberSaveable { mutableStateOf("best") }
        var page by rememberSaveable { mutableIntStateOf(0) }
        var genre by rememberSaveable { mutableStateOf<Int?>(null) }
        var retry by remember { mutableIntStateOf(0) }
        var result by remember { mutableStateOf<StarrPage?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        var selected by remember { mutableStateOf<StarrFilm?>(null) }
        val gridState = rememberLazyGridState()
        LaunchedEffect(mode, page, genre, retry) {
            result = null
            selected = null
            error = null
            try {
                val loaded = StarrDiscover.page(context, mode, page, genre)
                result = loaded
                selected = loaded.films.firstOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message?.takeIf { e is java.io.IOException || e is IllegalStateException }
                    ?: "Could not load Starr Discover."
            }
        }
        Column(Modifier.fillMaxSize()) {
            MainToolbar()
            Column(Modifier.fillMaxSize().padding(horizontal = if (handheld) 8.dp else 40.dp)) {
                Text("Discover", fontSize = 28.sp)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    modes.forEach { (id, label) ->
                        Button(onClick = { if (mode != id) { page = 0; mode = id } },
                            colors = if (id == mode) ButtonDefaults.colors(containerColor = Color(0xFF65508F))
                                else ButtonDefaults.colors()) { Text(label) }
                    }
                }
                val current = result
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (mode == "genre") {
                        Button(onClick = {
                            AlertDialog.Builder(requireContext()).setTitle("Choose genre")
                                .setItems(genres.map { it.second }.toTypedArray()) { _, index ->
                                    genre = genres[index].first; page = 0
                                }.show()
                        }) { Text(genres.firstOrNull { it.first == (genre ?: current?.genre ?: 28) }?.second ?: "Genre") }
                    }
                    Button(enabled = page > 0 && current != null, onClick = { page-- }) { Text("‹") }
                    Text(if (current == null) "Page ${page + 1}" else
                        "${current.page + 1} / ${((current.total + current.pageSize - 1) / current.pageSize).coerceAtLeast(1)}")
                    Button(enabled = current != null && (current.page + 1) * current.pageSize < current.total,
                        onClick = { page = (current?.page ?: page) + 1 }) { Text("›") }
                    Spacer(Modifier.weight(1f))
                    if (current != null) Text("${current.total} films")
                }
                selected?.let { film ->
                    Text(film.title, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BaseItemInfoRow(film.toItem(), null, true)
                }
                when {
                    error != null -> { Text(error.orEmpty()); Button(onClick = { retry++ }) { Text("Retry") } }
                    current == null -> Text("Loading films…")
                    current.films.isEmpty() -> Text(if (!current.libraryAvailable) "Radarr unavailable." else "No films match Starr’s filters.")
                    else -> {
                        LaunchedEffect(mode, page, genre) { gridState.scrollToItem(0) }
                        LazyVerticalGrid(columns = GridCells.Adaptive(if (handheld) 130.dp else 115.dp),
                            modifier = Modifier.fillMaxSize(), state = gridState,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)) {
                            items(current.films, key = { it.id }) { film ->
                                var focused by remember { mutableStateOf(false) }
                                val shape = RoundedCornerShape(8.dp)
                                ItemCard(modifier = Modifier.aspectRatio(2f/3f)
                                    .onFocusChanged { focused = it.isFocused; if (focused) selected = film }
                                    .border(3.dp, if (focused) Color.White else Color.Transparent, shape)
                                    .clickable { selected = film; navigation.navigate(Destinations.starrDetails(film.json)) },
                                    shape = shape, image = {
                                        if (film.posterUrl != null) AsyncImage(url = film.posterUrl,
                                            aspectRatio = 2f/3f, scaleType = ImageView.ScaleType.CENTER_CROP,
                                            modifier = Modifier.fillMaxSize())
                                        else Text(film.title, modifier = Modifier.align(Alignment.Center).padding(6.dp))
                                    })
                            }
                        }
                    }
                }
            }
        }
    }
}
