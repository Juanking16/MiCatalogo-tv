package com.juanking16.micatalogotv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class MainActivity : Activity() {
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var statusText: TextView
    private lateinit var urlInput: EditText
    private lateinit var playButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        playerView = findViewById(R.id.player_view)
        statusText = findViewById(R.id.status_text)
        urlInput = findViewById(R.id.url_input)
        playButton = findViewById(R.id.play_button)

        playButton.setOnClickListener {
            val rawUrl = urlInput.text?.toString()?.trim().orEmpty()
            if (rawUrl.isBlank()) {
                showStatus("Escribe una URL directa de vídeo.")
            } else {
                runCatching { Uri.parse(rawUrl) }
                    .onSuccess { play(it) }
                    .onFailure { showStatus("No se pudo leer la URL: ${it.message.orEmpty()}") }
            }
        }

        handleMediaIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleMediaIntent(intent)
    }

    private fun handleMediaIntent(intent: Intent?) {
        val uri = intent?.data
        if (uri != null) {
            urlInput.setText(uri.toString())
            play(uri)
        } else {
            showStatus("Prueba de reproducción Media3\nIntroduce una URL directa HTTPS de vídeo y pulsa REPRODUCIR.")
        }
    }

    private fun play(uri: Uri) {
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") {
            showStatus("URL no compatible. Usa una dirección HTTP o HTTPS directa.")
            return
        }

        releasePlayer()
        showStatus("Conectando con el servidor…")

        player = ExoPlayer.Builder(applicationContext).build().also { exoPlayer ->
            playerView.player = exoPlayer
            exoPlayer.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> showStatus("Cargando vídeo…")
                        Player.STATE_READY -> {
                            statusText.visibility = View.GONE
                            playerView.keepScreenOn = true
                        }
                        Player.STATE_ENDED -> showStatus("La reproducción terminó.")
                        Player.STATE_IDLE -> Unit
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    showStatus(
                        "No se pudo reproducir este enlace.\n" +
                            "Código: ${error.errorCodeName}\n" +
                            (error.cause?.message ?: error.message ?: "Error sin detalle")
                    )
                }
            })
            exoPlayer.setMediaItem(MediaItem.fromUri(uri))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    private fun showStatus(message: String) {
        statusText.text = message
        statusText.visibility = View.VISIBLE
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
}
