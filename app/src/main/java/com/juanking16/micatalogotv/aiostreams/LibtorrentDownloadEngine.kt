package com.juanking16.micatalogotv.aiostreams

import com.frostwire.jlibtorrent.Priority
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.SessionParams
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.alerts.Alert
import com.frostwire.jlibtorrent.AlertListener
import com.frostwire.jlibtorrent.alerts.AlertType
import com.frostwire.jlibtorrent.swig.torrent_flags_t
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Owns one bounded libtorrent session for an explicitly selected torrent.
 *
 * This stage fetches metadata and starts downloading only the user-selected
 * file. It intentionally does not start from search results and does not yet
 * expose the file to Media3; the loopback HTTP Range bridge is a separate stage.
 */
class LibtorrentDownloadEngine(
    private val rootDirectory: File,
    private val metadataTimeoutSeconds: Int = 45,
    private val maxSelectedFileBytes: Long = 4L * 1024 * 1024 * 1024,
    private val reserveFreeBytes: Long = 512L * 1024 * 1024,
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
) : AutoCloseable {

    data class TorrentFile(
        val index: Int,
        val path: String,
        val sizeBytes: Long
    )

    sealed interface Result {
        data class MetadataReady(val files: List<TorrentFile>) : Result
        data class DownloadStarted(val file: TorrentFile, val localFile: File) : Result
        data class Failed(val message: String, val cause: Throwable? = null) : Result
    }

    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private var session: SessionManager? = null
    private var activeInfo: TorrentInfo? = null
    private var activeFile: File? = null
    private var activeHandle: TorrentHandle? = null
    private var activeFileIndex: Int? = null

    /**
     * Fetches only torrent metadata. Call from any thread; callback is invoked
     * on the engine's worker thread. No media files are downloaded here.
     */
    fun inspect(
        candidate: TorrentPlaybackCandidate,
        callback: (Result) -> Unit
    ) {
        executor.execute {
            val diagnosticEvents = ConcurrentLinkedQueue<String>()
            var diagnosticManager: SessionManager? = null
            var diagnosticListener: AlertListener? = null
            try {
                ensureOpen()
                val manager = ensureSession()
                diagnosticManager = manager
                val listener = object : AlertListener {
                    override fun types(): IntArray = intArrayOf(
                        AlertType.TRACKER_ANNOUNCE.swig(),
                        AlertType.TRACKER_REPLY.swig(),
                        AlertType.TRACKER_ERROR.swig(),
                        AlertType.PEER_CONNECT.swig(),
                        AlertType.PEER_DISCONNECTED.swig(),
                        AlertType.DHT_BOOTSTRAP.swig(),
                        AlertType.DHT_ERROR.swig(),
                        AlertType.DHT_GET_PEERS_REPLY.swig(),
                        AlertType.UDP_ERROR.swig(),
                        AlertType.LISTEN_FAILED.swig(),
                        AlertType.LISTEN_SUCCEEDED.swig(),
                        AlertType.METADATA_RECEIVED.swig(),
                        AlertType.METADATA_FAILED.swig(),
                        AlertType.PEER_ERROR.swig(),
                        AlertType.ALERTS_DROPPED.swig()
                    )

                    override fun alert(alert: Alert<*>) {
                        // Keep the callback cheap; details are formatted on the worker thread.
                        diagnosticEvents.add("${alert.type()}: ${alert.message()}")
                    }
                }
                diagnosticListener = listener
                manager.addListener(listener)

                val metadata = try {
                    manager.fetchMagnet(
                        candidate.magnetUri,
                        metadataTimeoutSeconds,
                        metadataDirectory()
                    )
                } finally {
                    diagnosticListener?.let { manager.removeListener(it) }
                    diagnosticListener = null
                } ?: throw IllegalStateException(buildString {
                    append("No se pudo obtener metadata tras ${metadataTimeoutSeconds}s.")
                    append(" Estado de sesión: ")
                    append("DHT=").append(manager.isDhtRunning())
                    append(", escucha=").append(manager.listenInterfaces())
                    append(", puerto=").append(manager.listenPort())
                    append(", endpoints=").append(manager.listenEndpoints())
                    append(", alertasActivas=").append(manager.isAlertsLoopAlive())
                    append(".")
                    val events = diagnosticEvents.toList().distinct().takeLast(12)
                    if (events.isEmpty()) {
                        append(" No se recibieron alertas P2P.")
                    } else {
                        append("\\nDiagnóstico P2P:\\n")
                        append(events.joinToString("\\n"))
                    }
                })

                val info = TorrentInfo(metadata)
                val storage = info.files()
                val files = (0 until storage.numFiles())
                    .filterNot(storage::padFileAt)
                    .map { index ->
                        TorrentFile(
                            index = index,
                            path = storage.filePath(index),
                            sizeBytes = storage.fileSize(index)
                        )
                    }

                synchronized(lock) {
                    activeInfo?.close()
                    activeInfo = info
                }
                callback(Result.MetadataReady(files))
            } catch (error: Throwable) {
                callback(Result.Failed(error.message ?: "No se pudo leer la metadata del torrent.", error))
            } finally {
                val listener = diagnosticListener
                val manager = diagnosticManager
                if (listener != null && manager != null) {
                    runCatching { manager.removeListener(listener) }
                }
            }
        }
    }

    /**
     * Starts downloading exactly one file after the user has selected it.
     * Other files are assigned IGNORE priority.
     */
    fun startSelectedFile(
        candidate: TorrentPlaybackCandidate,
        fileIndex: Int,
        callback: (Result) -> Unit
    ) {
        executor.execute {
            try {
                ensureOpen()
                val info = synchronized(lock) { activeInfo }
                    ?: throw IllegalStateException("Primero debes consultar la metadata del torrent.")
                val files = info.files()
                require(fileIndex in 0 until files.numFiles()) {
                    "El archivo seleccionado ya no existe en la metadata."
                }
                require(!files.padFileAt(fileIndex)) {
                    "No se puede seleccionar un archivo de relleno."
                }

                val priorities = Priority.array(Priority.IGNORE, files.numFiles())
                priorities[fileIndex] = Priority.NORMAL

                val downloadDirectory = downloadDirectory(candidate.infoHashHex)
                if (!downloadDirectory.exists() && !downloadDirectory.mkdirs()) {
                    throw IllegalStateException("No se pudo crear el directorio temporal de descarga.")
                }
                val selectedSize = files.fileSize(fileIndex)
                require(selectedSize in 1..maxSelectedFileBytes) {
                    "El archivo supera el límite local permitido de 4 GB."
                }
                require(downloadDirectory.usableSpace - reserveFreeBytes >= selectedSize) {
                    "No hay espacio libre suficiente. Se reservan 512 MB para el sistema."
                }

                val manager = ensureSession()
                manager.download(info, downloadDirectory, null, priorities, null, torrent_flags_t())

                // SessionManager adds torrents asynchronously. Wait off the UI thread
                // until the handle is available before exposing the HTTP readiness gate.
                val deadline = System.currentTimeMillis() + 20_000
                var handle: TorrentHandle? = null
                while (handle == null && System.currentTimeMillis() < deadline) {
                    handle = manager.find(info)
                    if (handle == null) Thread.sleep(150)
                }
                requireNotNull(handle) {
                    "libtorrent no confirmó la sesión del torrent dentro del tiempo permitido."
                }

                val expectedPath = File(files.filePath(fileIndex, downloadDirectory.absolutePath))
                    .canonicalFile
                val canonicalRoot = downloadDirectory.canonicalFile
                require(expectedPath.path.startsWith(canonicalRoot.path + File.separator)) {
                    "La ruta del archivo torrent sale del directorio de descarga permitido."
                }

                val selected = TorrentFile(
                    index = fileIndex,
                    path = files.filePath(fileIndex),
                    sizeBytes = selectedSize
                )
                synchronized(lock) {
                    activeFile = expectedPath
                    activeHandle = handle
                    activeFileIndex = fileIndex
                }
                callback(Result.DownloadStarted(selected, expectedPath))
            } catch (error: Throwable) {
                callback(Result.Failed(error.message ?: "No se pudo iniciar la descarga seleccionada.", error))
            }
        }
    }

    fun currentFile(): File? = synchronized(lock) { activeFile }

    /**
     * Creates the byte-readiness gate for the currently selected file.
     * A byte window is served only after every overlapping torrent piece has
     * been verified by libtorrent. This prevents reading preallocated zeroes.
     */
    fun createReadinessGate(fileIndex: Int): LocalTorrentHttpServer.ReadinessGate {
        val snapshot = synchronized(lock) {
            Triple(activeInfo, activeHandle, activeFileIndex)
        }
        val info = snapshot.first ?: error("No hay metadata torrent activa.")
        val handle = snapshot.second ?: error("No hay una sesión torrent activa.")
        require(snapshot.third == fileIndex) { "El índice no coincide con el archivo seleccionado." }

        val storage = info.files()
        val fileOffset = storage.fileOffset(fileIndex)
        val fileSize = storage.fileSize(fileIndex)
        val pieceLength = storage.pieceLength()
        require(pieceLength > 0 && fileSize > 0) { "La geometría de piezas del torrent no es válida." }

        return LocalTorrentHttpServer.ReadinessGate { _, offset, length, timeoutMs ->
            if (offset < 0 || length <= 0 || offset + length > fileSize) {
                false
            } else {
                val firstPiece = ((fileOffset + offset) / pieceLength).toInt()
                val lastPiece = ((fileOffset + offset + length - 1) / pieceLength).toInt()
                val requestedPieces = firstPiece..lastPiece
                requestedPieces.forEach { piece ->
                    if (!handle.havePiece(piece)) {
                        // Ask libtorrent to prioritize bytes currently requested by Media3.
                        handle.setPieceDeadline(piece, 1_500)
                    }
                }
                val deadline = System.currentTimeMillis() + timeoutMs
                var ready = false
                while (!closed.get() && System.currentTimeMillis() < deadline) {
                    ready = requestedPieces.all { piece -> handle.havePiece(piece) }
                    if (ready) break
                    try {
                        Thread.sleep(100)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return@ReadinessGate false
                    }
                }
                if (ready) requestedPieces.forEach(handle::resetPieceDeadline)
                ready
            }
        }
    }

    private fun ensureSession(): SessionManager = synchronized(lock) {
        session?.takeIf { it.isRunning() }?.let { return@synchronized it }

        val params = SessionParams()
        params.getSettings().apply {
            connectionsLimit(12)
            maxPeerlistSize(48)
            activeDownloads(1)
            activeSeeds(0)
            alertQueueSize(1_000)
            setMaxMetadataSize(2 * 1024 * 1024)
            // Android TV boxes may expose broken/unsupported IPv6 route enumeration.
            // Bind an explicit IPv4 listener and leave the OS free to choose the port.
            listenInterfaces("0.0.0.0:0")
            uploadRateLimit(128 * 1024)
        }

        SessionManager().also {
            it.start(params)
            session = it
        }
    }

    private fun metadataDirectory(): File =
        File(rootDirectory, "metadata").apply { mkdirs() }

    private fun downloadDirectory(infoHash: String): File =
        File(File(rootDirectory, "downloads"), infoHash).apply { mkdirs() }

    private fun ensureOpen() {
        check(!closed.get()) { "El motor torrent ya fue cerrado." }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        executor.execute {
            val manager: SessionManager?
            val info: TorrentInfo?
            synchronized(lock) {
                manager = session
                session = null
                info = activeInfo
                activeInfo = null
                activeFile = null
                activeHandle = null
                activeFileIndex = null
            }
            try {
                manager?.stop()
            } finally {
                info?.close()
                executor.shutdown()
            }
        }
    }
}
