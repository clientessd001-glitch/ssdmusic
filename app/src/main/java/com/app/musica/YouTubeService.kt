package com.app.musica

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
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
    val forYouAlbums: List<Album> = emptyList(),
    val musicMixes: List<Album> = emptyList(),
    val similarBands: List<Artist> = emptyList(),
    val similarBandsTitle: String = "No mesmo estilo",
    val trendingSongs: List<Track> = emptyList(),
    val suggestedBands: List<Artist> = emptyList()
)

private class OkHttpDownloader : Downloader() {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    override fun execute(request: Request): Response {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val dataToSend = request.dataToSend()

        val requestBody = when {
            dataToSend != null -> dataToSend.toRequestBody(null)
            httpMethod == "POST" || httpMethod == "PUT" -> ByteArray(0).toRequestBody(null)
            else -> null
        }

        val builder = okhttp3.Request.Builder()
            .method(httpMethod, requestBody)
            .url(url)
            .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0")

        request.headers().forEach { (headerName, headerValueList) ->
            builder.removeHeader(headerName)
            headerValueList.forEach { headerValue ->
                builder.addHeader(headerName, headerValue)
            }
        }

        val response = client.newCall(builder.build()).execute()
        if (response.code == 429) {
            response.close()
            throw ReCaptchaException("reCaptcha Challenge requested", url)
        }

        val responseBodyToReturn = response.body?.string()
        val latestUrl = response.request.url.toString()
        return Response(
            response.code,
            response.message,
            response.headers.toMultimap(),
            responseBodyToReturn,
            latestUrl
        )
    }
}

object YouTubeService {
    @Volatile
    private var initialized = false

    @Synchronized
    private fun ensureInit() {
        if (!initialized) {
            NewPipe.init(OkHttpDownloader(), Localization("pt", "BR"), ContentCountry("BR"))
            initialized = true
        }
    }

    private fun bestThumb(images: List<Image>): String {
        return images.maxByOrNull { it.width }?.url
            ?: images.firstOrNull()?.url
            ?: ""
    }

    suspend fun searchSongs(query: String): List<Track> = withContext(Dispatchers.IO) {
        ensureInit()
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf("videos"), "")
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .filter { it.duration > 0 }
            .map { item ->
                Track(
                    title = item.name.orEmpty(),
                    artist = item.uploaderName.orEmpty(),
                    url = item.url.orEmpty(),
                    thumbnailUrl = bestThumb(item.thumbnails),
                    duration = item.duration,
                    isPodcast = false
                )
            }
    }

    suspend fun searchPodcasts(query: String): List<Track> = withContext(Dispatchers.IO) {
        ensureInit()
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf("videos"), "")
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .filter { it.duration > 0 }
            .map { item ->
                Track(
                    title = item.name.orEmpty(),
                    artist = item.uploaderName.orEmpty(),
                    url = item.url.orEmpty(),
                    thumbnailUrl = bestThumb(item.thumbnails),
                    duration = item.duration,
                    isPodcast = true
                )
            }
    }

    suspend fun searchAlbums(query: String): List<Album> = withContext(Dispatchers.IO) {
        ensureInit()
        val extractor = ServiceList.YouTube.getSearchExtractor("$query album", listOf("playlists"), "")
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<PlaylistInfoItem>()
            .map { item ->
                Album(
                    title = item.name.orEmpty(),
                    artist = item.uploaderName.orEmpty(),
                    url = item.url.orEmpty(),
                    thumbnailUrl = bestThumb(item.thumbnails)
                )
            }
    }

    suspend fun searchMixes(query: String): List<Album> = withContext(Dispatchers.IO) {
        ensureInit()
        val extractor = ServiceList.YouTube.getSearchExtractor("$query mix playlist", listOf("playlists"), "")
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<PlaylistInfoItem>()
            .map { item ->
                Album(
                    title = item.name.orEmpty(),
                    artist = item.uploaderName.orEmpty(),
                    url = item.url.orEmpty(),
                    thumbnailUrl = bestThumb(item.thumbnails)
                )
            }
    }

    suspend fun searchArtists(query: String): List<Artist> = withContext(Dispatchers.IO) {
        ensureInit()
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf("channels"), "")
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<ChannelInfoItem>()
            .map { item ->
                Artist(
                    name = item.name.orEmpty(),
                    url = item.url.orEmpty(),
                    thumbnailUrl = bestThumb(item.thumbnails)
                )
            }
    }

    suspend fun searchAll(query: String): SearchResults = coroutineScope {
        ensureInit()
        val songsDeferred = async { runCatching { searchSongs(query) }.getOrDefault(emptyList()) }
        val albumsDeferred = async { runCatching { searchAlbums(query) }.getOrDefault(emptyList()) }
        val artistsDeferred = async { runCatching { searchArtists(query) }.getOrDefault(emptyList()) }

        SearchResults(
            songs = songsDeferred.await().take(20),
            albums = albumsDeferred.await().take(12),
            artists = artistsDeferred.await().take(12)
        )
    }

    suspend fun getAlbumTracks(albumUrl: String): List<Track> = withContext(Dispatchers.IO) {
        ensureInit()
        val extractor = ServiceList.YouTube.getPlaylistExtractor(albumUrl)
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .map { item ->
                Track(
                    title = item.name.orEmpty(),
                    artist = item.uploaderName.orEmpty(),
                    url = item.url.orEmpty(),
                    thumbnailUrl = bestThumb(item.thumbnails),
                    duration = item.duration.coerceAtLeast(0L),
                    isPodcast = false
                )
            }
    }

    suspend fun getAudioUrl(videoUrl: String): String? = withContext(Dispatchers.IO) {
        ensureInit()
        runCatching {
            val extractor = ServiceList.YouTube.getStreamExtractor(videoUrl)
            extractor.fetchPage()
            extractor.audioStreams
                .maxByOrNull { it.averageBitrate }
                ?.content
        }.getOrNull()
    }

    suspend fun getVideoUrl(videoUrl: String): String? = withContext(Dispatchers.IO) {
        ensureInit()
        runCatching {
            val extractor = ServiceList.YouTube.getStreamExtractor(videoUrl)
            extractor.fetchPage()
            extractor.videoStreams
                .filter { !it.isVideoOnly }
                .maxByOrNull { it.resolution.replace("p", "").toIntOrNull() ?: 0 }
                ?.content
        }.getOrNull()
    }

    suspend fun loadHomeFeed(
        profile: UserProfile? = null,
        selectedGenre: String = "Para Você"
    ): HomeFeed = coroutineScope {
        ensureInit()

        val albumsQuery: String
        val forYouAlbumsQuery: String
        val mixQuery: String
        val similarBandsQuery: String
        val similarTitle: String
        val songsQuery: String
        val bandsQuery: String

        if (selectedGenre != "Para Você") {
            albumsQuery = "lançamentos álbuns $selectedGenre"
            forYouAlbumsQuery = "melhores álbuns completos $selectedGenre"
            mixQuery = "as melhores de $selectedGenre"
            similarBandsQuery = "principais bandas cantores $selectedGenre"
            similarTitle = "No estilo de $selectedGenre"
            songsQuery = "músicas $selectedGenre em alta"
            bandsQuery = "bandas artistas $selectedGenre"
        } else if (profile != null && (profile.genres.isNotEmpty() || profile.bands.isNotEmpty())) {
            val favBand = profile.bands.shuffled().firstOrNull()
            val favGenre = profile.genres.shuffled().firstOrNull()
            val genreTerm = profile.genres.shuffled().take(2).joinToString(" ")
            val bandTerm = profile.bands.shuffled().take(2).joinToString(" ")
            val mainTerm = genreTerm.ifBlank { bandTerm }
            val songTerm = bandTerm.ifBlank { genreTerm }

            albumsQuery = "lançamentos álbuns $mainTerm"
            forYouAlbumsQuery = if (favBand != null) {
                "álbum completo $favBand ${favGenre.orEmpty()}".trim()
            } else {
                "melhores álbuns completos $mainTerm"
            }
            mixQuery = listOfNotNull(favBand, favGenre).joinToString(" ").ifBlank { mainTerm }

            if (favBand != null) {
                similarBandsQuery = "bandas cantores parecidos com $favBand"
                similarTitle = "Parecido com $favBand"
            } else {
                similarBandsQuery = "bandas artistas estilo $favGenre"
                similarTitle = "No mesmo estilo ($favGenre)"
            }

            songsQuery = "novidades músicas $songTerm"
            bandsQuery = "bandas artistas $mainTerm"
        } else {
            albumsQuery = "lançamentos álbuns Brasil"
            forYouAlbumsQuery = "álbuns mais ouvidos Brasil"
            mixQuery = "sucessos Brasil"
            similarBandsQuery = "cantores bandas em alta Brasil"
            similarTitle = "Artistas no mesmo ritmo"
            songsQuery = "músicas em alta lançamentos Brasil"
            bandsQuery = "bandas artistas Brasil"
        }

        val albumsDeferred = async { runCatching { searchAlbums(albumsQuery) }.getOrDefault(emptyList()) }
        val forYouAlbumsDeferred = async { runCatching { searchAlbums(forYouAlbumsQuery) }.getOrDefault(emptyList()) }
        val mixesDeferred = async { runCatching { searchMixes(mixQuery) }.getOrDefault(emptyList()) }
        val similarBandsDeferred = async { runCatching { searchArtists(similarBandsQuery) }.getOrDefault(emptyList()) }
        val songsDeferred = async { runCatching { searchSongs(songsQuery) }.getOrDefault(emptyList()) }
        val bandsDeferred = async { runCatching { searchArtists(bandsQuery) }.getOrDefault(emptyList()) }

        val newAlbumsList = albumsDeferred.await().take(12)
        val newAlbumUrls = newAlbumsList.map { it.url }.toSet()
        val rawForYou = forYouAlbumsDeferred.await()
        val filteredForYou = rawForYou.filterNot { it.url in newAlbumUrls }.ifEmpty { rawForYou }.take(12)

        val suggestedList = bandsDeferred.await().take(12)
        val suggestedUrls = suggestedList.map { it.url }.toSet()
        val rawSimilar = similarBandsDeferred.await()
        val filteredSimilar = rawSimilar.filterNot { it.url in suggestedUrls }.ifEmpty { rawSimilar }.take(12)

        HomeFeed(
            newAlbums = newAlbumsList,
            forYouAlbums = filteredForYou,
            musicMixes = mixesDeferred.await().take(12),
            similarBands = filteredSimilar,
            similarBandsTitle = similarTitle,
            trendingSongs = songsDeferred.await().take(15),
            suggestedBands = suggestedList
        )
    }
}
