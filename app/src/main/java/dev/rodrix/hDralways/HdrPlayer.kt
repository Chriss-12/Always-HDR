package dev.rodrix.hdralways

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class PlaybackReport(val surface: String = "Sin superficie", val player: String = "Detenido", val format: String = "Sin formato", val firstFrame: Boolean = false, val error: String = "")

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class HdrPlayer(context: Context, val view: SurfaceView, val report: MutableStateFlow<PlaybackReport>) : SurfaceHolder.Callback, Player.Listener {
    private val player = ExoPlayer.Builder(context).build()
    private var pauseAfterFrame = false
    private var released = false
    init {
        report.value = PlaybackReport()
        view.holder.addCallback(this)
        if (view.holder.surface.isValid) {
            val frame = view.holder.surfaceFrame
            report.update { it.copy(surface = "${frame.width()}×${frame.height()} px") }
        }
        player.addListener(this)
        player.setVideoSurfaceView(view)
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.volume = 0f
        player.setMediaItem(MediaItem.fromUri("android.resource://${context.packageName}/${R.raw.hdr10_test}"))
    }
    fun play(paused: Boolean = false) {
        if (released) return
        pauseAfterFrame = paused
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        if (paused && report.value.firstFrame) player.pause() else player.play()
    }
    fun pause() { play(paused = true) }
    fun stop() { pauseAfterFrame = false; player.stop(); report.update { it.copy(firstFrame = false, player = "Detenido") } }
    override fun onRenderedFirstFrame() {
        report.update { it.copy(firstFrame = true) }
        if (pauseAfterFrame) player.pause()
    }
    override fun onPlaybackStateChanged(playbackState: Int) = refresh()
    override fun onIsPlayingChanged(isPlaying: Boolean) = refresh()
    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) = refresh()
    private fun refresh() {
        val format = player.videoFormat
        val state = when (player.playbackState) { Player.STATE_BUFFERING -> "Cargando"; Player.STATE_READY -> if (player.isPlaying) "Reproduciendo" else "En pausa"; Player.STATE_ENDED -> "Finalizado"; else -> "Detenido" }
        report.update { it.copy(player = state, format = format?.let { f -> "${f.sampleMimeType} ${f.width}×${f.height}; ${f.colorInfo}" } ?: it.format) }
    }
    override fun onPlayerError(error: PlaybackException) { android.util.Log.e("HDRAlways", "Error de reproducción", error); report.update { it.copy(error = "${error.errorCodeName}: ${error.message}") } }
    override fun surfaceCreated(holder: SurfaceHolder) { report.update { it.copy(surface = "Creada") } }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { report.update { it.copy(surface = "${width}×${height} px") } }
    override fun surfaceDestroyed(holder: SurfaceHolder) { report.update { it.copy(surface = "Destruida", firstFrame = false) } }
    fun release() { if (!released) { released = true; view.holder.removeCallback(this); player.release(); report.update { it.copy(surface = "Liberada", player = "Detenido", firstFrame = false) } } }
}
