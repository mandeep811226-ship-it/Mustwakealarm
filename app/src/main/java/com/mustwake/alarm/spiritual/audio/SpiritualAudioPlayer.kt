package com.mustwake.alarm.spiritual.audio

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * Local-only practice background audio. Android's media routing follows the
 * active output route (Bluetooth when connected, device speaker otherwise).
 * Media3 manages audio focus so other apps and calls can interrupt safely.
 */
enum class PracticeAudioState { NONE, PREPARING, READY, PLAYING, PAUSED, COMPLETED, ERROR }

class SpiritualAudioPlayer(context: Context) {
    /** Reports the real Media3 state. It does not prove that sound is physically audible. */
    var onPlaybackState: ((PracticeAudioState, String?) -> Unit)? = null

    private val player = ExoPlayer.Builder(context.applicationContext).build().apply {
        setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true
        )
        setHandleAudioBecomingNoisy(true)
        addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = publish(player)
        })
    }

    private fun publish(p: Player) {
        val error: PlaybackException? = p.playerError
        val state = when {
            error != null -> PracticeAudioState.ERROR
            p.isPlaying -> PracticeAudioState.PLAYING
            p.playbackState == Player.STATE_BUFFERING -> PracticeAudioState.PREPARING
            p.playbackState == Player.STATE_ENDED -> PracticeAudioState.COMPLETED
            p.playbackState == Player.STATE_READY ->
                if (p.playWhenReady) PracticeAudioState.READY else PracticeAudioState.PAUSED
            else -> PracticeAudioState.NONE
        }
        onPlaybackState?.invoke(state, error?.errorCodeName)
    }
 
    fun play(uri: Uri, loop: Boolean = true, volume: Float = 0.35f) {
        player.stop()
        player.clearMediaItems()
        player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        player.volume = volume.coerceIn(0f, 1f)
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.play()
    }

    fun pause() = player.pause()

    fun resume() {
        if (player.mediaItemCount > 0) player.play()
    }

    fun setVolume(volume: Float) {
        player.volume = volume.coerceIn(0f, 1f)
    }

    fun stop() {
        player.stop()
        player.clearMediaItems()
    }

    fun release() = player.release()
}
