package com.pixeltune.app.audio

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/** 简单播放器封装：原曲（content URI）与转换结果（file URI）共用。 */
class AudioPlayer(context: Context) {

    val player: ExoPlayer = ExoPlayer.Builder(context).build().apply {
        repeatMode = Player.REPEAT_MODE_OFF
    }

    private var currentUri: Uri? = null

    fun load(uri: Uri, play: Boolean = false) {
        if (currentUri == uri) {
            if (play) player.play()
            return
        }
        currentUri = uri
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        if (play) player.play()
    }

    fun toggle() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekToFraction(f: Float) {
        val d = player.duration
        if (d > 0) player.seekTo((d * f.coerceIn(0f, 1f)).toLong())
    }

    fun seekToMs(ms: Long) {
        player.seekTo(ms.coerceAtLeast(0))
    }

    val isPlaying: Boolean get() = player.isPlaying
    val positionMs: Long get() = player.currentPosition.coerceAtLeast(0)
    val durationMs: Long get() = player.duration.coerceAtLeast(0)

    /** 播放状态回调（避免用轮询判断 isPlaying 造成 UI 抖动）。 */
    fun addListener(listener: Player.Listener) {
        player.addListener(listener)
    }

    fun release() {
        player.release()
    }
}
