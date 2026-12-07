package com.app.musica

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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

data class SimilarDiscovery(
    val title: String = "Bandas parecidas",
    val seedLabel: String = "",
    val bands: List<Artist> = emptyList(),
    val newReleases: List<Track> = emptyList()
)

data class HomeFeed(
    val newAlbums: List<Album> = emptyList(),
    val forYouAlbums: List<Album> = emptyList(),
    val musicMixes: List<Album> = emptyList(),
    val similarBands: List<Artist> = emptyList(),
    val similarBandsTitle: String = "No mesmo estilo",
    val similarSeedLabel: String = "",
    val similarNewReleases: List<Track> = emptyList(),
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

    private fun cleanArtistName(raw: String): String {
        return raw
            .replace(" - Topic", "", ignoreCase = true)
            .replace("VEVO", "", ignoreCase = true)
            .replace("Official", "", ignoreCase = true)
            .replace("Oficial", "", ignoreCase = true)
            .trim()
    }

    private fun normalizeKey(text: String): String {
        return cleanArtistName(text).lowercase().replace(Regex("\\s+"), " ")
    }

    private fun interleaveTracks(lists: List<List<Track>>, maxItems: Int = 18): List<Track> {
        val seenUrls = HashSet<String>()
        val seenTitles = HashSet<String>()
        val result = ArrayList<Track>(maxItems)
        val maxLen = lists.maxOfOrNull { it.size } ?: 0

        for (i in 0 until maxLen) {
            for (list in lists) {
                val track = list.getOrNull(i) ?: continue
                val titleKey = track.title.trim().lowercase()
                if (track.url.isNotBlank() && seenUrls.add(track.url) && seenTitles.add(titleKey)) {
                    result.add(track)
                    if (result.size >= maxItems) return result
                }
            }
        }
        return result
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

    /**
     * Descobre bandas parecidas no mesmo estilo e novidades (lançamentos) dessas bandas.
     */
    suspend fun discoverSimilar(
        seedBand: String? = null,
        seedGenre: String? = null,
        excludeNames: Set<String> = emptySet()
    ): SimilarDiscovery = coroutineScope {
        ensureInit()

        val cleanBand = seedBand?.let { cleanArtistName(it) }?.takeIf { it.isNotBlank() }
        val cleanGenre = seedGenre?.trim()?.takeIf { it.isNotBlank() && it != "Para Você" }
        val excludedKeys = excludeNames.map { normalizeKey(it) }.toMutableSet()
        if (cleanBand != null) excludedKeys.add(normalizeKey(cleanBand))

        val title = when {
            cleanBand != null -> "Parecido com $cleanBand"
            cleanGenre != null -> "No estilo de $cleanGenre"
            else -> "Bandas no mesmo ritmo"
        }
        val seedLabel = cleanBand ?: cleanGenre ?: "Em alta"

        val bandQueries = when {
            cleanBand != null -> listOfNotNull(
                "bandas parecidas com $cleanBand",
                "bands like $cleanBand",
                cleanBand,
                cleanGenre?.let { "bandas cantores $it" }
            )
            cleanGenre != null -> listOf(
                "melhores bandas cantores $cleanGenre",
                "artistas $cleanGenre oficial",
                "novas bandas $cleanGenre"
            )
            else -> listOf(
                "bandas cantores em alta Brasil",
                "artistas revelação música Brasil"
            )
        }

        val rawBands = bandQueries
            .map { q -> async { runCatching { searchArtists(q) }.getOrDefault(emptyList()) } }
            .awaitAll()
            .flatten()

        val seenBandKeys = HashSet<String>()
        val discoveredBands = rawBands.filter { artist ->
            val key = normalizeKey(artist.name)
            if (key.length < 2) return@filter false
            val isExcluded = excludedKeys.any { ex ->
                ex.isNotBlank() && (key == ex || (ex.length >= 4 && key.contains(ex)))
            }
            !isExcluded && seenBandKeys.add(key)
        }.shuffled().take(14)

        // Busca novidades direto das bandas parecidas encontradas + lançamentos no mesmo estilo
        val pickedBands = discoveredBands.take(3)
        val songQueries = ArrayList<String>()
        pickedBands.forEach { band ->
            val bName = cleanArtistName(band.name)
            if (bName.isNotBlank()) {
                songQueries.add("$bName lançamento")
            }
        }
        when {
            cleanBand != null && cleanGenre != null -> songQueries.add("novidades $cleanGenre estilo $cleanBand")
            cleanBand != null -> songQueries.add("músicas novas estilo $cleanBand")
            cleanGenre != null -> songQueries.add("lançamentos $cleanGenre 2026")
            else -> songQueries.add("lançamentos músicas 2026 Brasil")
        }

        val trackLists = songQueries
            .map { q -> async { runCatching { searchSongs(q).take(7) }.getOrDefault(emptyList()) } }
            .awaitAll()

        val newReleases = interleaveTracks(trackLists, maxItems = 18)

        SimilarDiscovery(
            title = title,
            seedLabel = seedLabel,
            bands = discoveredBands,
            newReleases = newReleases
        )
    }

    suspend fun loadHomeFeed(
        profile: UserProfile? = null,
        selectedGenre: String = "Para Você",
        favoriteArtists: List<Artist> = emptyList(),
        recentAlbums: List<Album> = emptyList()
    ): HomeFeed = coroutineScope {
        ensureInit()

        // Junta bandas do perfil + artistas favoritados + artistas dos últimos álbuns ouvidos
        val tasteBands = buildList {
            profile?.bands?.forEach { add(it) }
            favoriteArtists.forEach { add(it.name) }
            recentAlbums.forEach { add(it.artist) }
        }
            .map { cleanArtistName(it) }
            .filter { it.length >= 2 && !it.equals("YouTube", ignoreCase = true) }
            .distinctBy { it.lowercase() }

        val albumsQuery: String
        val forYouAlbumsQuery: String
        val mixQuery: String
        val songsQuery: String
        val bandsQuery: String
        val similarSeedBand: String?
        val similarSeedGenre: String?

        if (selectedGenre != "Para Você") {
            albumsQuery = "lançamentos álbuns $selectedGenre"
            forYouAlbumsQuery = "melhores álbuns completos $selectedGenre"
            mixQuery = "as melhores de $selectedGenre"
            songsQuery = "músicas $selectedGenre em alta"
            bandsQuery = "bandas artistas $selectedGenre"
            similarSeedBand = null
            similarSeedGenre = selectedGenre
        } else if (tasteBands.isNotEmpty() || (profile != null && profile.genres.isNotEmpty())) {
            val favBand = tasteBands.shuffled().firstOrNull()
            val favGenre = profile?.genres?.shuffled()?.firstOrNull()
            val genreTerm = profile?.genres?.shuffled()?.take(2)?.joinToString(" ").orEmpty()
            val bandTerm = tasteBands.shuffled().take(2).joinToString(" ")
            val mainTerm = genreTerm.ifBlank { bandTerm }
            val songTerm = bandTerm.ifBlank { genreTerm }

            albumsQuery = "lançamentos álbuns $mainTerm"
            forYouAlbumsQuery = if (favBand != null) {
                "álbum completo $favBand ${favGenre.orEmpty()}".trim()
            } else {
                "melhores álbuns completos $mainTerm"
            }
            mixQuery = listOfNotNull(favBand, favGenre).joinToString(" ").ifBlank { mainTerm }
            songsQuery = "novidades músicas $songTerm"
            bandsQuery = "bandas artistas $mainTerm"
            similarSeedBand = favBand
            similarSeedGenre = favGenre
        } else {
            albumsQuery = "lançamentos álbuns Brasil"
            forYouAlbumsQuery = "álbuns mais ouvidos Brasil"
            mixQuery = "sucessos Brasil"
            songsQuery = "músicas em alta lançamentos Brasil"
            bandsQuery = "bandas artistas Brasil"
            similarSeedBand = null
            similarSeedGenre = null
        }

        val albumsDeferred = async { runCatching { searchAlbums(albumsQuery) }.getOrDefault(emptyList()) }
        val forYouAlbumsDeferred = async { runCatching { searchAlbums(forYouAlbumsQuery) }.getOrDefault(emptyList()) }
        val mixesDeferred = async { runCatching { searchMixes(mixQuery) }.getOrDefault(emptyList()) }
        val similarDeferred = async {
            runCatching {
                discoverSimilar(seedBand = similarSeedBand, seedGenre = similarSeedGenre)
            }.getOrDefault(SimilarDiscovery())
        }
        val songsDeferred = async { runCatching { searchSongs(songsQuery) }.getOrDefault(emptyList()) }
        val bandsDeferred = async { runCatching { searchArtists(bandsQuery) }.getOrDefault(emptyList()) }

        val newAlbumsList = albumsDeferred.await().take(12)
        val newAlbumUrls = newAlbumsList.map { it.url }.toSet()
        val rawForYou = forYouAlbumsDeferred.await()
        val filteredForYou = rawForYou.filterNot { it.url in newAlbumUrls }.ifEmpty { rawForYou }.take(12)

        val suggestedList = bandsDeferred.await().take(12)
        val similarDiscovery = similarDeferred.await()

        HomeFeed(
            newAlbums = newAlbumsList,
            forYouAlbums = filteredForYou,
            musicMixes = mixesDeferred.await().take(12),
            similarBands = similarDiscovery.bands,
            similarBandsTitle = similarDiscovery.title,
            similarSeedLabel = similarDiscovery.seedLabel,
            similarNewReleases = similarDiscovery.newReleases,
            trendingSongs = songsDeferred.await().take(15),
            suggestedBands = suggestedList
        )
    }
}
