package org.jellyfin.androidtv.integration.starr

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class StarrDownload(row: JSONObject) {
    val hash = row.getString("hash")
    val group = row.optString("group", hash)
    val title = row.optString("title")
    val name = row.optString("name")
    val film = row.optJSONObject("film")?.let { StarrFilm(it.toString()) }
    val posterUrl = film?.posterUrl ?: row.optString("poster")
        .takeIf { it.matches(Regex("/[A-Za-z0-9_.-]+")) }
        ?.let { "https://image.tmdb.org/t/p/w500" + it }
    val cardPosterUrl = posterUrl?.replace("/t/p/w500/", "/t/p/w342/")
    val progress = row.optDouble("progress", 0.0).takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)?.toFloat() ?: 0f
    val speed = row.optLong("speed", 0)
    val size = row.optLong("size", -1).takeIf { it >= 0 }
    val left = row.optLong("left", -1).takeIf { it >= 0 }
    val eta = row.optLong("eta", -1).takeIf { it >= 0 }
    val status = row.optString("status")
    val paused = if (row.isNull("paused")) status in setOf("stopped", "error") else row.optBoolean("paused")
    val quality = row.optString("quality").takeUnless { it.isBlank() || it == "null" }
        ?: Regex("(?i)(2160p|1080[pi]|720p|480p|4k|UHD)").find(name)?.value.orEmpty()
}

data class StarrDownloadQueue(val items: List<StarrDownload>, val speed: Long?, val free: Long?,
                             val count: Int, val controls: Boolean, val deletion: Boolean = false)

data class StarrDeleteChoice(val token: String, val action: String, val manager: String, val count: Int)

object StarrDownloads {
    suspend fun libraryDeletePlan(context: Context, manager: String, provider: String): List<StarrDeleteChoice> = withContext(Dispatchers.IO) {
        val data = StarrClient.request(StarrDiscover.connection(context), "/library/delete-plan",
            body = mapOf("manager" to manager, "provider" to provider), timeout = 60000)
        val options = data.getJSONArray("options")
        (0 until options.length()).map { index ->
            val option = options.getJSONObject(index)
            StarrDeleteChoice(option.getString("token"), option.getString("action"), option.optString("manager"), option.optInt("count", 1))
        }
    }
    suspend fun deleteLibrary(context: Context, token: String) = withContext(Dispatchers.IO) {
        val data = StarrClient.request(StarrDiscover.connection(context), "/library/delete",
            body = mapOf("token" to token), timeout = 120000)
        check(data.optBoolean("ok"))
        StarrDiscover.clearCache()
    }

    suspend fun deletePlan(context: Context, hash: String): List<StarrDeleteChoice> = withContext(Dispatchers.IO) {
        require(hash.matches(Regex("[0-9a-f]{40}|[0-9a-f]{64}")))
        val data = StarrClient.request(StarrDiscover.connection(context), "/queue/delete-plan",
            body = mapOf("hash" to hash), timeout = 60000)
        val options = data.getJSONArray("options")
        (0 until options.length()).map { index ->
            val option = options.getJSONObject(index)
            StarrDeleteChoice(option.getString("token"), option.getString("action"),
                option.optString("manager"), option.optInt("count", 1))
        }
    }

    suspend fun delete(context: Context, token: String) = withContext(Dispatchers.IO) {
        require(token.matches(Regex("[A-Za-z0-9_-]{32}")))
        val result = StarrClient.request(StarrDiscover.connection(context), "/queue/delete",
            body = mapOf("token" to token), timeout = 120000)
        check(result.optBoolean("ok"))
        StarrDiscover.clearCache()
    }

    suspend fun snapshot(context: Context): StarrDownloadQueue = withContext(Dispatchers.IO) {
        val data = StarrClient.request(StarrDiscover.connection(context), "/queue", maxBytes = 4 * 1024 * 1024, timeout = 15000)
        val rows = data.getJSONArray("items")
        StarrDownloadQueue((0 until rows.length()).map { StarrDownload(rows.getJSONObject(it)) },
            data.optLong("speed", -1).takeIf { it >= 0 }, data.optLong("free", -1).takeIf { it >= 0 },
            data.optInt("count", rows.length()), data.optBoolean("controls"), data.optBoolean("deletion"))
    }

    suspend fun power(context: Context, hash: String, run: Boolean) = withContext(Dispatchers.IO) {
        require(hash.matches(Regex("[0-9a-f]{40}|[0-9a-f]{64}")))
        val data = StarrClient.request(StarrDiscover.connection(context), "/queue/power",
            body = mapOf("hash" to hash, "action" to if (run) "start" else "stop"), timeout = 30000)
        check(data.optBoolean("ok")) { "Starr could not change this download." }
    }
}
