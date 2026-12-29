package com.mustwake.alarm.spiritual.audio

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * Local-only practice background audio. Android's media routing follows the
 * active output route (Bluetooth when connected, device speaker otherwise).
 * Media3 manages audio focus so other apps and calls can interrupt safely.
 */
class SpiritualAudioPlayer(context: Context) {
    private val player = ExoPlayer.Builder(context.applicationContext).build().apply {
        setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true
        )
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
