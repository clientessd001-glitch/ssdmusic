package com.app.musica

import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

// Paleta do Protótipo
private val BgDark = Color(0xFF0A0A0F)
private val CardDark = Color(0xFF151520)
private val CardHighlight = Color(0xFF232038)
private val AccentPurple = Color(0xFF7C4DFF)
private val AccentCyan = Color(0xFF00E5FF)
private val OfflineGreen = Color(0xFF00E676)

class MainActivity : ComponentActivity() {
    private var controller: MediaController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AccentPurple,
                    secondary = AccentCyan,
                    background = BgDark,
                    surface = CardDark
                )
            ) {
                MusicAppScreen(
                    onBindController = { onReady ->
                        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
                        val future = MediaController.Builder(this, token).buildAsync()
                        future.addListener({
                            controller = future.get()
                            onReady(controller!!)
                        }, ContextCompat.getMainExecutor(this))
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        controller?.release()
        super.onDestroy()
    }
}

private enum class BottomTab(val label: String) {
    HOME("Novidades"),
    LIBRARY("Biblioteca")
}

private enum class HomeFilter(val label: String) {
    ALL("Tudo"),
    SONGS("Músicas"),
    ALBUMS("Álbuns"),
    ARTISTS("Bandas")
}

private enum class LibraryFilter(val label: String) {
    PLAYLISTS("Playlists"),
    FAV_TRACKS("Favoritas"),
    FAV_ARTISTS("Artistas"),
    OFFLINE("Offline")
}

private fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return "0:00"
    val m = seconds / 60
    val s = seconds % 60
    return "%d:%02d".format(m, s)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicAppScreen(onBindController: ((MediaController) -> Unit) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var player by remember { mutableStateOf<MediaController?>(null) }
    var bottomTab by remember { mutableStateOf(BottomTab.HOME) }
    var homeFilter by remember { mutableStateOf(HomeFilter.ALL) }
    var libraryFilter by remember { mutableStateOf(LibraryFilter.PLAYLISTS) }

    // Busca e Feed
    var query by remember { mutableStateOf("") }
    var activeSearchQuery by remember { mutableStateOf("") }
    var homeFeed by remember { mutableStateOf<HomeFeed?>(null) }
    var isLoadingHome by remember { mutableStateOf(true) }
    var searchResults by remember { mutableStateOf(SearchResults()) }
    var isSearching by remember { mutableStateOf(false) }

    // Biblioteca local
    var favTracks by remember { mutableStateOf(LibraryManager.loadFavoriteTracks(context)) }
    var favArtists by remember { mutableStateOf(LibraryManager.loadFavoriteArtists(context)) }
    var playlists by remember { mutableStateOf(LibraryManager.loadPlaylists(context)) }
    var downloads by remember { mutableStateOf(LibraryManager.loadDownloadedTracks(context)) }
    var downloadingUrls by remember { mutableStateOf<Set<String>>(emptySet()) }

    // Telas de detalhe
    var selectedAlbum by remember { mutableStateOf<Album?>(null) }
    var albumTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isLoadingAlbum by remember { mutableStateOf(false) }

    var selectedArtist by remember { mutableStateOf<Artist?>(null) }
    var artistAlbums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var artistTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isLoadingArtist by remember { mutableStateOf(false) }

    var selectedPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }

    // Diálogos de Playlist
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var trackToAddToPlaylist by remember { mutableStateOf<Track?>(null) }

    // Fila e Player
    var queue by remember { mutableStateOf<List<Track>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(-1) }
    val currentTrack = queue.getOrNull(currentIndex)
    var isPlayingOffline by remember { mutableStateOf(false) }

    var isLoadingAudio by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var showExpandedPlayer by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Auto-update
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var isDownloadingUpdate by remember { mutableStateOf(false) }

    // Atualiza barra de progresso real do ExoPlayer
    LaunchedEffect(player, isPlaying) {
        while (true) {
            player?.let { p ->
                currentPosMs = p.currentPosition.coerceAtLeast(0L)
                if (p.duration > 0) durationMs = p.duration
            }
            delay(500)
        }
    }

    fun toggleFavTrack(track: Track) {
        favTracks = if (favTracks.any { it.url == track.url }) {
            favTracks.filterNot { it.url == track.url }
        } else {
            listOf(track) + favTracks
        }
        LibraryManager.saveFavoriteTracks(context, favTracks)
    }

    fun toggleFavArtist(artist: Artist) {
        favArtists = if (favArtists.any { it.name.equals(artist.name, ignoreCase = true) }) {
            favArtists.filterNot { it.name.equals(artist.name, ignoreCase = true) }
        } else {
            listOf(artist) + favArtists
        }
        LibraryManager.saveFavoriteArtists(context, favArtists)
    }

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        val newPl = UserPlaylist(UUID.randomUUID().toString(), name.trim(), emptyList())
        playlists = listOf(newPl) + playlists
        LibraryManager.savePlaylists(context, playlists)
    }

    fun deletePlaylist(playlist: UserPlaylist) {
        playlists = playlists.filterNot { it.id == playlist.id }
        LibraryManager.savePlaylists(context, playlists)
        if (selectedPlaylist?.id == playlist.id) selectedPlaylist = null
    }

    fun addTrackToPlaylist(playlist: UserPlaylist, track: Track) {
        playlists = playlists.map { pl ->
            if (pl.id == playlist.id && pl.tracks.none { it.url == track.url }) {
                pl.copy(tracks = pl.tracks + track)
            } else pl
        }
        LibraryManager.savePlaylists(context, playlists)
        selectedPlaylist = playlists.find { it.id == selectedPlaylist?.id }
    }

    fun removeTrackFromPlaylist(playlist: UserPlaylist, track: Track) {
        playlists = playlists.map { pl ->
            if (pl.id == playlist.id) pl.copy(tracks = pl.tracks.filterNot { it.url == track.url }) else pl
        }
        LibraryManager.savePlaylists(context, playlists)
        selectedPlaylist = playlists.find { it.id == playlist.id }
    }

    fun triggerDownload(track: Track) {
        if (downloads.any { it.url == track.url }) {
            downloads = LibraryManager.deleteDownload(context, track)
            return
        }
        if (track.url in downloadingUrls) return
        scope.launch {
            downloadingUrls = downloadingUrls + track.url
            val ok = LibraryManager.downloadTrack(context, track)
            if (ok) {
                downloads = LibraryManager.loadDownloadedTracks(context)
            } else {
                errorMsg = "Falha ao baixar: ${track.title}"
            }
            downloadingUrls = downloadingUrls - track.url
        }
    }

    fun playFromQueue(newQueue: List<Track>, startIndex: Int) {
        if (newQueue.isEmpty() || startIndex !in newQueue.indices) return
        queue = newQueue
        currentIndex = startIndex
        val track = newQueue[startIndex]

        scope.launch {
            isLoadingAudio = true
            errorMsg = null
            currentPosMs = 0L
            durationMs = track.duration * 1000L
            try {
                val offlineFile = LibraryManager.getOfflineFile(context, track.url)
                val mediaUri: Uri? = if (offlineFile != null) {
                    isPlayingOffline = true
                    Uri.fromFile(offlineFile)
                } else {
                    isPlayingOffline = false
                    YouTubeService.getAudioUrl(track.url)?.let { Uri.parse(it) }
                }

                if (mediaUri != null && player != null) {
                    val metadata = MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setArtworkUri(Uri.parse(track.thumbnailUrl))
                        .build()
                    val item = MediaItem.Builder()
                        .setUri(mediaUri)
                        .setMediaMetadata(metadata)
                        .build()
                    player?.setMediaItem(item)
                    player?.prepare()
                    player?.play()
                } else {
                    errorMsg = "Áudio indisponível para: ${track.title}"
                }
            } catch (e: Exception) {
                errorMsg = "Erro ao tocar: ${e.message}"
            }
            isLoadingAudio = false
        }
    }

    fun playNext() {
        if (currentIndex + 1 < queue.size) playFromQueue(queue, currentIndex + 1)
    }

    fun playPrevious() {
        if (currentIndex - 1 >= 0) playFromQueue(queue, currentIndex - 1)
    }

    fun openAlbum(album: Album) {
        selectedAlbum = album
        albumTracks = emptyList()
        scope.launch {
            isLoadingAlbum = true
            errorMsg = null
            try {
                albumTracks = YouTubeService.getAlbumTracks(album.url)
            } catch (e: Exception) {
                errorMsg = "Erro ao abrir álbum: ${e.message}"
            }
            isLoadingAlbum = false
        }
    }

    fun openArtist(artist: Artist) {
        selectedArtist = artist
        artistAlbums = emptyList()
        artistTracks = emptyList()
        scope.launch {
            isLoadingArtist = true
            errorMsg = null
            try {
                val res = YouTubeService.searchAll(artist.name)
                artistAlbums = res.albums.take(10)
                artistTracks = res.songs.take(15)
            } catch (e: Exception) {
                errorMsg = "Erro ao carregar artista: ${e.message}"
            }
            isLoadingArtist = false
        }
    }

    fun runSearch(term: String) {
        if (term.isBlank()) {
            activeSearchQuery = ""
            return
        }
        activeSearchQuery = term
        bottomTab = BottomTab.HOME
        scope.launch {
            isSearching = true
            errorMsg = null
            try {
                searchResults = YouTubeService.searchAll(term)
            } catch (e: Exception) {
                errorMsg = "Erro na busca: ${e.message}"
            }
            isSearching = false
        }
    }

    BackHandler(enabled = showExpandedPlayer || selectedAlbum != null || selectedArtist != null || selectedPlaylist != null) {
        when {
            showExpandedPlayer -> showExpandedPlayer = false
            selectedAlbum != null -> selectedAlbum = null
            selectedArtist != null -> selectedArtist = null
            selectedPlaylist != null -> selectedPlaylist = null
        }
    }

    LaunchedEffect(Unit) {
        onBindController { mediaController ->
            player = mediaController
            mediaController.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) playNext()
                }
            })
        }
        launch { updateInfo = UpdateManager.checkForUpdate() }
        launch {
            isLoadingHome = true
            homeFeed = YouTubeService.loadHomeFeed()
            isLoadingHome = false
        }
    }

    val isShowingSearch = activeSearchQuery.isNotBlank()
    val displayAlbums = if (isShowingSearch) searchResults.albums else homeFeed?.newAlbums.orEmpty()
    val displayArtists = if (isShowingSearch) searchResults.artists else homeFeed?.suggestedBands.orEmpty()
    val displaySongs = if (isShowingSearch) searchResults.songs else homeFeed?.trendingSongs.orEmpty()

    Scaffold(
        containerColor = BgDark,
        bottomBar = {
            Column {
                // Mini-Player com barra de progresso
                currentTrack?.let { track ->
                    val progress = if (durationMs > 0) (currentPosMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(listOf(Color(0xFF1E1A36), Color(0xFF171724)))
                            )
                            .clickable { showExpandedPlayer = true }
                    ) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(2.5.dp),
                            color = AccentPurple,
                            trackColor = Color(0xFF2D2D3D)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = track.thumbnailUrl,
                                contentDescription = null,
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        track.title,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isPlayingOffline) {
                                        Spacer(Modifier.width(6.dp))
                                        Icon(Icons.Default.OfflinePin, contentDescription = "Offline", tint = OfflineGreen, modifier = Modifier.size(14.dp))
                                    }
                                }
                                Text(track.artist, color = Color.Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (isLoadingAudio) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = AccentPurple)
                            } else {
                                IconButton(onClick = { player?.let { if (it.isPlaying) it.pause() else it.play() } }) {
                                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = "Play/Pause", tint = Color.White)
                                }
                                IconButton(onClick = { playNext() }, enabled = currentIndex + 1 < queue.size) {
                                    Icon(Icons.Default.SkipNext, contentDescription = "Próxima", tint = if (currentIndex + 1 < queue.size) Color.White else Color.DarkGray)
                                }
                            }
                        }
                    }
                }

                // Barra de Navegação Inferior
                NavigationBar(containerColor = Color(0xFF101018)) {
                    NavigationBarItem(
                        selected = bottomTab == BottomTab.HOME,
                        onClick = {
                            bottomTab = BottomTab.HOME
                            selectedAlbum = null
                            selectedArtist = null
                            selectedPlaylist = null
                        },
                        icon = { Icon(Icons.Default.Home, contentDescription = null) },
                        label = { Text("Novidades") }
                    )
                    NavigationBarItem(
                        selected = bottomTab == BottomTab.LIBRARY,
                        onClick = {
                            bottomTab = BottomTab.LIBRARY
                            selectedAlbum = null
                            selectedArtist = null
                            selectedPlaylist = null
                        },
                        icon = { Icon(Icons.Default.LibraryMusic, contentDescription = null) },
                        label = { Text("Biblioteca") }
                    )
                }
            }
        }
    ) { padding ->
        when {
            selectedAlbum != null -> {
                AlbumDetailScreen(
                    modifier = Modifier.padding(padding),
                    album = selectedAlbum!!,
                    tracks = albumTracks,
                    isLoading = isLoadingAlbum,
                    favTracks = favTracks,
                    downloads = downloads,
                    downloadingUrls = downloadingUrls,
                    currentTrackUrl = currentTrack?.url,
                    onBack = { selectedAlbum = null },
                    onPlayAll = { playFromQueue(albumTracks, 0) },
                    onShuffle = { playFromQueue(albumTracks.shuffled(), 0) },
                    onTrackClick = { idx -> playFromQueue(albumTracks, idx) },
                    onToggleFav = ::toggleFavTrack,
                    onDownload = ::triggerDownload,
                    onAddToPlaylist = { trackToAddToPlaylist = it }
                )
            }

            selectedArtist != null -> {
                val isFavArtist = favArtists.any { it.name.equals(selectedArtist!!.name, ignoreCase = true) }
                ArtistDetailScreen(
                    modifier = Modifier.padding(padding),
                    artist = selectedArtist!!,
                    isFavorite = isFavArtist,
                    albums = artistAlbums,
                    tracks = artistTracks,
                    isLoading = isLoadingArtist,
                    favTracks = favTracks,
                    downloads = downloads,
                    downloadingUrls = downloadingUrls,
                    currentTrackUrl = currentTrack?.url,
                    onBack = { selectedArtist = null },
                    onToggleFavArtist = { toggleFavArtist(selectedArtist!!) },
                    onPlayAll = { playFromQueue(artistTracks, 0) },
                    onAlbumClick = { openAlbum(it) },
                    onTrackClick = { idx -> playFromQueue(artistTracks, idx) },
                    onToggleFavTrack = ::toggleFavTrack,
                    onDownload = ::triggerDownload,
                    onAddToPlaylist = { trackToAddToPlaylist = it }
                )
            }

            selectedPlaylist != null -> {
                PlaylistDetailScreen(
                    modifier = Modifier.padding(padding),
                    playlist = selectedPlaylist!!,
                    favTracks = favTracks,
                    downloads = downloads,
                    downloadingUrls = downloadingUrls,
                    currentTrackUrl = currentTrack?.url,
                    onBack = { selectedPlaylist = null },
                    onPlayAll = { playFromQueue(selectedPlaylist!!.tracks, 0) },
                    onShuffle = { playFromQueue(selectedPlaylist!!.tracks.shuffled(), 0) },
                    onDeletePlaylist = { deletePlaylist(selectedPlaylist!!) },
                    onTrackClick = { idx -> playFromQueue(selectedPlaylist!!.tracks, idx) },
                    onToggleFav = ::toggleFavTrack,
                    onDownload = ::triggerDownload,
                    onRemoveTrack = { removeTrackFromPlaylist(selectedPlaylist!!, it) }
                )
            }

            bottomTab == BottomTab.LIBRARY -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Sua Biblioteca", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        FilledTonalButton(
                            onClick = { showCreatePlaylistDialog = true },
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = AccentPurple, contentColor = Color.White)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Nova Playlist")
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(LibraryFilter.entries) { tab ->
                            FilterChip(
                                selected = libraryFilter == tab,
                                onClick = { libraryFilter = tab },
                                label = { Text(tab.label) }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        when (libraryFilter) {
                            LibraryFilter.PLAYLISTS -> {
                                if (playlists.isEmpty()) {
                                    item { Text("Nenhuma playlist criada ainda. Toque em 'Nova Playlist'.", color = Color.Gray) }
                                } else {
                                    items(playlists) { pl ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(CardDark)
                                                .clickable { selectedPlaylist = pl }
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(50.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(Brush.linearGradient(listOf(AccentPurple, Color(0xFF311B92)))),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Default.LibraryMusic, contentDescription = null, tint = Color.White)
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(pl.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                                Text("${pl.tracks.size} músicas", color = Color.Gray, fontSize = 12.sp)
                                            }
                                            IconButton(onClick = { deletePlaylist(pl) }) {
                                                Icon(Icons.Default.Delete, contentDescription = "Apagar", tint = Color.Gray)
                                            }
                                        }
                                    }
                                }
                            }

                            LibraryFilter.FAV_TRACKS -> {
                                if (favTracks.isEmpty()) {
                                    item { Text("Nenhuma música favorita ainda.", color = Color.Gray) }
                                } else {
                                    itemsIndexed(favTracks) { idx, track ->
                                        TrackRow(
                                            track = track,
                                            isCurrent = track.url == currentTrack?.url,
                                            isFavorite = true,
                                            isDownloaded = downloads.any { it.url == track.url },
                                            isDownloading = track.url in downloadingUrls,
                                            onClick = { playFromQueue(favTracks, idx) },
                                            onToggleFav = { toggleFavTrack(track) },
                                            onDownload = { triggerDownload(track) },
                                            onAddToPlaylist = { trackToAddToPlaylist = track }
                                        )
                                    }
                                }
                            }

                            LibraryFilter.FAV_ARTISTS -> {
                                if (favArtists.isEmpty()) {
                                    item { Text("Nenhum artista favoritado. Abra um artista e toque no coração.", color = Color.Gray) }
                                } else {
                                    items(favArtists) { artist ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(CardDark)
                                                .clickable { openArtist(artist) }
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AsyncImage(
                                                model = artist.thumbnailUrl,
                                                contentDescription = artist.name,
                                                modifier = Modifier.size(52.dp).clip(CircleShape),
                                                contentScale = ContentScale.Crop
                                            )
                                            Spacer(Modifier.width(12.dp))
                                            Text(artist.name, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                            IconButton(onClick = { toggleFavArtist(artist) }) {
                                                Icon(Icons.Default.Favorite, contentDescription = "Remover", tint = Color(0xFFFF5252))
                                            }
                                        }
                                    }
                                }
                            }

                            LibraryFilter.OFFLINE -> {
                                if (downloads.isEmpty()) {
                                    item { Text("Nenhuma música baixada ainda. Toque no ícone de download em qualquer música.", color = Color.Gray) }
                                } else {
                                    item {
                                        Button(
                                            onClick = { playFromQueue(downloads, 0) },
                                            modifier = Modifier.fillMaxWidth(),
                                            colors = ButtonDefaults.buttonColors(containerColor = AccentPurple)
                                        ) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Tocar todas offline (${downloads.size})")
                                        }
                                    }
                                    itemsIndexed(downloads) { idx, track ->
                                        TrackRow(
                                            track = track,
                                            isCurrent = track.url == currentTrack?.url,
                                            isFavorite = favTracks.any { it.url == track.url },
                                            isDownloaded = true,
                                            isDownloading = false,
                                            onClick = { playFromQueue(downloads, idx) },
                                            onToggleFav = { toggleFavTrack(track) },
                                            onDownload = { triggerDownload(track) },
                                            onAddToPlaylist = { trackToAddToPlaylist = track }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                // Aba Novidades / Busca
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("App Música", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                            Text("v${BuildConfig.VERSION_NAME}", color = AccentPurple, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        if (!isShowingSearch) {
                            IconButton(onClick = {
                                scope.launch {
                                    isLoadingHome = true
                                    homeFeed = YouTubeService.loadHomeFeed()
                                    isLoadingHome = false
                                }
                            }) {
                                Icon(Icons.Default.Refresh, contentDescription = "Atualizar", tint = Color.Gray)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = {
                                query = it
                                if (it.isBlank()) activeSearchQuery = ""
                            },
                            placeholder = { Text("Buscar músicas, álbuns ou bandas...", fontSize = 14.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(24.dp),
                            trailingIcon = {
                                if (query.isNotEmpty()) {
                                    IconButton(onClick = {
                                        query = ""
                                        activeSearchQuery = ""
                                    }) { Icon(Icons.Default.Close, contentDescription = "Limpar") }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        FilledIconButton(
                            onClick = { runSearch(query) },
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = AccentPurple)
                        ) {
                            Icon(Icons.Default.Search, contentDescription = "Buscar", tint = Color.White)
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(HomeFilter.entries) { tab ->
                            FilterChip(
                                selected = homeFilter == tab,
                                onClick = { homeFilter = tab },
                                label = { Text(tab.label) }
                            )
                        }
                    }

                    errorMsg?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, color = Color(0xFFFF6B6B), fontSize = 13.sp)
                    }

                    Spacer(Modifier.height(10.dp))

                    val loading = if (isShowingSearch) isSearching else isLoadingHome
                    if (loading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = AccentPurple)
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if ((homeFilter == HomeFilter.ALL || homeFilter == HomeFilter.ALBUMS) && displayAlbums.isNotEmpty()) {
                                item {
                                    Text(
                                        if (isShowingSearch) "Álbuns" else "Novos Álbuns",
                                        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        items(displayAlbums) { album ->
                                            AlbumCard(album = album, showNewBadge = !isShowingSearch, onClick = { openAlbum(album) })
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                }
                            }

                            if ((homeFilter == HomeFilter.ALL || homeFilter == HomeFilter.ARTISTS) && displayArtists.isNotEmpty()) {
                                item {
                                    Text(
                                        if (isShowingSearch) "Bandas e Artistas" else "Sugestões de Bandas",
                                        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                        items(displayArtists) { artist ->
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.width(88.dp).clickable { openArtist(artist) }
                                            ) {
                                                AsyncImage(
                                                    model = artist.thumbnailUrl,
                                                    contentDescription = artist.name,
                                                    modifier = Modifier.size(80.dp).clip(CircleShape).background(CardDark),
                                                    contentScale = ContentScale.Crop
                                                )
                                                Spacer(Modifier.height(6.dp))
                                                Text(artist.name, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                }
                            }

                            if ((homeFilter == HomeFilter.ALL || homeFilter == HomeFilter.SONGS) && displaySongs.isNotEmpty()) {
                                item {
                                    Text(
                                        if (isShowingSearch) "Músicas" else "Novidades & Em Alta",
                                        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold
                                    )
                                }
                                itemsIndexed(displaySongs) { idx, track ->
                                    TrackRow(
                                        track = track,
                                        isCurrent = track.url == currentTrack?.url,
                                        isFavorite = favTracks.any { it.url == track.url },
                                        isDownloaded = downloads.any { it.url == track.url },
                                        isDownloading = track.url in downloadingUrls,
                                        onClick = { playFromQueue(displaySongs, idx) },
                                        onToggleFav = { toggleFavTrack(track) },
                                        onDownload = { triggerDownload(track) },
                                        onAddToPlaylist = { trackToAddToPlaylist = track }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Player Expandido com Barra de Progresso Real
    if (showExpandedPlayer && currentTrack != null) {
        ModalBottomSheet(
            onDismissRequest = { showExpandedPlayer = false },
            containerColor = Color(0xFF12121C)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AsyncImage(
                    model = currentTrack.thumbnailUrl,
                    contentDescription = null,
                    modifier = Modifier.size(210.dp).clip(RoundedCornerShape(18.dp)),
                    contentScale = ContentScale.Crop
                )
                Spacer(Modifier.height(14.dp))
                Text(currentTrack.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(currentTrack.artist, color = Color.Gray, fontSize = 14.sp, maxLines = 1)

                Spacer(Modifier.height(12.dp))

                // Slider de Progresso
                val maxDur = durationMs.coerceAtLeast(1L)
                Slider(
                    value = currentPosMs.toFloat().coerceIn(0f, maxDur.toFloat()),
                    onValueChange = { newPos ->
                        currentPosMs = newPos.toLong()
                        player?.seekTo(newPos.toLong())
                    },
                    valueRange = 0f..maxDur.toFloat(),
                    colors = SliderDefaults.colors(thumbColor = AccentPurple, activeTrackColor = AccentPurple)
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatDuration(currentPosMs / 1000), color = Color.Gray, fontSize = 11.sp)
                    Text(formatDuration(maxDur / 1000), color = Color.Gray, fontSize = 11.sp)
                }

                Spacer(Modifier.height(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    IconButton(onClick = { toggleFavTrack(currentTrack) }) {
                        val isFav = favTracks.any { it.url == currentTrack.url }
                        Icon(if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, contentDescription = null, tint = if (isFav) Color(0xFFFF5252) else Color.Gray)
                    }
                    IconButton(onClick = { playPrevious() }, enabled = currentIndex > 0) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Anterior", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    FilledIconButton(
                        onClick = { player?.let { if (it.isPlaying) it.pause() else it.play() } },
                        modifier = Modifier.size(58.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = AccentPurple)
                    ) {
                        Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = { playNext() }, enabled = currentIndex + 1 < queue.size) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Próxima", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = { triggerDownload(currentTrack) }) {
                        val isDown = downloads.any { it.url == currentTrack.url }
                        Icon(if (isDown) Icons.Default.DownloadDone else Icons.Default.Download, contentDescription = "Baixar", tint = if (isDown) OfflineGreen else Color.Gray)
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("Fila (${queue.size})", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Start))
                Spacer(Modifier.height(6.dp))

                LazyColumn(modifier = Modifier.heightIn(max = 180.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(queue) { idx, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (idx == currentIndex) CardHighlight else Color.Transparent)
                                .clickable { playFromQueue(queue, idx) }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${idx + 1}.", color = Color.Gray, modifier = Modifier.width(26.dp), fontSize = 13.sp)
                            Column(Modifier.weight(1f)) {
                                Text(item.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                Text(item.artist, color = Color.Gray, maxLines = 1, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    // Diálogo: Criar Nova Playlist
    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text("Nova Playlist") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("Ex: Treino, Viagem, Rock...") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    createPlaylist(newPlaylistName)
                    newPlaylistName = ""
                    showCreatePlaylistDialog = false
                }) { Text("Criar") }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) { Text("Cancelar") }
            }
        )
    }

    // Diálogo: Adicionar Música à Playlist
    trackToAddToPlaylist?.let { track ->
        AlertDialog(
            onDismissRequest = { trackToAddToPlaylist = null },
            title = { Text("Adicionar à Playlist") },
            text = {
                if (playlists.isEmpty()) {
                    Text("Você ainda não tem playlists. Crie uma na aba Biblioteca.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        playlists.forEach { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CardDark)
                                    .clickable {
                                        addTrackToPlaylist(pl, track)
                                        trackToAddToPlaylist = null
                                    }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.LibraryMusic, contentDescription = null, tint = AccentPurple)
                                Spacer(Modifier.width(10.dp))
                                Text(pl.name, color = Color.White, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    trackToAddToPlaylist = null
                    showCreatePlaylistDialog = true
                }) { Text("+ Nova Playlist") }
            },
            dismissButton = {
                TextButton(onClick = { trackToAddToPlaylist = null }) { Text("Fechar") }
            }
        )
    }

    // Diálogo: Auto-Update
    updateInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { if (!isDownloadingUpdate) updateInfo = null },
            title = { Text("Atualização disponível (${info.tagName})") },
            text = {
                if (isDownloadingUpdate) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Baixando nova versão...")
                    }
                } else {
                    Text("Uma nova versão do App Música está pronta para instalar.")
                }
            },
            confirmButton = {
                if (!isDownloadingUpdate) {
                    Button(onClick = {
                        scope.launch {
                            isDownloadingUpdate = true
                            UpdateManager.downloadAndInstall(context, info.apkUrl)
                            isDownloadingUpdate = false
                            updateInfo = null
                        }
                    }) { Text("Atualizar agora") }
                }
            },
            dismissButton = {
                if (!isDownloadingUpdate) {
                    TextButton(onClick = { updateInfo = null }) { Text("Depois") }
                }
            }
        )
    }
}

@Composable
private fun AlbumCard(album: Album, showNewBadge: Boolean, onClick: () -> Unit) {
    Column(modifier = Modifier.width(136.dp).clickable { onClick() }) {
        Box {
            AsyncImage(
                model = album.thumbnailUrl,
                contentDescription = album.title,
                modifier = Modifier.size(136.dp).clip(RoundedCornerShape(14.dp)).background(CardDark),
                contentScale = ContentScale.Crop
            )
            if (showNewBadge) {
                Text(
                    text = "NOVO",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(AccentPurple)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(album.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(album.artist, color = Color.Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ArtistDetailScreen(
    modifier: Modifier,
    artist: Artist,
    isFavorite: Boolean,
    albums: List<Album>,
    tracks: List<Track>,
    isLoading: Boolean,
    favTracks: List<Track>,
    downloads: List<Track>,
    downloadingUrls: Set<String>,
    currentTrackUrl: String?,
    onBack: () -> Unit,
    onToggleFavArtist: () -> Unit,
    onPlayAll: () -> Unit,
    onAlbumClick: (Album) -> Unit,
    onTrackClick: (Int) -> Unit,
    onToggleFavTrack: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit
) {
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White) }
            IconButton(onClick = onToggleFavArtist) {
                Icon(
                    if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Favoritar artista",
                    tint = if (isFavorite) Color(0xFFFF5252) else Color.White
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(model = artist.thumbnailUrl, contentDescription = artist.name, modifier = Modifier.size(92.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(artist.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Button(onClick = onPlayAll, enabled = tracks.isNotEmpty(), colors = ButtonDefaults.buttonColors(containerColor = AccentPurple)) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Tocar principais")
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AccentPurple) }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (albums.isNotEmpty()) {
                    item {
                        Text("Álbuns", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(albums) { album -> AlbumCard(album = album, showNewBadge = false, onClick = { onAlbumClick(album) }) }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                if (tracks.isNotEmpty()) {
                    item { Text("Músicas", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                    itemsIndexed(tracks) { idx, track ->
                        TrackRow(
                            track = track,
                            isCurrent = track.url == currentTrackUrl,
                            isFavorite = favTracks.any { it.url == track.url },
                            isDownloaded = downloads.any { it.url == track.url },
                            isDownloading = track.url in downloadingUrls,
                            onClick = { onTrackClick(idx) },
                            onToggleFav = { onToggleFavTrack(track) },
                            onDownload = { onDownload(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumDetailScreen(
    modifier: Modifier,
    album: Album,
    tracks: List<Track>,
    isLoading: Boolean,
    favTracks: List<Track>,
    downloads: List<Track>,
    downloadingUrls: Set<String>,
    currentTrackUrl: String?,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onTrackClick: (Int) -> Unit,
    onToggleFav: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit
) {
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(model = album.thumbnailUrl, contentDescription = album.title, modifier = Modifier.size(106.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(album.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(album.artist, color = Color.Gray, fontSize = 14.sp)
                Text("${tracks.size} faixas", color = Color.Gray, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onPlayAll, enabled = tracks.isNotEmpty(), modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = AccentPurple)) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Tocar tudo")
            }
            OutlinedButton(onClick = onShuffle, enabled = tracks.isNotEmpty(), modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Shuffle, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Aleatório")
            }
        }
        Spacer(Modifier.height(12.dp))
        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AccentPurple) }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(tracks) { idx, track ->
                    TrackRow(
                        track = track,
                        trackNumber = idx + 1,
                        isCurrent = track.url == currentTrackUrl,
                        isFavorite = favTracks.any { it.url == track.url },
                        isDownloaded = downloads.any { it.url == track.url },
                        isDownloading = track.url in downloadingUrls,
                        onClick = { onTrackClick(idx) },
                        onToggleFav = { onToggleFav(track) },
                        onDownload = { onDownload(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistDetailScreen(
    modifier: Modifier,
    playlist: UserPlaylist,
    favTracks: List<Track>,
    downloads: List<Track>,
    downloadingUrls: Set<String>,
    currentTrackUrl: String?,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onDeletePlaylist: () -> Unit,
    onTrackClick: (Int) -> Unit,
    onToggleFav: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onRemoveTrack: (Track) -> Unit
) {
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White) }
            IconButton(onClick = onDeletePlaylist) { Icon(Icons.Default.Delete, contentDescription = "Apagar playlist", tint = Color(0xFFFF6B6B)) }
        }
        Text(playlist.name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("${playlist.tracks.size} músicas", color = Color.Gray, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onPlayAll, enabled = playlist.tracks.isNotEmpty(), modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = AccentPurple)) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Tocar tudo")
            }
            OutlinedButton(onClick = onShuffle, enabled = playlist.tracks.isNotEmpty(), modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Shuffle, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Aleatório")
            }
        }
        Spacer(Modifier.height(12.dp))
        if (playlist.tracks.isEmpty()) {
            Text("Playlist vazia. Toque no ícone '+' em qualquer música para adicionar aqui.", color = Color.Gray)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(playlist.tracks) { idx, track ->
                    TrackRow(
                        track = track,
                        trackNumber = idx + 1,
                        isCurrent = track.url == currentTrackUrl,
                        isFavorite = favTracks.any { it.url == track.url },
                        isDownloaded = downloads.any { it.url == track.url },
                        isDownloading = track.url in downloadingUrls,
                        onClick = { onTrackClick(idx) },
                        onToggleFav = { onToggleFav(track) },
                        onDownload = { onDownload(track) },
                        onAddToPlaylist = { onRemoveTrack(track) },
                        isPlaylistRemoveMode = true
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackRow(
    track: Track,
    trackNumber: Int? = null,
    isCurrent: Boolean,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    onClick: () -> Unit,
    onToggleFav: () -> Unit,
    onDownload: () -> Unit,
    onAddToPlaylist: () -> Unit,
    isPlaylistRemoveMode: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isCurrent) CardHighlight else CardDark)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (trackNumber != null) {
            Text(
                "$trackNumber",
                color = if (isCurrent) AccentPurple else Color.Gray,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(26.dp)
            )
        } else {
            AsyncImage(
                model = track.thumbnailUrl,
                contentDescription = null,
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(10.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                track.title,
                color = if (isCurrent) AccentCyan else Color.White,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = listOf(track.artist, if (track.duration > 0) formatDuration(track.duration) else "").filter { it.isNotBlank() }.joinToString(" • ")
            Text(sub, color = Color.Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        if (isDownloading) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp).padding(2.dp), strokeWidth = 2.dp, color = AccentPurple)
        } else {
            IconButton(onClick = onDownload, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = if (isDownloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                    contentDescription = "Offline",
                    tint = if (isDownloaded) OfflineGreen else Color.Gray,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        IconButton(onClick = onAddToPlaylist, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = if (isPlaylistRemoveMode) Icons.Default.Close else Icons.Default.PlaylistAdd,
                contentDescription = "Playlist",
                tint = Color.Gray,
                modifier = Modifier.size(20.dp)
            )
        }

        IconButton(onClick = onToggleFav, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = "Favoritar",
                tint = if (isFavorite) Color(0xFFFF5252) else Color.Gray,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}
