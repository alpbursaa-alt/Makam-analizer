package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class FilePlayerState(
    val uri: Uri? = null,
    val displayName: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

/**
 * Local MediaPlayer wrapper providing synchronized playback + cursor tracking
 * for user-selected mp3/wav/m4a audio files.
 */
class FilePlayerController(private val context: Context) {
    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null

    private val _state = MutableStateFlow(FilePlayerState())
    val state: StateFlow<FilePlayerState> = _state.asStateFlow()

    fun load(uri: Uri, displayName: String?) {
        release()
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(context, uri)
                prepare()
                setOnCompletionListener {
                    _state.value = _state.value.copy(isPlaying = false, positionMs = 0L)
                }
            }
            mediaPlayer = mp
            _state.value = FilePlayerState(
                uri = uri,
                displayName = displayName ?: "Ses dosyası",
                isPlaying = false,
                positionMs = 0L,
                durationMs = mp.duration.toLong().coerceAtLeast(0L)
            )
        } catch (_: Exception) {
            _state.value = FilePlayerState()
        }
    }

    fun togglePlayPause(scope: CoroutineScope) {
        val mp = mediaPlayer ?: return
        if (mp.isPlaying) {
            mp.pause()
            progressJob?.cancel()
            _state.value = _state.value.copy(isPlaying = false, positionMs = mp.currentPosition.toLong())
        } else {
            mp.start()
            _state.value = _state.value.copy(isPlaying = true)
            progressJob?.cancel()
            progressJob = scope.launch {
                while (isActive && mediaPlayer?.isPlaying == true) {
                    _state.value = _state.value.copy(positionMs = (mediaPlayer?.currentPosition ?: 0).toLong())
                    delay(80L)
                }
            }
        }
    }

    fun seekTo(ms: Long) {
        val mp = mediaPlayer ?: return
        val clamped = ms.coerceIn(0L, mp.duration.toLong().coerceAtLeast(0L))
        mp.seekTo(clamped.toInt())
        _state.value = _state.value.copy(positionMs = clamped)
    }

    fun release() {
        progressJob?.cancel()
        progressJob = null
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        _state.value = FilePlayerState()
    }
}
