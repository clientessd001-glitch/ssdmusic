package com.app.musica

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.concurrent.TimeUnit

data class Track(
    val title: String,
    val artist: String,
    val url: String,
    val thumbnailUrl: String,
    val duration: Long,
    val isPodcast: Boolean = false
)

data class Album(
    val title: String,
    val artist: String,
    val url: String,
    val thumbnailUrl: String
)

data class Artist(
    val name: String,
    val url: String,
    val thumbnailUrl: String
)

data class SearchResults(
    val songs: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList()
)

data class HomeFeed(
    val newAlbums: List<Album> = emptyList(),
    val trendingSongs: List<Track> = emptyList(),
    val suggestedBands: List<Artist> = emptyList()
)

object YouTubeService {
    private var initialized = false

    @Synchronized
    private fun ensureInit() {
        if (!initialized) {
            NewPipe.init(OkHttpDownloader())
            initialized = true
        }
    }

    suspend fun loadHomeFeed(): HomeFeed = coroutineScope {
        ensureInit()
        val albumsDeferred = async { runCatching { searchAlbums("lançamentos álbuns Brasil") }.getOrDefault(emptyList()) }
        val songsDeferred = async { runCatching { searchSongs("músicas em alta lançamentos Brasil") }.getOrDefault(emptyList()) }
        val bandsDeferred = async { runCatching { searchArtists("bandas artistas Brasil") }.getOrDefault(emptyList()) }

        HomeFeed(
            newAlbums = albumsDeferred.await().take(12),
            trendingSongs = songsDeferred.await().take(15),
            suggestedBands = bandsDeferred.await().take(12)
        )
    }

    suspend fun searchAll(query: String): SearchResults = coroutineScope {
        ensureInit()
        val songsDeferred = async { runCatching { searchSongs(query) }.getOrDefault(emptyList()) }
        val albumsDeferred = async { runCatching { searchAlbums(query) }.getOrDefault(emptyList()) }
        val artistsDeferred = async { runCatching { searchArtists(query) }.getOrDefault(emptyList()) }

        SearchResults(
            songs = songsDeferred.await(),
            albums = albumsDeferred.await(),
            artists = artistsDeferred.await()
        )
    }

    suspend fun searchSongs(query: String): List<Track> = withContext(Dispatchers.IO) {
        ensureInit()
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf("music_songs"), "")
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .map { item ->
                Track(
                    title = item.name ?: "Sem título",
                    artist = item.uploaderName ?: "Desconhecido",
                    url = item.url,
                    thumbnailUrl = item.thumbnails.lastOrNull()?.url ?: "",
                    duration = item.duration
                )
            }
    }

    suspend fun searchPodcasts(query: String): List<Track> = withContext(Dispatchers.IO) {
        ensureInit()
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf("videos"), "")
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .filter { it.duration > 300 } // Episódios com mais de 5 minutos
            .map { item ->
                Track(
                    title = item.name ?: "Episódio",
                    artist = item.uploaderName ?: "Podcast",
                    url = item.url,
                    thumbnailUrl = item.thumbnails.lastOrNull()?.url ?: "",
                    duration = item.duration,
                    isPodcast = true
                )
            }
    }

    suspend fun searchAlbums(query: String): List<Album> = withContext(Dispatchers.IO) {
        ensureInit()
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf("music_albums"), "")
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<PlaylistInfoItem>()
            .map { item ->
                Album(
                    title = item.name ?: "Álbum sem título",
                    artist = item.uploaderName ?: "Artista",
                    url = item.url,
                    thumbnailUrl = item.thumbnails.lastOrNull()?.url ?: ""
                )
            }
    }

    suspend fun searchArtists(query: String): List<Artist> = withContext(Dispatchers.IO) {
        ensureInit()
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf("music_artists"), "")
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<ChannelInfoItem>()
            .map { item ->
                Artist(
                    name = item.name ?: "Artista",
                    url = item.url,
                    thumbnailUrl = item.thumbnails.lastOrNull()?.url ?: ""
                )
            }
    }

    suspend fun getAlbumTracks(albumUrl: String): List<Track> = withContext(Dispatchers.IO) {
        ensureInit()
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, albumUrl)
        info.relatedItems.map { item ->
            Track(
                title = item.name ?: "Sem título",
                artist = item.uploaderName ?: info.uploaderName ?: "Desconhecido",
                url = item.url,
                thumbnailUrl = item.thumbnails.lastOrNull()?.url ?: info.thumbnails.lastOrNull()?.url ?: "",
                duration = item.duration
            )
        }
    }

    suspend fun getAudioUrl(videoUrl: String): String? = withContext(Dispatchers.IO) {
        ensureInit()
        val info = StreamInfo.getInfo(ServiceList.YouTube, videoUrl)
        val bestAudio = info.audioStreams
            .sortedByDescending { it.averageBitrate }
            .firstOrNull { it.format?.suffix == "m4a" }
            ?: info.audioStreams.maxByOrNull { it.averageBitrate }
        bestAudio?.content
    }

    suspend fun getVideoUrl(videoUrl: String): String? = withContext(Dispatchers.IO) {
        ensureInit()
        val info = StreamInfo.getInfo(ServiceList.YouTube, videoUrl)
        val bestVideo = info.videoStreams
            .firstOrNull { it.resolution == "720p" && it.format?.suffix == "mp4" }
            ?: info.videoStreams.firstOrNull { it.format?.suffix == "mp4" }
            ?: info.videoStreams.firstOrNull()
        bestVideo?.content
    }
}

private class OkHttpDownloader : Downloader() {
    private val client = OkHttpClient.Builder()
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun execute(request: Request): Response {
        val builder = okhttp3.Request.Builder()
            .url(request.url())
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0")

        request.headers().forEach { (key, values) ->
            builder.removeHeader(key)
            values.forEach { value -> builder.addHeader(key, value) }
        }

        val data = request.dataToSend()
        val body = data?.toRequestBody(null)
        builder.method(request.httpMethod(), body)

        client.newCall(builder.build()).execute().use { res ->
            if (res.code == 429) {
                throw ReCaptchaException("reCaptcha Challenge requested", request.url())
            }
            val bodyString = res.body?.string()
            val latestUrl = res.request.url.toString()
            return Response(res.code, res.message, res.headers.toMultimap(), bodyString, latestUrl)
        }
    }
}
