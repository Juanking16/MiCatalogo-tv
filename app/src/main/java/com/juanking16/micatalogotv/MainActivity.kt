package com.juanking16.micatalogotv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.juanking16.micatalogotv.aiostreams.AioStreamsClient
import com.juanking16.micatalogotv.aiostreams.AioStreamsConnection
import com.juanking16.micatalogotv.aiostreams.AioStreamsConnectionStore

class MainActivity : Activity() {
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var statusText: TextView
    private lateinit var urlInput: EditText
    private lateinit var playButton: Button
    private lateinit var aioStreamsButton: Button
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        playerView = findViewById(R.id.player_view)
        statusText = findViewById(R.id.status_text)
        urlInput = findViewById(R.id.url_input)
        playButton = findViewById(R.id.play_button)
        aioStreamsButton = findViewById(R.id.aiostreams_button)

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
        aioStreamsButton.setOnClickListener { showAioStreamsSettings() }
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

    /**
     * The profile ID is supplied by the profile selector until the account/profile
     * module exposes its active ID directly. Each ID has a separate encrypted record.
     */
    private fun showAioStreamsSettings() {
        val store = AioStreamsConnectionStore(this)
        val profileInput = EditText(this).apply {
            hint = "ID interno del perfil"
            setSingleLine(true)
            setText("default")
        }
        val instanceInput = EditText(this).apply {
            hint = "URL de la instancia HTTPS"
            setSingleLine(true)
            setText("https://aiostreamsfortheweebsstable.midnightignite.me")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val uuidInput = EditText(this).apply {
            hint = "UUID de AIOStreams"
            setSingleLine(true)
        }
        val passwordInput = EditText(this).apply {
            hint = "Contraseña de AIOStreams"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val status = TextView(this).apply {
            text = "Las credenciales se guardan cifradas en este dispositivo."
            setPadding(0, 12, 0, 0)
        }

        fun addField(container: LinearLayout, field: EditText) {
            container.addView(field, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 8, 28, 0)
            addField(this, profileInput)
            addField(this, instanceInput)
            addField(this, uuidInput)
            addField(this, passwordInput)
            addView(status)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Conexión AIOStreams")
            .setView(content)
            .setPositiveButton("Guardar", null)
            .setNeutralButton("Probar conexión", null)
            .setNegativeButton("Cerrar", null)
            .create()

        val profileIdBeforeDialog = profileInput.text.toString()
        runCatching { store.load(profileIdBeforeDialog) }.getOrNull()?.let { saved ->
            instanceInput.setText(saved.instanceUrl)
            uuidInput.setText(saved.uuid)
            passwordInput.setText(saved.password)
        }

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val profileId = profileInput.text.toString().trim()
                val connection = AioStreamsConnection(
                    instanceUrl = instanceInput.text.toString().trim(),
                    uuid = uuidInput.text.toString().trim(),
                    password = passwordInput.text.toString()
                )
                runCatching { store.save(profileId, connection) }
                    .onSuccess {
                        status.text = "Conexión guardada cifrada para el perfil '$profileId'."
                        Toast.makeText(this, "Conexión AIOStreams guardada.", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure {
                        status.text = it.message ?: "No se pudo guardar la conexión."
                    }
            }

            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val profileId = profileInput.text.toString().trim()
                val connection = AioStreamsConnection(
                    instanceUrl = instanceInput.text.toString().trim(),
                    uuid = uuidInput.text.toString().trim(),
                    password = passwordInput.text.toString()
                )
                val validation = runCatching {
                    require(profileId.isNotBlank()) { "Escribe el ID del perfil." }
                    require(connection.instanceUrl.startsWith("https://", ignoreCase = true)) {
                        "La instancia debe usar HTTPS."
                    }
                    require(connection.uuid.isNotBlank() && connection.password.isNotBlank()) {
                        "Completa el UUID y la contraseña."
                    }
                }
                if (validation.isFailure) {
                    status.text = validation.exceptionOrNull()?.message ?: "Datos no válidos."
                    return@setOnClickListener
                }

                status.text = "Conectando y buscando una película de prueba…"
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled = false
                Thread {
                    val outcome = runCatching {
                        AioStreamsClient(connection).search(
                            type = "movie",
                            id = "tt0133093",
                            format = true
                        )
                    }
                    mainHandler.post {
                        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled = true
                        outcome.onSuccess { result ->
                            status.text = "Conexión correcta. Resultados: ${result.results.size}. Filtrados: ${result.filtered}.\nPulsa Guardar para conservar esta conexión."
                        }.onFailure { error ->
                            status.text = "No se pudo conectar: ${error.message ?: "error desconocido"}"
                        }
                    }
                }.start()
            }
        }
        dialog.show()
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
