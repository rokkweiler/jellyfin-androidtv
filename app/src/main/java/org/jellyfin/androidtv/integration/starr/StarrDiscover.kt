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
    val inLibrary = !data.isNull("inLibrary") && data.optBoolean("inLibrary")
    val offer = data.optString("recommendationOffer").takeUnless { it == "null" }.orEmpty()
    val posterUrl = data.optString("poster").takeIf { it.matches(Regex("/[A-Za-z0-9_.-]+")) }
        ?.let { "https://image.tmdb.org/t/p/w500" + it }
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
    suspend fun connection(context: Context): StarrConnection {
        val session = GlobalContext.get().get<SessionRepository>().currentSession.value
        val profile = StarrClient.profile(session) ?: error("Connect to Starr in Settings first.")
        return StarrClient.load(context, profile) ?: error("Connect to Starr in Settings first.")
    }

    suspend fun page(context: Context, mode: String, page: Int, genre: Int?): StarrPage = withContext(Dispatchers.IO) {
        require(mode in setOf("best","gems","variety","explore","different","genre","browse"))
        val data = StarrClient.request(connection(context), "/discover?mode=$mode&page=$page" +
            (genre?.let { "&genre=$it" } ?: ""), maxBytes = 2 * 1024 * 1024, timeout = 30000)
        val films = data.getJSONArray("films")
        StarrPage((0 until films.length()).map { StarrFilm(films.getJSONObject(it).toString()) },
            data.getInt("total"), data.getInt("page"), data.getInt("pageSize"),
            data.optBoolean("libraryAvailable"), data.optInt("genre",28))
    }

    suspend fun options(context: Context): JSONObject = withContext(Dispatchers.IO) {
        StarrClient.request(connection(context), "/download-options", maxBytes = 128 * 1024, timeout = 30000)
    }

    suspend fun download(context: Context, film: StarrFilm, profile: Int, root: String, tags: JSONArray): JSONObject =
        withContext(Dispatchers.IO) {
            StarrClient.request(connection(context), "/movies/${film.id}/download",
                body = mapOf("profile" to profile.toString(), "root" to root, "tags" to tags.toString(),
                    "recommendation_offer" to film.offer), timeout = 120000)
        }
}
