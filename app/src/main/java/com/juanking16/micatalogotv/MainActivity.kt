package com.juanking16.micatalogotv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.PlayerView

class MainActivity : Activity() {
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        playerView = findViewById(R.id.player_view)
        statusText = findViewById(R.id.status_text)
        Log.i(TAG, "Iniciando laboratorio JuanPlayer")
        handleMediaIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleMediaIntent(intent)
    }

    private fun handleMediaIntent(intent: Intent?) {
        val uri: Uri? = intent?.data
        if (uri != null) {
            Log.i(TAG, "URI recibida: scheme=${uri.scheme}, type=${intent.type}, host=${uri.host}")
            play(uri)
        } else {
            statusText.visibility = View.VISIBLE
            statusText.text = DeviceDiagnostics.createReport(this)
        }
    }

    private fun play(uri: Uri) {
        releasePlayer()
        statusText.visibility = View.GONE
        Log.i(TAG, "Preparando reproducción: $uri")
        player = ExoPlayer.Builder(this).build().also { exoPlayer ->
            playerView.player = exoPlayer
            exoPlayer.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    val state = when (playbackState) {
                        Player.STATE_IDLE -> "IDLE"
                        Player.STATE_BUFFERING -> "BUFFERING"
                        Player.STATE_READY -> "READY"
                        Player.STATE_ENDED -> "ENDED"
                        else -> "UNKNOWN"
                    }
                    Log.i(TAG, "Estado: $state, isPlaying=${exoPlayer.isPlaying}, position=${exoPlayer.currentPosition}")
                }

                override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                    Log.i(TAG, "Video: ${videoSize.width}x${videoSize.height}, pixelRatio=${videoSize.pixelWidthHeightRatio}")
                }

                override fun onPlayerError(error: PlaybackException) {
                    Log.e(TAG, "Error de reproducción: ${error.errorCodeName} / ${error.message}", error)
                    statusText.visibility = View.VISIBLE
                    statusText.text = "ERROR DE REPRODUCCIÓN\n${error.errorCodeName}\n${error.message ?: "Sin detalle"}"
                }
            })
            exoPlayer.addAnalyticsListener(object : AnalyticsListener {
                override fun onRenderedFirstFrame(
                    eventTime: AnalyticsListener.EventTime,
                    output: Any,
                    renderTimeMs: Long
                ) {
                    Log.i(TAG, "Primer frame renderizado en ${renderTimeMs} ms")
                }
            })
            exoPlayer.setMediaItem(MediaItem.fromUri(uri))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    private fun releasePlayer() {
        playerView.player = null
        player?.release()
        player = null
    }

    override fun onStop() {
        releasePlayer()
        super.onStop()
    }

    companion object {
        private const val TAG = "JuanPlayerDiag"
    }
}
