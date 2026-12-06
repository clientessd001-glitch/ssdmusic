package com.app.musica

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class UserPlaylist(
    val id: String,
    val name: String,
    val tracks: List<Track>
)

data class UserProfile(
    val name: String,
    val genres: List<String>,
    val bands: List<String>
)

object LibraryManager {
    private const val PREFS = "app_musica_library"
    private const val KEY_FAV_TRACKS = "fav_tracks"
    private const val KEY_FAV_ARTISTS = "fav_artists"
    private const val KEY_PLAYLISTS = "user_playlists"
    private const val KEY_DOWNLOADS = "downloaded_tracks"
    private const val KEY_USER_PROFILE = "user_profile"
    private const val KEY_RECENT_ALBUMS = "recent_albums"
    private const val KEY_VOLUME_BOOST = "volume_boost_percent"

    private val client = OkHttpClient()

    private fun trackToJson(t: Track) = JSONObject().apply {
        put("title", t.title)
        put("artist", t.artist)
        put("url", t.url)
        put("thumbnailUrl", t.thumbnailUrl)
        put("duration", t.duration)
        put("isPodcast", t.isPodcast)
    }

    private fun jsonToTrack(o: JSONObject) = Track(
        title = o.optString("title"),
        artist = o.optString("artist"),
        url = o.optString("url"),
        thumbnailUrl = o.optString("thumbnailUrl"),
        duration = o.optLong("duration", 0L),
        isPodcast = o.optBoolean("isPodcast", false)
    )

    // --- Perfil e Gostos do Usuário ---
    fun loadUserProfile(context: Context): UserProfile? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_USER_PROFILE, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val gArr = o.optJSONArray("genres") ?: JSONArray()
            val bArr = o.optJSONArray("bands") ?: JSONArray()
            UserProfile(
                name = o.optString("name", ""),
                genres = List(gArr.length()) { gArr.getString(it) },
                bands = List(bArr.length()) { bArr.getString(it) }
            )
        }.getOrNull()
    }

    fun saveUserProfile(context: Context, profile: UserProfile) {
        val obj = JSONObject().apply {
            put("name", profile.name)
            put("genres", JSONArray().apply { profile.genres.forEach { put(it) } })
            put("bands", JSONArray().apply { profile.bands.forEach { put(it) } })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USER_PROFILE, obj.toString())
            .apply()
    }

    // --- Últimos Álbuns Ouvidos ---
    fun loadRecentAlbums(context: Context): List<Album> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_RECENT_ALBUMS, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Album(
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                    url = o.optString("url"),
                    thumbnailUrl = o.optString("thumbnailUrl")
                )
            }.filter { it.title.isNotBlank() && it.url.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun saveRecentAlbum(context: Context, album: Album, maxItems: Int = 15): List<Album> {
        val current = loadRecentAlbums(context).filterNot { it.url == album.url }
        val updated = (listOf(album) + current).take(maxItems)
        val arr = JSONArray().apply {
            updated.forEach { a ->
                put(JSONObject().apply {
                    put("title", a.title)
                    put("artist", a.artist)
                    put("url", a.url)
                    put("thumbnailUrl", a.thumbnailUrl)
                })
            }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECENT_ALBUMS, arr.toString())
            .apply()
        return updated
    }

    // --- Volume Extra (Booster 0..100%) ---
    fun loadVolumeBoost(context: Context): Int {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_VOLUME_BOOST, 0)
            .coerceIn(0, 100)
    }

    fun saveVolumeBoost(context: Context, boostPercent: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_VOLUME_BOOST, boostPercent.coerceIn(0, 100))
            .apply()
    }

    // --- Músicas Favoritas ---
    fun loadFavoriteTracks(context: Context): List<Track> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_FAV_TRACKS, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { jsonToTrack(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun saveFavoriteTracks(context: Context, tracks: List<Track>) {
        val arr = JSONArray().apply { tracks.forEach { put(trackToJson(it)) } }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_FAV_TRACKS, arr.toString()).apply()
    }

    // --- Artistas Favoritos ---
    fun loadFavoriteArtists(context: Context): List<Artist> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_FAV_ARTISTS, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Artist(o.optString("name"), o.optString("url"), o.optString("thumbnailUrl"))
            }
        }.getOrDefault(emptyList())
    }

    fun saveFavoriteArtists(context: Context, artists: List<Artist>) {
        val arr = JSONArray().apply {
            artists.forEach { a ->
                put(JSONObject().apply {
                    put("name", a.name)
                    put("url", a.url)
                    put("thumbnailUrl", a.thumbnailUrl)
                })
            }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_FAV_ARTISTS, arr.toString()).apply()
    }

    // --- Playlists Próprias ---
    fun loadPlaylists(context: Context): List<UserPlaylist> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PLAYLISTS, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val tArr = o.optJSONArray("tracks") ?: JSONArray()
                val tracks = List(tArr.length()) { j -> jsonToTrack(tArr.getJSONObject(j)) }
                UserPlaylist(o.optString("id"), o.optString("name"), tracks)
            }
        }.getOrDefault(emptyList())
    }

    fun savePlaylists(context: Context, playlists: List<UserPlaylist>) {
        val arr = JSONArray().apply {
            playlists.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("tracks", JSONArray().apply { p.tracks.forEach { put(trackToJson(it)) } })
                })
            }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_PLAYLISTS, arr.toString()).apply()
    }

    // --- Downloads Offline ---
    private fun fileNameForUrl(url: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(url.toByteArray())
        return digest.joinToString("") { "%02x".format(it) } + ".m4a"
    }

    fun getOfflineFile(context: Context, videoUrl: String): File? {
        val file = File(File(context.filesDir, "offline"), fileNameForUrl(videoUrl))
        return if (file.exists() && file.length() > 0) file else null
    }

    fun loadDownloadedTracks(context: Context): List<Track> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_DOWNLOADS, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { jsonToTrack(arr.getJSONObject(it)) }
                .filter { getOfflineFile(context, it.url) != null }
        }.getOrDefault(emptyList())
    }

    private fun saveDownloadedTracks(context: Context, tracks: List<Track>) {
        val arr = JSONArray().apply { tracks.forEach { put(trackToJson(it)) } }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_DOWNLOADS, arr.toString()).apply()
    }

    suspend fun downloadTrack(context: Context, track: Track): Boolean = withContext(Dispatchers.IO) {
        try {
            val audioUrl = YouTubeService.getAudioUrl(track.url) ?: return@withContext false
            val dir = File(context.filesDir, "offline").apply { mkdirs() }
            val outFile = File(dir, fileNameForUrl(track.url))

            val request = Request.Builder().url(audioUrl).build()
            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) return@withContext false
                res.body?.byteStream()?.use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output) }
                }
            }

            val current = loadDownloadedTracks(context).filterNot { it.url == track.url }
            saveDownloadedTracks(context, listOf(track) + current)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun deleteDownload(context: Context, track: Track): List<Track> {
        getOfflineFile(context, track.url)?.delete()
        val updated = loadDownloadedTracks(context).filterNot { it.url == track.url }
        saveDownloadedTracks(context, updated)
        return updated
    }

    // --- Progresso de Podcasts ---
    fun savePodcastProgress(context: Context, videoUrl: String, positionMs: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong("pod_pos_$videoUrl", positionMs)
            .apply()
    }

    fun getPodcastProgress(context: Context, videoUrl: String): Long {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong("pod_pos_$videoUrl", 0L)
    }
}
