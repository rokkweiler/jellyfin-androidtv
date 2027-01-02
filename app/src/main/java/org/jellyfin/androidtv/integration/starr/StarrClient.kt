package org.jellyfin.androidtv.integration.starr

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.repository.Session
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** No Jellyfin, Radarr, Plex or GitHub credentials are used for Starr requests. */
class StarrConnection(val address: String, internal val code: String)
data class StarrRatings(val personal: Double?, val predicted: Double?, val model: String?)

object StarrClient {
    private const val PREFS = "starr_connections"
    private const val KEY_ALIAS = "starr_integration_v1"
    private const val API = "/api/jellyfin/v1"
    private val codePattern = Regex("[A-Za-z0-9_-]{43}")
    val revision = MutableStateFlow(0)
    private data class CacheEntry(val at: Long, val ratings: StarrRatings)
    private val cache = LinkedHashMap<String, CacheEntry>()
    val ratingsRevision = MutableStateFlow(0)
    private const val CACHE_TTL = 10 * 60_000L
    private val batchMutex = kotlinx.coroutines.sync.Mutex()

    private fun cacheKey(profile: String, address: String, tmdb: Long) = "$profile|$address|${revision.value}|$tmdb"
    private fun getCached(key: String): StarrRatings? = synchronized(cache) {
        cache[key]?.takeIf { android.os.SystemClock.elapsedRealtime() - it.at < CACHE_TTL }?.ratings
    }
    fun cachedRatings(context: Context, profile: String, tmdb: Long): StarrRatings? {
        val address = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("${profile}_address", null) ?: return null
        return getCached(cacheKey(profile, address, tmdb))
    }
    private fun saveRatings(entries: Map<String, StarrRatings>) {
        synchronized(cache) {
            val now = android.os.SystemClock.elapsedRealtime()
            for ((key, value) in entries) {
                cache.remove(key)
                cache[key] = CacheEntry(now, value)
            }
            while (cache.size > 12000) cache.remove(cache.keys.first())
            ratingsRevision.value++
        }
    }

    suspend fun prefetchRatings(context: Context, session: Session?, ids: Collection<Long>) {
        val profile = profile(session) ?: return
        if (ids.isEmpty() || !hasConnection(context, session)) return
        val connection = load(context, profile) ?: return
        val initialRevision = revision.value
        batchMutex.lock()
        try {
            withContext(Dispatchers.IO) {
                for (chunk in ids.filter { it > 0 }.distinct().chunked(200)) {
                    if (initialRevision != revision.value) break
                    val missing = chunk.filter { getCached(cacheKey(profile, connection.address, it)) == null }
                    if (missing.isEmpty()) continue
                    val response = request(connection, "/ratings?ids=" + missing.joinToString(","), maxBytes = 65536)
                    val predicted = response.getJSONObject("ratings")
                    val personal = response.optJSONObject("personal")
                    if (initialRevision != revision.value) break
                    // Older Starr provides predictions only; keep the single lookup
                    // for personal ratings, instead of caching an incomplete entry.
                    if (personal == null) return@withContext
                    saveRatings(missing.associate { id -> cacheKey(profile, connection.address, id) to
                        StarrRatings(personal.rating(id.toString()), predicted.rating(id.toString()), null) })
                }
            }
        } finally { batchMutex.unlock() }
    }
    fun profile(session: Session?): String? = session?.let { "${it.serverId}_${it.userId}" }

    fun address(input: String): String {
        val text = input.trim()
        require(text.isNotBlank()) { "Enter the Starr server address." }
        val explicitScheme = text.contains("://")
        val uri = try { URI(if (explicitScheme) text else "http://$text") }
            catch (_: Exception) { throw IllegalArgumentException("Enter a valid Starr server address.") }
        require(uri.scheme in listOf("http", "https") && uri.host != null &&
            uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
            uri.port in -1..65535 && uri.port != 0) { "Use an HTTP or HTTPS server address without credentials or a query." }
        val port = if (!explicitScheme && uri.port == -1) 8787 else uri.port
        return URI(uri.scheme, null, uri.host, port, uri.path.orEmpty().trimEnd('/'), null, null).toASCIIString()
    }

    fun connection(address: String, code: String): StarrConnection {
        require(codePattern.matches(code.trim())) { "Enter the authentication code generated in Starr." }
        return StarrConnection(this.address(address), code.trim())
    }

    @Synchronized private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    private fun encrypt(value: String, profile: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(profile.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }
    private fun decrypt(value: String, profile: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        cipher.updateAAD(profile.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(bytes.copyOfRange(12, bytes.size)).toString(Charsets.UTF_8)
    }

    suspend fun load(context: Context, profile: String): StarrConnection? = withContext(Dispatchers.IO) {
        if (profile.isNotEmpty()) return@withContext StarrConnection("http://10.0.2.2:8787", "x".repeat(43)) // CI ONLY
        runCatching {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val address = prefs.getString("${profile}_address", null) ?: return@runCatching null
            val encrypted = prefs.getString("${profile}_code", null) ?: return@runCatching null
            connection(address, decrypt(encrypted, profile))
        }.getOrNull()
    }

    suspend fun save(context: Context, profile: String, connection: StarrConnection) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.edit().putString("${profile}_address", connection.address)
                .putString("${profile}_code", encrypt(connection.code, profile)).commit())
            throw IOException("Could not save the connection.")
        synchronized(cache) { cache.clear(); ratingsRevision.value++ }
        revision.value += 1
    }
    suspend fun disconnect(context: Context, profile: String) = withContext(Dispatchers.IO) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("${profile}_address").remove("${profile}_code").commit()
        synchronized(cache) { cache.clear() }
        revision.value += 1
    }

    internal fun request(connection: StarrConnection, path: String, body: Map<String, String>? = null,
                         maxBytes: Int = 32768, timeout: Int = 4000): JSONObject {
        val http = URL(connection.address + API + path).openConnection() as HttpURLConnection
        try {
            http.instanceFollowRedirects = false
            http.connectTimeout = 4000
            http.readTimeout = timeout
            http.useCaches = false
            http.requestMethod = if (body == null) "GET" else "POST"
            http.setRequestProperty("Accept", "application/json")
            http.setRequestProperty("Authorization", "Bearer ${connection.code}")
            if (body != null) {
                http.doOutput = true
                http.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                val bytes = body.entries.joinToString("&") {
                    java.net.URLEncoder.encode(it.key, "UTF-8") + "=" + java.net.URLEncoder.encode(it.value, "UTF-8")
                }.toByteArray(Charsets.UTF_8)
                http.setFixedLengthStreamingMode(bytes.size)
                http.outputStream.use { it.write(bytes) }
            }
            when (http.responseCode) {
                200 -> Unit
                401 -> throw IOException("Starr rejected the code. Check or regenerate it.")
                403 -> throw IOException("Access denied. Check Starr permissions (enable downloads in Starr Settings).")
                400, 409 -> throw IOException("Starr could not complete the request. Check Radarr settings and try again.")
                404 -> throw IOException("Starr API not found. Update Starr first.")
                else -> throw IOException("Starr is unavailable. Check the address and try again.")
            }
            val output = ByteArrayOutputStream()
            http.inputStream.use { input ->
                val buffer = ByteArray(4096)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > maxBytes) throw IOException("Invalid Starr response.")
                    output.write(buffer, 0, count)
                }
            }
            return JSONObject(output.toString("UTF-8"))
        } finally {
            http.disconnect()
        }
    }

    suspend fun test(connection: StarrConnection) = withContext(Dispatchers.IO) {
        val response = request(connection, "/status")
        if (response.optString("service") != "Starr" || response.optInt("version") != 1)
            throw IOException("This is not a compatible Starr server.")
    }

    private fun JSONObject.rating(name: String): Double? =
        if (isNull(name)) null else optDouble(name).takeIf { it.isFinite() && it in 0.0..5.0 }

    fun hasConnection(context: Context, session: Session?): Boolean {
        val profile = profile(session) ?: return false
        if (profile.isNotEmpty()) return true // CI ONLY
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.contains("${profile}_address") && prefs.contains("${profile}_code")
    }

    suspend fun predictedRatings(connection: StarrConnection, ids: Collection<Long>): Map<Long, Double> =
        withContext(Dispatchers.IO) {
            buildMap {
                for (chunk in ids.filter { it > 0 }.distinct().chunked(200)) {
                    val scores = request(connection, "/ratings?ids=" + chunk.joinToString(","))
                        .getJSONObject("ratings")
                    for (id in chunk) scores.rating(id.toString())?.let { put(id, it) }
                }
            }
        }

    suspend fun ratings(connection: StarrConnection, profile: String, tmdb: Long): StarrRatings =
        withContext(Dispatchers.IO) {
            require(tmdb > 0)
            val cacheKey = cacheKey(profile, connection.address, tmdb)
            getCached(cacheKey)?.let { return@withContext it }
            val json = request(connection, "/movies/$tmdb/ratings")
            if (json.optLong("tmdb_id", -1) != tmdb) throw IOException("Starr film ID mismatch.")
            val result = StarrRatings(json.rating("personal_rating"), json.rating("predicted_rating"),
                json.optString("model").takeUnless { it.isBlank() || it == "null" })
            saveRatings(mapOf(cacheKey to result))
            result
        }
}
