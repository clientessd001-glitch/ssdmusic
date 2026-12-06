package com.app.musica

import android.content.Context
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class PlaybackUiState(
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val currentRadio: RadioStation? = null,
    val isVideoMode: Boolean = false,
    val isPlayingOffline: Boolean = false,
    val isLoadingAudio: Boolean = false,
    val playbackSpeed: Float = 1f,
    val boostPercent: Int = 0,
    val errorMsg: String? = null
) {
    val currentTrack: Track? get() = queue.getOrNull(currentIndex)
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private lateinit var exoPlayer: ExoPlayer

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loadJob: Job? = null
    private var prefetchJob: Job? = null
    private var transitionWakeLock: PowerManager.WakeLock? = null

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var enhancerSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    // Controle para garantir que a próxima faixa inicie tocando mesmo com a tela bloqueada
    private var pendingAutoPlay: Boolean = false
    private var usedPrefetchedUrl: Boolean = false
    private var retriedCurrentTrack: Boolean = false

    private data class CachedAudioUrl(val streamUrl: String, val timestampMs: Long)
    private val prefetchedAudioUrls = ConcurrentHashMap<String, CachedAudioUrl>()

    companion object {
        private const val PREFETCH_TTL_MS = 25 * 60 * 1000L
        private const val MAX_GAIN_MB = 1200 // +12 dB (limite seguro contra distorção)

        @Volatile
        private var instance: PlaybackService? = null

        private val _state = MutableStateFlow(PlaybackUiState())
        val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

        fun playQueue(
            newQueue: List<Track>,
            startIndex: Int,
            forceVideo: Boolean = false,
            resumePosMs: Long? = null
        ) {
            instance?.internalPlayQueue(newQueue, startIndex, forceVideo, resumePosMs)
        }

        fun playNext() {
            instance?.internalPlayNext()
        }

        fun playPrevious() {
            instance?.internalPlayPrevious()
        }

        fun playRadio(station: RadioStation) {
            instance?.internalPlayRadio(station)
        }

        fun setPlaybackSpeed(speed: Float) {
            instance?.internalSetPlaybackSpeed(speed)
        }

        fun setVolumeBoost(percent: Int) {
            instance?.internalSetVolumeBoost(percent)
        }

        fun clearError() {
            _state.update { it.copy(errorMsg = null) }
        }

        fun pauseAndReset() {
            instance?.internalPauseAndReset()
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this

        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        transitionWakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "SSDMusic::TrackTransitionLock"
        )?.apply { setReferenceCounted(false) }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        val savedBoost = LibraryManager.loadVolumeBoost(applicationContext)
        _state.update { it.copy(boostPercent = savedBoost) }
        applyVolumeBoost(savedBoost)

        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                applyVolumeBoost(_state.value.boostPercent)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    pendingAutoPlay = false
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        if (pendingAutoPlay) {
                            pendingAutoPlay = false
                            exoPlayer.playWhenReady = true
                            if (!exoPlayer.isPlaying) {
                                exoPlayer.play()
                            }
                        }
                        applyVolumeBoost(_state.value.boostPercent)
                    }

                    Player.STATE_ENDED -> {
                        val s = _state.value
                        if (s.currentRadio == null && !s.isLoadingAudio) {
                            if (s.currentIndex + 1 < s.queue.size) {
                                internalPlayNext()
                            }
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val s = _state.value
                val track = s.currentTrack
                if (s.currentRadio == null && track != null && usedPrefetchedUrl && !retriedCurrentTrack) {
                    // Se o link pré-carregado expirou, limpa o cache e tenta buscar um novo uma vez
                    prefetchedAudioUrls.remove(track.url)
                    retriedCurrentTrack = true
                    internalPlayQueue(s.queue, s.currentIndex, s.isVideoMode, null)
                } else {
                    pendingAutoPlay = false
                    _state.update {
                        it.copy(
                            isLoadingAudio = false,
                            errorMsg = "Erro na reprodução: ${error.errorCodeName}"
                        )
                    }
                }
            }
        })

        mediaSession = MediaSession.Builder(this, exoPlayer).build()
    }

    private fun acquireTransitionLock() {
        runCatching {
            transitionWakeLock?.let { lock ->
                if (!lock.isHeld) lock.acquire(30_000L)
            }
        }
    }

    private fun releaseTransitionLock() {
        runCatching {
            transitionWakeLock?.let { lock ->
                if (lock.isHeld) lock.release()
            }
        }
    }

    private fun applyVolumeBoost(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        val sessionId = exoPlayer.audioSessionId
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId <= 0) return

        runCatching {
            if (loudnessEnhancer == null || enhancerSessionId != sessionId) {
                loudnessEnhancer?.release()
                loudnessEnhancer = LoudnessEnhancer(sessionId)
                enhancerSessionId = sessionId
            }
            val gainMb = (clamped * MAX_GAIN_MB) / 100
            loudnessEnhancer?.setTargetGain(gainMb)
            loudnessEnhancer?.enabled = gainMb > 0
        }
    }

    private fun internalSetVolumeBoost(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        LibraryManager.saveVolumeBoost(applicationContext, clamped)
        _state.update { it.copy(boostPercent = clamped) }
        applyVolumeBoost(clamped)
    }

    private fun internalSetPlaybackSpeed(speed: Float) {
        _state.update { it.copy(playbackSpeed = speed) }
        exoPlayer.setPlaybackSpeed(speed)
    }

    private fun internalPauseAndReset() {
        loadJob?.cancel()
        prefetchJob?.cancel()
        pendingAutoPlay = false
        exoPlayer.pause()
        _state.update { it.copy(currentRadio = null, isLoadingAudio = false, errorMsg = null) }
    }

    private fun internalPlayRadio(station: RadioStation) {
        loadJob?.cancel()
        prefetchJob?.cancel()
        usedPrefetchedUrl = false
        retriedCurrentTrack = false
        pendingAutoPlay = true

        _state.update {
            it.copy(
                currentRadio = station,
                isVideoMode = false,
                isPlayingOffline = false,
                playbackSpeed = 1f,
                isLoadingAudio = true,
                errorMsg = null
            )
        }
        exoPlayer.setPlaybackSpeed(1f)

        loadJob = serviceScope.launch {
            acquireTransitionLock()
            try {
                val metadata = MediaMetadata.Builder()
                    .setTitle(station.name)
                    .setArtist("Rádio ao vivo • ${station.state}")
                    .setArtworkUri(Uri.parse(station.favicon))
                    .build()
                val item = MediaItem.Builder()
                    .setUri(station.streamUrl)
                    .setMediaMetadata(metadata)
                    .build()
                exoPlayer.setMediaItem(item)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
                exoPlayer.play()
            } catch (e: Exception) {
                pendingAutoPlay = false
                _state.update { it.copy(errorMsg = "Erro na rádio: ${e.message}") }
            } finally {
                _state.update { it.copy(isLoadingAudio = false) }
                releaseTransitionLock()
            }
        }
    }

    private fun internalPlayQueue(
        newQueue: List<Track>,
        startIndex: Int,
        forceVideo: Boolean = false,
        resumePosMs: Long? = null
    ) {
        if (newQueue.isEmpty() || startIndex !in newQueue.indices) return
        val track = newQueue[startIndex]

        // Salva progresso do podcast anterior antes de trocar
        val prevTrack = _state.value.currentTrack
        if (prevTrack?.isPodcast == true && _state.value.currentRadio == null) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (pos > 5000L) {
                LibraryManager.savePodcastProgress(applicationContext, prevTrack.url, pos)
            }
        }

        loadJob?.cancel()
        prefetchJob?.cancel()
        usedPrefetchedUrl = false
        pendingAutoPlay = true

        _state.update {
            it.copy(
                currentRadio = null,
                queue = newQueue,
                currentIndex = startIndex,
                isVideoMode = forceVideo,
                isLoadingAudio = true,
                errorMsg = null
            )
        }

        loadJob = serviceScope.launch {
            acquireTransitionLock()
            try {
                val savedPodPos = if (track.isPodcast) {
                    LibraryManager.getPodcastProgress(applicationContext, track.url)
                } else 0L
                val startPos = resumePosMs ?: savedPodPos

                val mediaUri: Uri? = if (forceVideo) {
                    _state.update { it.copy(isPlayingOffline = false) }
                    withContext(Dispatchers.IO) { YouTubeService.getVideoUrl(track.url) }?.let { Uri.parse(it) }
                } else {
                    val offlineFile = LibraryManager.getOfflineFile(applicationContext, track.url)
                    if (offlineFile != null) {
                        _state.update { it.copy(isPlayingOffline = true) }
                        Uri.fromFile(offlineFile)
                    } else {
                        _state.update { it.copy(isPlayingOffline = false) }
                        val cached = prefetchedAudioUrls[track.url]
                        val now = System.currentTimeMillis()
                        if (cached != null && (now - cached.timestampMs) < PREFETCH_TTL_MS) {
                            usedPrefetchedUrl = true
                            Uri.parse(cached.streamUrl)
                        } else {
                            prefetchedAudioUrls.remove(track.url)
                            withContext(Dispatchers.IO) { YouTubeService.getAudioUrl(track.url) }?.let { Uri.parse(it) }
                        }
                    }
                }

                if (mediaUri != null) {
                    retriedCurrentTrack = false
                    val metadata = MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setArtworkUri(Uri.parse(track.thumbnailUrl))
                        .build()
                    val item = MediaItem.Builder()
                        .setUri(mediaUri)
                        .setMediaMetadata(metadata)
                        .build()

                    exoPlayer.setMediaItem(item)
                    exoPlayer.prepare()
                    if (startPos > 0L) exoPlayer.seekTo(startPos)
                    exoPlayer.setPlaybackSpeed(if (track.isPodcast) _state.value.playbackSpeed else 1f)
                    exoPlayer.playWhenReady = true
                    exoPlayer.play()

                    // Pré-carrega a próxima faixa em segundo plano para troca instantânea com tela bloqueada
                    scheduleNextTrackPrefetch(newQueue, startIndex + 1)
                } else {
                    pendingAutoPlay = false
                    _state.update {
                        it.copy(
                            isVideoMode = if (forceVideo) false else it.isVideoMode,
                            errorMsg = if (forceVideo) "Videoclipe indisponível." else "Áudio indisponível para: ${track.title}"
                        )
                    }
                }
            } catch (e: Exception) {
                pendingAutoPlay = false
                _state.update { it.copy(errorMsg = "Erro ao tocar: ${e.message}") }
            } finally {
                _state.update { it.copy(isLoadingAudio = false) }
                releaseTransitionLock()
            }
        }
    }

    private fun scheduleNextTrackPrefetch(queue: List<Track>, nextIndex: Int) {
        if (nextIndex !in queue.indices) return
        val nextTrack = queue[nextIndex]
        if (LibraryManager.getOfflineFile(applicationContext, nextTrack.url) != null) return

        val existing = prefetchedAudioUrls[nextTrack.url]
        if (existing != null && (System.currentTimeMillis() - existing.timestampMs) < PREFETCH_TTL_MS) return

        prefetchJob?.cancel()
        prefetchJob = serviceScope.launch(Dispatchers.IO) {
            runCatching {
                val url = YouTubeService.getAudioUrl(nextTrack.url)
                if (!url.isNullOrBlank()) {
                    prefetchedAudioUrls[nextTrack.url] = CachedAudioUrl(url, System.currentTimeMillis())
                }
            }
        }
    }

    private fun internalPlayNext() {
        val s = _state.value
        if (s.currentRadio == null && s.currentIndex + 1 < s.queue.size) {
            retriedCurrentTrack = false
            internalPlayQueue(s.queue, s.currentIndex + 1)
        }
    }

    private fun internalPlayPrevious() {
        val s = _state.value
        if (s.currentRadio == null && s.currentIndex - 1 >= 0) {
            retriedCurrentTrack = false
            internalPlayQueue(s.queue, s.currentIndex - 1)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        instance = null
        loadJob?.cancel()
        prefetchJob?.cancel()
        serviceScope.cancel()
        releaseTransitionLock()
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
