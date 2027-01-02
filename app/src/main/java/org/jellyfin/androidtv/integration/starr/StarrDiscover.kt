package org.jellyfin.androidtv.integration.starr

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID
import org.koin.core.context.GlobalContext

const val STARR_DISCOVER_BUTTON = 19001

class StarrFilm(val json: String) {
    private val data = JSONObject(json)
    val id = data.getLong("id")
    val title = data.getString("title")
    val date = data.optString("date")
    val overview = data.optString("overview")
    val runtime = data.optLong("runtime").coerceIn(0, 100000)
    val prediction = data.optDouble("prediction").takeIf { it.isFinite() && it in 0.0..5.0 }
    val publicRating = data.optDouble("vote").takeIf { it.isFinite() && it in 0.0..10.0 }?.toFloat()
    val downloading = data.optBoolean("downloading")
    val downloadHash = data.optString("downloadHash").takeIf { it.matches(Regex("[0-9a-f]{40}|[0-9a-f]{64}")) }
    val inLibrary = !data.isNull("inLibrary") && data.optBoolean("inLibrary")
    val offer = data.optString("recommendationOffer").takeUnless { it == "null" }.orEmpty()
    val posterUrl = data.optString("poster").takeIf { it.matches(Regex("/[A-Za-z0-9_.-]+")) }
        ?.let { "https://image.tmdb.org/t/p/w500" + it }
    /** Not sent by Starr yet, the poster is used until it is. */
    val backdropUrl = data.optString("backdrop").takeIf { it.matches(Regex("/[A-Za-z0-9_.-]+")) }
        ?.let { "https://image.tmdb.org/t/p/w1280" + it }
    /** Smaller version for poster cards, large enough for the biggest card on a 1080p interface. */
    val cardPosterUrl = posterUrl?.replace("/t/p/w500/", "/t/p/w342/")
    val genres = data.optJSONArray("genres").strings()
    val cast = data.optJSONArray("cast")?.let { arr ->
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name")?.takeIf(String::isNotBlank) }
    }.orEmpty()

    fun toItem(): BaseItemDto = BaseItemDto(
        id = UUID.nameUUIDFromBytes("starr-discover:$id".toByteArray(Charsets.UTF_8)),
        type = BaseItemKind.MOVIE,
        mediaType = MediaType.VIDEO,
        name = title,
        overview = overview,
        genres = genres,
        productionYear = date.take(4).toIntOrNull(),
        premiereDate = runCatching { LocalDate.parse(date).atStartOfDay() }.getOrNull(),
        runTimeTicks = runtime.takeIf { it > 0 }?.times(600000000L),
        communityRating = publicRating,
        primaryImageAspectRatio = 2.0 / 3.0,
        providerIds = buildMap {
            put("Tmdb", id.toString())
            put("StarrDiscover", "true")
            prediction?.let { put("StarrDiscoverPrediction", it.toString()) }
        },
    )
}

private fun JSONArray?.strings(): List<String> = if (this == null) emptyList()
    else (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }

data class StarrPage(val films: List<StarrFilm>, val total: Int, val page: Int, val pageSize: Int,
                     val libraryAvailable: Boolean, val genre: Int)

object StarrDiscover {
    private data class CacheKey(val address: String, val code: String, val revision: Int,
                                val mode: String, val page: Int, val genre: Int?)
    private data class CachedPage(val page: StarrPage, val at: Long)
    private val cache = object : LinkedHashMap<CacheKey, CachedPage>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, CachedPage>?) = size > 48
    }
    fun clearCache() = synchronized(cache) { cache.clear() }

    suspend fun connection(context: Context): StarrConnection {
        val session = GlobalContext.get().get<SessionRepository>().currentSession.value
        val profile = StarrClient.profile(session) ?: error("Connect to Starr in Settings first.")
        return StarrClient.load(context, profile) ?: error("Connect to Starr in Settings first.")
    }

    suspend fun page(context: Context, mode: String, page: Int, genre: Int?): StarrPage = withContext(Dispatchers.IO) {
        require(mode in setOf("best","gems","variety","explore","different","genre","browse"))
        val connection = connection(context)
        val key = CacheKey(connection.address, connection.code, StarrClient.revision.value, mode, page, genre)
        synchronized(cache) {
            cache[key]?.takeIf { android.os.SystemClock.elapsedRealtime() - it.at < 300_000 }?.let {
                return@withContext it.page
            }
        }
        val data = StarrClient.request(connection, "/discover?mode=$mode&page=$page" +
            (genre?.let { "&genre=$it" } ?: ""), maxBytes = 2 * 1024 * 1024, timeout = 30000)
        val films = data.getJSONArray("films")
        val result = StarrPage((0 until films.length()).map { StarrFilm(films.getJSONObject(it).toString()) },
            data.getInt("total"), data.getInt("page"), data.getInt("pageSize"),
            data.optBoolean("libraryAvailable"), data.optInt("genre",28))
        synchronized(cache) { cache[key] = CachedPage(result, android.os.SystemClock.elapsedRealtime()) }
        result
    }

    suspend fun search(context: Context, query: String): List<StarrFilm> = withContext(Dispatchers.IO) {
        if (query.length < 2) return@withContext emptyList()
        val session = GlobalContext.get().get<SessionRepository>().currentSession.value
        if (!StarrClient.hasConnection(context, session)) return@withContext emptyList()
        val result = StarrClient.request(connection(context), "/search?q=" +
            java.net.URLEncoder.encode(query.take(160), "UTF-8"), maxBytes = 2 * 1024 * 1024, timeout = 8000)
        val films = result.getJSONArray("films")
        (0 until films.length()).map { StarrFilm(films.getJSONObject(it).toString()) }
    }

    suspend fun poster(context: Context, id: Long): String? = withContext(Dispatchers.IO) {
        val session = GlobalContext.get().get<SessionRepository>().currentSession.value
        if (!StarrClient.hasConnection(context, session)) return@withContext null
        StarrClient.request(connection(context), "/movies/$id/poster")
            .optString("poster").takeIf { it.matches(Regex("/[A-Za-z0-9_.-]+")) }
            ?.let { "https://image.tmdb.org/t/p/w500" + it }
    }

    suspend fun people(context: Context, film: StarrFilm): JSONObject = withContext(Dispatchers.IO) {
        StarrClient.request(connection(context), "/movies/${film.id}/people", maxBytes = 256 * 1024, timeout = 30000)
    }

    suspend fun downloadQuality(context: Context, film: StarrFilm, quality: String): JSONObject = withContext(Dispatchers.IO) {
        require(quality in setOf("720p", "1080p", "4k"))
        StarrClient.request(connection(context), "/movies/${film.id}/download",
            body = mapOf("quality" to quality, "recommendation_offer" to film.offer), timeout = 120000).also { clearCache() }
    }

    suspend fun options(context: Context): JSONObject = withContext(Dispatchers.IO) {
        StarrClient.request(connection(context), "/download-options", maxBytes = 128 * 1024, timeout = 30000)
    }

    suspend fun download(context: Context, film: StarrFilm, profile: Int, root: String, tags: JSONArray): JSONObject =
        withContext(Dispatchers.IO) {
            StarrClient.request(connection(context), "/movies/${film.id}/download",
                body = mapOf("profile" to profile.toString(), "root" to root, "tags" to tags.toString(),
                    "recommendation_offer" to film.offer), timeout = 120000).also { clearCache() }
        }
}
