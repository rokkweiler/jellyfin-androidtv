package org.jellyfin.androidtv.ui.search

import android.content.Context
import kotlinx.coroutines.CancellationException
import org.jellyfin.androidtv.integration.starr.StarrDiscover
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.model.api.BaseItemKind
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class SearchViewModel(
	private val searchRepository: SearchRepository
) : ViewModel() {
	companion object {
		private val debounceDuration = 600.milliseconds

		private val groups = mapOf(
			R.string.lbl_movies to setOf(BaseItemKind.MOVIE),
			R.string.lbl_series to setOf(BaseItemKind.SERIES),
			R.string.lbl_episodes to setOf(BaseItemKind.EPISODE),
			R.string.lbl_videos to setOf(BaseItemKind.VIDEO),
			R.string.lbl_programs to setOf(BaseItemKind.LIVE_TV_PROGRAM),
			R.string.channels to setOf(BaseItemKind.LIVE_TV_CHANNEL),
			R.string.lbl_playlists to setOf(BaseItemKind.PLAYLIST),
			R.string.lbl_artists to setOf(BaseItemKind.MUSIC_ARTIST),
			R.string.lbl_albums to setOf(BaseItemKind.MUSIC_ALBUM),
			R.string.lbl_songs to setOf(BaseItemKind.AUDIO),
			R.string.photo_albums to setOf(BaseItemKind.PHOTO_ALBUM),
			R.string.photos to setOf(BaseItemKind.PHOTO),
			R.string.lbl_collections to setOf(BaseItemKind.BOX_SET),
			R.string.lbl_people to setOf(BaseItemKind.PERSON),
		)
	}

	private var searchJob: Job? = null

	private var previousQuery: String? = null

	private val _searchResultsFlow = MutableStateFlow(SearchResults())
	val searchResultsFlow = _searchResultsFlow.asStateFlow()

	fun searchImmediately(query: String, context: Context) = searchDebounced(query, context, 0.milliseconds)

	fun searchDebounced(query: String, context: Context, debounce: Duration = debounceDuration): Boolean {
		val trimmed = query.trim()
		if (trimmed == previousQuery) return false
		previousQuery = trimmed

		searchJob?.cancel()

		if (trimmed.isBlank()) {
			_searchResultsFlow.value = SearchResults()
			return true
		}

		searchJob = viewModelScope.launch {
			delay(debounce)

			val catalogue = async {
                try { StarrDiscover.search(context.applicationContext, trimmed) to false }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList<org.jellyfin.androidtv.integration.starr.StarrFilm>() to true }
            }
            val library = groups.map { (stringRes, itemKinds) ->
				async {
					val result = searchRepository.search(trimmed, itemKinds)
					val items = result.getOrNull().orEmpty()

					SearchResultGroup(stringRes, items)
				}
			}.awaitAll()
            _searchResultsFlow.value = SearchResults(library = library)
            val (films, failed) = catalogue.await()
            val movies = library.firstOrNull { it.labelRes == R.string.lbl_movies }?.items.orEmpty()
            val ids = movies.mapNotNull { it.providerIds?.entries?.firstOrNull { e -> e.key.equals("Tmdb", true) }?.value?.toLongOrNull() }.toSet()
            val unique = films.filterNot { film ->
                film.id in ids || movies.any { movie ->
                    movie.providerIds?.entries?.none { it.key.equals("Tmdb", true) } != false &&
                        movie.name.equals(film.title, true) && movie.productionYear != null &&
                        movie.productionYear == film.date.take(4).toIntOrNull()
                }
            }
            _searchResultsFlow.value = SearchResults(library, unique, failed)
		}

		return true
	}
}
