package com.app.musica

import android.content.ComponentName
import android.content.Context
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private var controller: MediaController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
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

private enum class FilterTab(val label: String) {
    ALL("Tudo"),
    SONGS("Músicas"),
    ALBUMS("Álbuns"),
    FAVORITES("Favoritos")
}

private object FavoritesStore {
    private const val PREFS = "app_musica_prefs"
    private const val KEY = "favorites_json"

    fun load(context: Context): List<Track> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val list = mutableListOf<Track>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    Track(
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        url = o.optString("url"),
                        thumbnailUrl = o.optString("thumbnailUrl"),
                        duration = o.optLong("duration", 0L)
                    )
                )
            }
        } catch (_: Exception) { }
        return list
    }

    fun save(context: Context, tracks: List<Track>) {
        val arr = JSONArray()
        tracks.forEach { t ->
            arr.put(JSONObject().apply {
                put("title", t.title)
                put("artist", t.artist)
                put("url", t.url)
                put("thumbnailUrl", t.thumbnailUrl)
                put("duration", t.duration)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, arr.toString())
            .apply()
    }
}

private fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return ""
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
    var query by remember { mutableStateOf("") }
    var selectedTab by remember { mutableStateOf(FilterTab.ALL) }

    var songs by remember { mutableStateOf<List<Track>>(emptyList()) }
    var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var favorites by remember { mutableStateOf(FavoritesStore.load(context)) }

    var selectedAlbum by remember { mutableStateOf<Album?>(null) }
    var albumTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isLoadingAlbum by remember { mutableStateOf(false) }

    var queue by remember { mutableStateOf<List<Track>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(-1) }
    val currentTrack = queue.getOrNull(currentIndex)

    var isSearching by remember { mutableStateOf(false) }
    var isLoadingAudio by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var showExpandedPlayer by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var isDownloadingUpdate by remember { mutableStateOf(false) }

    fun toggleFavorite(track: Track) {
        favorites = if (favorites.any { it.url == track.url }) {
            favorites.filterNot { it.url == track.url }
        } else {
            listOf(track) + favorites
        }
        FavoritesStore.save(context, favorites)
    }

    fun playFromQueue(newQueue: List<Track>, startIndex: Int) {
        if (newQueue.isEmpty() || startIndex !in newQueue.indices) return
        queue = newQueue
        currentIndex = startIndex
        val track = newQueue[startIndex]

        scope.launch {
            isLoadingAudio = true
            errorMsg = null
            try {
                val audioUrl = YouTubeService.getAudioUrl(track.url)
                if (audioUrl != null && player != null) {
                    val metadata = MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setArtworkUri(Uri.parse(track.thumbnailUrl))
                        .build()
                    val item = MediaItem.Builder()
                        .setUri(audioUrl)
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
        if (currentIndex + 1 < queue.size) {
            playFromQueue(queue, currentIndex + 1)
        }
    }

    fun playPrevious() {
        if (currentIndex - 1 >= 0) {
            playFromQueue(queue, currentIndex - 1)
        }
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

    BackHandler(enabled = showExpandedPlayer || selectedAlbum != null) {
        when {
            showExpandedPlayer -> showExpandedPlayer = false
            selectedAlbum != null -> selectedAlbum = null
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
                    if (playbackState == Player.STATE_ENDED) {
                        playNext()
                    }
                }
            })
        }
        updateInfo = UpdateManager.checkForUpdate()
    }

    Scaffold(
        containerColor = Color(0xFF0E0E12),
        bottomBar = {
            currentTrack?.let { track ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1C1C26))
                        .clickable { showExpandedPlayer = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = track.thumbnailUrl,
                        contentDescription = null,
                        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(track.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, color = Color.Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (isLoadingAudio) {
                        CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = {
                            player?.let { if (it.isPlaying) it.pause() else it.play() }
                        }) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = Color.White
                            )
                        }
                        IconButton(
                            onClick = { playNext() },
                            enabled = currentIndex + 1 < queue.size
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = "Próxima",
                                tint = if (currentIndex + 1 < queue.size) Color.White else Color.DarkGray
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (selectedAlbum != null) {
            AlbumDetailScreen(
                modifier = Modifier.padding(padding),
                album = selectedAlbum!!,
                tracks = albumTracks,
                isLoading = isLoadingAlbum,
                favorites = favorites,
                currentTrackUrl = currentTrack?.url,
                onBack = { selectedAlbum = null },
                onPlayAll = { playFromQueue(albumTracks, 0) },
                onShuffle = {
                    val shuffled = albumTracks.shuffled()
                    playFromQueue(shuffled, 0)
                },
                onTrackClick = { idx -> playFromQueue(albumTracks, idx) },
                onToggleFavorite = ::toggleFavorite
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text("App Música", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Buscar músicas ou álbuns...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(onClick = {
                        if (query.isBlank()) return@FilledIconButton
                        scope.launch {
                            isSearching = true
                            errorMsg = null
                            try {
                                val res = YouTubeService.searchAll(query)
                                songs = res.songs
                                albums = res.albums
                            } catch (e: Exception) {
                                errorMsg = "Erro na busca: ${e.message}"
                            }
                            isSearching = false
                        }
                    }) {
                        Icon(Icons.Default.Search, contentDescription = "Buscar")
                    }
                }

                Spacer(Modifier.height(10.dp))

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(FilterTab.entries) { tab ->
                        FilterChip(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            label = { Text(tab.label) }
                        )
                    }
                }

                errorMsg?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = Color(0xFFFF6B6B), fontSize = 13.sp)
                }

                Spacer(Modifier.height(10.dp))

                if (isSearching) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if ((selectedTab == FilterTab.ALL || selectedTab == FilterTab.ALBUMS) && albums.isNotEmpty()) {
                            item {
                                Text("Álbuns", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(albums) { album ->
                                        Column(
                                            modifier = Modifier
                                                .width(136.dp)
                                                .clickable { openAlbum(album) }
                                        ) {
                                            AsyncImage(
                                                model = album.thumbnailUrl,
                                                contentDescription = album.title,
                                                modifier = Modifier
                                                    .size(136.dp)
                                                    .clip(RoundedCornerShape(12.dp)),
                                                contentScale = ContentScale.Crop
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                album.title,
                                                color = Color.White,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                album.artist,
                                                color = Color.Gray,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                        }

                        if (selectedTab == FilterTab.ALL || selectedTab == FilterTab.SONGS) {
                            if (songs.isNotEmpty()) {
                                item {
                                    Text("Músicas", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                                itemsIndexed(songs) { index, track ->
                                    TrackRow(
                                        track = track,
                                        isCurrent = track.url == currentTrack?.url,
                                        isFavorite = favorites.any { it.url == track.url },
                                        onClick = { playFromQueue(songs, index) },
                                        onToggleFavorite = { toggleFavorite(track) }
                                    )
                                }
                            }
                        }

                        if (selectedTab == FilterTab.FAVORITES) {
                            if (favorites.isEmpty()) {
                                item {
                                    Text("Nenhuma música favorita ainda.", color = Color.Gray, fontSize = 14.sp)
                                }
                            } else {
                                itemsIndexed(favorites) { index, track ->
                                    TrackRow(
                                        track = track,
                                        isCurrent = track.url == currentTrack?.url,
                                        isFavorite = true,
                                        onClick = { playFromQueue(favorites, index) },
                                        onToggleFavorite = { toggleFavorite(track) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showExpandedPlayer && currentTrack != null) {
        ModalBottomSheet(
            onDismissRequest = { showExpandedPlayer = false },
            containerColor = Color(0xFF14141C)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AsyncImage(
                    model = currentTrack.thumbnailUrl,
                    contentDescription = null,
                    modifier = Modifier.size(200.dp).clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Crop
                )
                Spacer(Modifier.height(14.dp))
                Text(currentTrack.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(currentTrack.artist, color = Color.Gray, fontSize = 14.sp, maxLines = 1)
                Spacer(Modifier.height(14.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    IconButton(onClick = { playPrevious() }, enabled = currentIndex > 0) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Anterior", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    FilledIconButton(
                        onClick = { player?.let { if (it.isPlaying) it.pause() else it.play() } },
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    IconButton(onClick = { playNext() }, enabled = currentIndex + 1 < queue.size) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Próxima", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    "Fila de reprodução (${queue.size})",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Start)
                )
                Spacer(Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier.heightIn(max = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(queue) { idx, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (idx == currentIndex) Color(0xFF282838) else Color.Transparent)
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
                Spacer(Modifier.height(16.dp))
            }
        }
    }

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
                    Text("Uma nova versão com melhorias de reprodução do YouTube está pronta.")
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
private fun AlbumDetailScreen(
    modifier: Modifier,
    album: Album,
    tracks: List<Track>,
    isLoading: Boolean,
    favorites: List<Track>,
    currentTrackUrl: String?,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onTrackClick: (Int) -> Unit,
    onToggleFavorite: (Track) -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = album.thumbnailUrl,
                contentDescription = album.title,
                modifier = Modifier.size(110.dp).clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text(album.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(album.artist, color = Color.Gray, fontSize = 14.sp)
                Spacer(Modifier.height(4.dp))
                Text("${tracks.size} faixas", color = Color.Gray, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onPlayAll, enabled = tracks.isNotEmpty(), modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Tocar tudo")
            }
            OutlinedButton(onClick = onShuffle, enabled = tracks.isNotEmpty(), modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Shuffle, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Aleatório")
            }
        }

        Spacer(Modifier.height(14.dp))

        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(tracks) { index, track ->
                    TrackRow(
                        track = track,
                        trackNumber = index + 1,
                        isCurrent = track.url == currentTrackUrl,
                        isFavorite = favorites.any { it.url == track.url },
                        onClick = { onTrackClick(index) },
                        onToggleFavorite = { onToggleFavorite(track) }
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
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isCurrent) Color(0xFF262638) else Color(0xFF181820))
            .clickable { onClick() }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (trackNumber != null) {
            Text(
                "$trackNumber",
                color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.Gray,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(28.dp)
            )
        } else {
            AsyncImage(
                model = track.thumbnailUrl,
                contentDescription = null,
                modifier = Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(12.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                track.title,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.White,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = listOf(track.artist, formatDuration(track.duration)).filter { it.isNotBlank() }.joinToString(" • ")
            Text(sub, color = Color.Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        IconButton(onClick = onToggleFavorite) {
            Icon(
                imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = "Favoritar",
                tint = if (isFavorite) Color(0xFFFF5252) else Color.Gray
            )
        }
    }
}
