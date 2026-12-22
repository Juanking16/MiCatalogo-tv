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
import com.juanking16.micatalogotv.aiostreams.AioStreamsMetadataResolver
import com.juanking16.micatalogotv.aiostreams.AioStreamsStreamSelector
import com.juanking16.micatalogotv.aiostreams.AioStreamsMedia3Adapter
import com.juanking16.micatalogotv.aiostreams.RankedAioStream
import com.juanking16.micatalogotv.aiostreams.TorrentCandidateFactory
import com.juanking16.micatalogotv.aiostreams.TorrentCandidateResult
import com.juanking16.micatalogotv.aiostreams.LibtorrentDownloadEngine
import com.juanking16.micatalogotv.aiostreams.LocalTorrentHttpServer
import com.juanking16.micatalogotv.aiostreams.TorrentMedia3Adapter
import java.io.File
import com.juanking16.micatalogotv.aiostreams.StreamPlaybackRoute
import androidx.media3.common.util.UnstableApi

class MainActivity : Activity() {
    private var player: ExoPlayer? = null
    private var torrentEngine: LibtorrentDownloadEngine? = null
    private var torrentHttpServer: LocalTorrentHttpServer? = null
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
            val query = urlInput.text?.toString()?.trim().orEmpty()
            if (query.isBlank()) {
                showStatus("Escribe un título, un IMDb ID o una URL directa.")
            } else if (query.startsWith("https://", true) || query.startsWith("http://", true)) {
                runCatching { Uri.parse(query) }
                    .onSuccess { play(it) }
                    .onFailure { showStatus("No se pudo leer la URL: ${it.message.orEmpty()}") }
            } else {
                searchAndPlay(query)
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
                            val diagnostics = buildList {
                                result.errors.forEach { add("ERROR ${it.title}: ${it.description}") }
                                result.statistics.forEach { add("${it.title}: ${it.description}") }
                            }.take(8)
                            val detail = if (diagnostics.isEmpty()) {
                                "La API no reportó errores por fuente."
                            } else {
                                diagnostics.joinToString("\\n")
                            }
                            status.text = "Conexión correcta. Resultados: ${result.results.size}. Filtrados: ${result.filtered}.\\n$detail\\nPulsa Guardar para conservar esta conexión."
                        }.onFailure { error ->
                            status.text = "No se pudo conectar: ${error.message ?: "error desconocido"}"
                        }
                    }
                }.start()
            }
        }
        dialog.show()
    }


    private fun searchAndPlay(query: String) {
        val connection = runCatching { AioStreamsConnectionStore(this).load("default") }
            .getOrNull()
        if (connection == null) {
            showStatus("Primero configura y guarda AIOStreams en el botón AIOSTREAMS (perfil: default).")
            return
        }

        showStatus("Buscando la película y consultando AIOStreams…")
        playButton.isEnabled = false
        Thread {
            val outcome = runCatching {
                val imdbId = if (query.matches(Regex("(?i)^tt[0-9]{7,10}$"))) {
                    query
                } else {
                    AioStreamsMetadataResolver().findMovieImdbId(query)
                }
                val response = AioStreamsClient(connection).search(
                    type = "movie",
                    id = imdbId,
                    format = true
                )
                Pair(imdbId, AioStreamsStreamSelector().rank(response.results))
            }
            mainHandler.post {
                playButton.isEnabled = true
                outcome.onSuccess { (imdbId, ranked) ->
                    if (ranked.isEmpty()) {
                        showStatus("AIOStreams no encontró streams para $imdbId. Revisa los complementos y sus filtros.")
                    } else {
                        showStreamChoices(query, ranked)
                    }
                }.onFailure { error ->
                    showStatus("No se pudo buscar: ${error.message ?: "error desconocido"}")
                }
            }
        }.start()
    }

    private fun showStreamChoices(
        title: String,
        ranked: List<RankedAioStream>
    ) {
        val labels = ranked.mapIndexed { index, item ->
            val route = when (item.route) {
                StreamPlaybackRoute.MEDIA3_DIRECT -> "DIRECTO · Media3"
                StreamPlaybackRoute.EXTERNAL_HANDLER -> "EXTERNO · requiere adaptador"
                StreamPlaybackRoute.TORRENT_PENDING -> "TORRENT · motor local"
                StreamPlaybackRoute.YOUTUBE_PENDING -> "YOUTUBE · pendiente"
                StreamPlaybackRoute.USENET_PENDING -> "USENET · pendiente"
                StreamPlaybackRoute.UNSUPPORTED -> "NO COMPATIBLE"
            }
            val streamName = item.stream.name
                ?: item.stream.filename
                ?: item.stream.description
                ?: item.stream.type
            val addon = item.stream.addon?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            val seeders = item.stream.seeders?.let { " · $it seeders" }.orEmpty()
            "${index + 1}. [$route]$addon$seeders $streamName"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Streams: $title")
            .setItems(labels) { _, which ->
                val selected = ranked[which]
                when (selected.route) {
                    StreamPlaybackRoute.MEDIA3_DIRECT -> playAioStream(selected)
                    StreamPlaybackRoute.EXTERNAL_HANDLER -> showStatus(
                        "Este proveedor entrega un enlace externo. Todavía no hay un adaptador para abrirlo dentro de MiCatalogo."
                    )
                    StreamPlaybackRoute.TORRENT_PENDING -> startTorrentPlayback(selected)
                    StreamPlaybackRoute.YOUTUBE_PENDING -> showStatus(
                        "Este resultado requiere el adaptador de YouTube, aún no integrado."
                    )
                    StreamPlaybackRoute.USENET_PENDING -> showStatus(
                        "Este resultado requiere un adaptador Usenet, aún no integrado."
                    )
                    StreamPlaybackRoute.UNSUPPORTED -> showStatus(
                        "El resultado no tiene una ruta de reproducción compatible."
                    )
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun startTorrentPlayback(candidate: RankedAioStream) {
        releasePlayer()
        val parsed = TorrentCandidateFactory.fromStream(candidate.stream)
        val torrentCandidate = when (parsed) {
            is TorrentCandidateResult.Ready -> parsed.candidate
            is TorrentCandidateResult.Rejected -> {
                showStatus("Torrent no válido: ${parsed.reason}")
                return
            }
        }

        showStatus("Consultando metadatos del torrent…")
        val engine = LibtorrentDownloadEngine(File(cacheDir, "torrent-engine"))
        torrentEngine = engine
        engine.inspect(torrentCandidate) { result ->
            mainHandler.post {
                when (result) {
                    is LibtorrentDownloadEngine.Result.MetadataReady -> {
                        val videoFiles = result.files.filter { file ->
                            val extension = file.path.substringAfterLast('.', "").lowercase()
                            extension in setOf("mp4", "mkv", "avi", "mov", "webm", "m4v", "ts", "m2ts")
                        }
                        if (videoFiles.isEmpty()) {
                            showStatus("El torrent no contiene un archivo de vídeo compatible.")
                            return@post
                        }
                        val labels = videoFiles.map { file ->
                            val sizeMb = file.sizeBytes / (1024.0 * 1024.0)
                            "${file.path} · %.1f MB".format(java.util.Locale.ROOT, sizeMb)
                        }.toTypedArray()
                        AlertDialog.Builder(this)
                            .setTitle("Selecciona el archivo de vídeo")
                            .setItems(labels) { _, index ->
                                startSelectedTorrentFile(engine, torrentCandidate, videoFiles[index])
                            }
                            .setNegativeButton("Cancelar") { _, _ -> releasePlayer() }
                            .show()
                    }
                    is LibtorrentDownloadEngine.Result.DownloadStarted ->
                        showStatus("Preparando el flujo local…")
                    is LibtorrentDownloadEngine.Result.Failed ->
                        showStatus("No se pudo preparar el torrent: ${result.message}")
                }
            }
        }
    }

    private fun startSelectedTorrentFile(
        engine: LibtorrentDownloadEngine,
        candidate: com.juanking16.micatalogotv.aiostreams.TorrentPlaybackCandidate,
        file: LibtorrentDownloadEngine.TorrentFile
    ) {
        showStatus("Iniciando descarga selectiva y preparando reproducción…")
        engine.startSelectedFile(candidate, file.index) { result ->
            when (result) {
                is LibtorrentDownloadEngine.Result.DownloadStarted -> {
                    val prepared = runCatching {
                        val deadline = System.currentTimeMillis() + 15_000
                        while (!result.localFile.isFile && System.currentTimeMillis() < deadline) {
                            Thread.sleep(100)
                        }
                        check(result.localFile.isFile) { "libtorrent no creó el archivo seleccionado." }
                        val server = LocalTorrentHttpServer(
                            file = result.localFile,
                            contentLength = file.sizeBytes,
                            readinessGate = engine.createReadinessGate(file.index)
                        )
                        server to server.start()
                    }
                    mainHandler.post {
                        prepared.onSuccess { (server, endpoint) ->
                            torrentHttpServer?.close()
                            torrentHttpServer = server
                            playTorrentEndpoint(endpoint, file.path)
                        }.onFailure { error ->
                            showStatus("No se pudo abrir el flujo local: ${error.message ?: "error desconocido"}")
                        }
                    }
                }
                is LibtorrentDownloadEngine.Result.MetadataReady -> Unit
                is LibtorrentDownloadEngine.Result.Failed ->
                    mainHandler.post { showStatus("No se pudo iniciar el torrent: ${result.message}") }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun playTorrentEndpoint(
        endpoint: LocalTorrentHttpServer.Started,
        title: String
    ) {
        runCatching {
            releasePlayerOnly()
            val exoPlayer = TorrentMedia3Adapter.createPlayer(this)
            player = exoPlayer
            playerView.player = exoPlayer
            exoPlayer.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> showStatus("Esperando piezas del torrent…")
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
                        "Error reproduciendo torrent. ${error.errorCodeName}\n" +
                            (error.cause?.message ?: error.message ?: "Error sin detalle")
                    )
                }
            })
            TorrentMedia3Adapter.prepareAndPlay(exoPlayer, endpoint, title)
            showStatus("Abriendo torrent: $title")
        }.onFailure { error ->
            showStatus("No se pudo iniciar Media3: ${error.message ?: "error desconocido"}")
        }
    }

    private fun releasePlayerOnly() {
        playerView.player = null
        player?.release()
        player = null
    }

    @OptIn(UnstableApi::class)
    private fun playAioStream(candidate: RankedAioStream) {
        runCatching {
            releasePlayer()
            val exoPlayer = AioStreamsMedia3Adapter.createPlayer(this, candidate)
            player = exoPlayer
            playerView.player = exoPlayer
            exoPlayer.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> showStatus("Cargando stream de AIOStreams…")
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
                        "Media3 no pudo reproducir este stream.\\n" +
                            "Código: ${error.errorCodeName}\\n" +
                            (error.cause?.message ?: error.message ?: "Error sin detalle")
                    )
                }
            })
            AioStreamsMedia3Adapter.prepareAndPlay(exoPlayer, candidate)
            showStatus("Abriendo: ${candidate.stream.name ?: candidate.stream.filename ?: "stream"}")
        }.onFailure { error ->
            showStatus("No se pudo abrir el stream: ${error.message ?: "error desconocido"}")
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
        releasePlayerOnly()
        torrentHttpServer?.close()
        torrentHttpServer = null
        torrentEngine?.close()
        torrentEngine = null
    }

    override fun onStop() {
        releasePlayer()
        super.onStop()
    }
}
