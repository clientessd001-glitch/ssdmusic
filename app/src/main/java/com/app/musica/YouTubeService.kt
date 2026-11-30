package com.app.musica

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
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
    val duration: Long
)

data class Album(
    val title: String,
    val artist: String,
    val url: String,
    val thumbnailUrl: String
)

data class SearchResults(
    val songs: List<Track> = emptyList(),
    val albums: List<Album> = emptyList()
)

object YouTubeService {
    private var initialized = false

    private fun ensureInit() {
        if (!initialized) {
            NewPipe.init(OkHttpDownloader())
            initialized = true
        }
    }

    suspend fun searchAll(query: String): SearchResults = coroutineScope {
        val songsDeferred = async { searchSongs(query) }
        val albumsDeferred = async { searchAlbums(query) }
        SearchResults(
            songs = songsDeferred.await(),
            albums = albumsDeferred.await()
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

    suspend fun getAlbumTracks(albumUrl: String): List<Track> = withContext(Dispatchers.IO) {
        ensureInit()
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, albumUrl)
        info.relatedItems.map { item ->
            Track(
                title = item.name ?: "Sem título",
                artist = item.uploaderName ?: info.uploaderName ?: "Desconhecido",
                url = item.url,
                thumbnailUrl = item.thumbnails.lastOrNull()?.url
                    ?: info.thumbnails.lastOrNull()?.url
                    ?: "",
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
