package org.jellyfin.androidtv.ui.starr

import android.app.AlertDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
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
import kotlinx.coroutines.flow.first
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.integration.starr.StarrDiscover
import org.jellyfin.androidtv.integration.starr.StarrFilm
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.browsing.composable.inforow.BaseItemInfoRow
import org.jellyfin.androidtv.ui.composable.item.ItemCard
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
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
        var genre by rememberSaveable { mutableStateOf<Int?>(null) }
        var retry by remember { mutableIntStateOf(0) }
        var films by remember { mutableStateOf<List<StarrFilm>>(emptyList()) }
        var total by remember { mutableIntStateOf(0) }
        var serverGenre by remember { mutableIntStateOf(28) }
        var loading by remember { mutableStateOf(true) }
        var exhausted by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var selected by remember { mutableStateOf<StarrFilm?>(null) }
        val gridState = rememberLazyGridState()
        val imageLoader = org.koin.compose.koinInject<coil3.ImageLoader>()

        // One sequential paginator; preserve the order returned by Starr and
        // append new pages as focus or touch scrolling approaches the end.
        LaunchedEffect(mode, genre, retry) {
            films = emptyList()
            selected = null
            total = 0
            error = null
            exhausted = false
            loading = true
            gridState.scrollToItem(0)
            var requestedPage = 0
            try {
                while (true) {
                    loading = true
                    val loaded = StarrDiscover.page(context, mode, requestedPage, genre)
                    total = loaded.total
                    serverGenre = loaded.genre
                    films = (films + loaded.films).distinctBy { it.id }
                    if (selected == null) selected = films.firstOrNull()
                    loading = false
                    exhausted = loaded.films.isEmpty() || loaded.page != requestedPage ||
                        (loaded.page + 1) * loaded.pageSize >= loaded.total
                    if (exhausted) {
                        if (films.isEmpty() && !loaded.libraryAvailable)
                            error = "Radarr unavailable. Check Starr's library connection."
                        break
                    }
                    val threshold = (films.size - 5).coerceAtLeast(0)
                    snapshotFlow { gridState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } ?: -1 }
                        .first { it >= threshold }
                    requestedPage++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loading = false
                error = e.message?.takeIf { e is java.io.IOException || e is IllegalStateException }
                    ?: "Could not load Starr Discover."
            }
        }

        Column(Modifier.fillMaxSize()) {
            MainToolbar(MainToolbarActiveButton.Discover)
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = if (handheld) 8.dp else 24.dp)) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (handheld) 4.dp else 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    modes.forEach { (id, label) ->
                        CompactDiscoverTab(label, id == mode, handheld) {
                            if (mode != id) mode = id
                        }
                    }
                    if (mode == "genre") CompactDiscoverTab(
                        genres.firstOrNull { it.first == (genre ?: serverGenre) }?.second ?: "Genre",
                        true, handheld,
                    ) {
                        AlertDialog.Builder(requireContext()).setTitle("Choose genre")
                            .setItems(genres.map { it.second }.toTypedArray()) { _, index ->
                                genre = genres[index].first
                            }.show()
                    }
                }

                // InfoRowItem fills the available TV height, so give it an
                // explicit metadata-sized constraint (the XML library does too).
                Row(Modifier.fillMaxWidth().padding(top = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(selected?.title ?: "Discover", color = Color.White,
                        fontSize = if (handheld) 20.sp else 23.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (total > 0) Text("${total} films", color = Color.White.copy(alpha = 0.7f),
                        fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
                }
                Box(Modifier.fillMaxWidth().heightIn(max = if (handheld) 52.dp else 25.dp)) {
                    selected?.let { film ->
                        val item = remember(film) { film.toItem() }
                        BaseItemInfoRow(item, null, true)
                    }
                }
                if (films.isEmpty()) {
                    when {
                        error != null -> {
                            Text(error.orEmpty(), color = Color.White)
                            Button(onClick = { StarrDiscover.clearCache(); retry++ }) { Text("Retry") }
                        }
                        loading -> Text("Loading films…", color = Color.White)
                        exhausted -> Text("No films match Starr's filters.", color = Color.White)
                    }
                }

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (handheld) 130.dp else 112.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = gridState,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 12.dp),
                ) {
                    items(films, key = { it.id }) { film ->
                        var focused by remember { mutableStateOf(false) }
                        val shape = RoundedCornerShape(7.dp)
                        ItemCard(
                            modifier = Modifier.aspectRatio(2f / 3f)
                                .onFocusChanged { focused = it.isFocused; if (focused) selected = film }
                                .border(2.dp, if (focused) Color.White else Color.Transparent, shape)
                                .clickable {
                                    selected = film
                                    navigation.navigate(Destinations.starrDetails(film.json))
                                },
                            shape = shape,
                            image = {
                                // The title stays visible if no poster exists or
                                // the public TMDB image CDN cannot be reached.
                                Text(film.title, color = Color.White,
                                    modifier = Modifier.align(Alignment.Center).padding(8.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                if (film.posterUrl != null) coil3.compose.AsyncImage(
                                    model = film.posterUrl,
                                    imageLoader = imageLoader,
                                    contentDescription = film.title,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            },
                        )
                    }
                    if (films.isNotEmpty() && (loading || error != null)) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            if (error != null) {
                                Button(onClick = { StarrDiscover.clearCache(); retry++ }) { Text("Couldn't load more films • Retry") }
                            } else Text("Loading more films…", color = Color.White,
                                modifier = Modifier.padding(8.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactDiscoverTab(label: String, active: Boolean, handheld: Boolean, onClick: () -> Unit) {
    val theme = JellyfinTheme.colorScheme
    ButtonBase(
        onClick = onClick,
        modifier = Modifier.height(if (handheld) 38.dp else 30.dp),
        colors = ButtonDefaults.colors(
            containerColor = if (active) theme.buttonActive else Color.Transparent,
            contentColor = if (active) theme.onButtonActive else Color.White,
        ),
    ) {
        Text(label, fontSize = if (handheld) 13.sp else 14.sp,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = if (handheld) 10.dp else 12.dp))
    }
}
