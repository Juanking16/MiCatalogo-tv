package com.juanking16.micatalogotv.aiostreams

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loopback-only HTTP bridge for one selected torrent file.
 *
 * The readiness gate is deliberately mandatory: libtorrent must confirm that
 * the requested byte window is complete before this server reads it. Serving
 * preallocated sparse-file bytes without that guarantee would corrupt playback.
 */
class LocalTorrentHttpServer(
    private val file: File,
    private val contentLength: Long,
    private val readinessGate: ReadinessGate,
    private val pieceWaitTimeoutMs: Long = 20_000,
    private val ioExecutor: ExecutorService = Executors.newFixedThreadPool(2)
) : AutoCloseable {

    fun interface ReadinessGate {
        /** Return true only when every byte in [offset, offset + length) is downloaded and readable. */
        fun awaitReadable(file: File, offset: Long, length: Int, timeoutMs: Long): Boolean
    }

    data class Started(val url: String, val port: Int)

    private val closed = AtomicBoolean(false)
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val token = UUID.randomUUID().toString().replace("-", "")
    private val clientSockets = java.util.Collections.synchronizedSet(mutableSetOf<Socket>())
    private val acceptThread = Thread({ acceptLoop() }, "torrent-http-accept").apply {
        isDaemon = true
        name = "MiCatalogo-TorrentHTTP"
        start()
    }

    init {
        require(file.isFile) { "El archivo torrent seleccionado todavía no existe." }
        require(contentLength > 0L) { "El archivo torrent está vacío." }
    }

    fun start(): Started {
        check(!closed.get()) { "El servidor HTTP local ya fue cerrado." }
        return Started("http://127.0.0.1:${server.localPort}/$token/video", server.localPort)
    }

    private fun acceptLoop() {
        while (!closed.get()) {
            try {
                val socket = server.accept()
                socket.soTimeout = 5_000
                clientSockets.add(socket)
                ioExecutor.execute {
                    try { handle(socket) } finally {
                        clientSockets.remove(socket)
                        runCatching { socket.close() }
                    }
                }
            } catch (_: SocketTimeoutException) {
                // Accept timeout is not expected, but is harmless.
            } catch (_: java.net.SocketException) {
                if (!closed.get()) close()
            } catch (_: Throwable) {
                // Keep the accept loop alive; a single malformed client must not stop playback.
            }
        }
    }

    private fun handle(socket: Socket) {
        val input = BufferedInputStream(socket.getInputStream())
        val output = BufferedOutputStream(socket.getOutputStream())
        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 2) {
            respond(output, 400, "Bad Request")
            return
        }
        val method = parts[0]
        val path = parts[1]
        if (path != "/$token/video") {
            respond(output, 404, "Not Found")
            return
        }
        if (method != "GET" && method != "HEAD") {
            respond(output, 405, "Method Not Allowed", "Allow: GET, HEAD\r\n")
            return
        }

        val headers = linkedMapOf<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val split = line.indexOf(':')
            if (split > 0) headers[line.substring(0, split).trim().lowercase()] =
                line.substring(split + 1).trim()
        }

        val range = try {
            parseRange(headers["range"], contentLength)
        } catch (_: IllegalArgumentException) {
            output.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$contentLength\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
            output.flush()
            return
        }
        val mime = mimeType(file.name)
        val status = if (range.partial) "206 Partial Content" else "200 OK"
        output.write(
            ("HTTP/1.1 $status\r\n" +
                "Content-Type: $mime\r\n" +
                "Accept-Ranges: bytes\r\n" +
                "Content-Length: ${range.length}\r\n" +
                (if (range.partial) "Content-Range: bytes ${range.start}-${range.end}/$contentLength\r\n" else "") +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n")
                .toByteArray(StandardCharsets.US_ASCII)
        )
        output.flush()
        if (method == "HEAD") return

        RandomAccessFile(file, "r").use { source ->
            var position = range.start
            var remaining = range.length
            val buffer = ByteArray(32 * 1024)
            while (remaining > 0 && !closed.get()) {
                val count = minOf(buffer.size.toLong(), remaining).toInt()
                if (!readinessGate.awaitReadable(file, position, count, pieceWaitTimeoutMs)) {
                    // A response cannot be restarted after headers; close it so Media3 can retry.
                    return
                }
                source.seek(position)
                val read = source.read(buffer, 0, count)
                if (read <= 0) return
                output.write(buffer, 0, read)
                output.flush()
                position += read
                remaining -= read
            }
        }
    }

    private data class ByteRange(val start: Long, val end: Long, val length: Long, val partial: Boolean)

    private fun parseRange(header: String?, total: Long): ByteRange {
        if (header.isNullOrBlank()) return ByteRange(0, total - 1, total, false)
        require(header.startsWith("bytes=", ignoreCase = true)) { "Unsupported range unit" }
        val value = header.substringAfter('=').trim()
        require(!value.contains(',')) { "Multiple ranges are not supported" }
        val dash = value.indexOf('-')
        require(dash >= 0) { "Malformed byte range" }
        val left = value.substring(0, dash).trim()
        val right = value.substring(dash + 1).trim()
        val start: Long
        val end: Long
        if (left.isEmpty()) {
            val suffix = right.toLongOrNull() ?: throw IllegalArgumentException("Invalid suffix range")
            require(suffix > 0)
            start = (total - suffix).coerceAtLeast(0)
            end = total - 1
        } else {
            start = left.toLongOrNull() ?: throw IllegalArgumentException("Invalid range start")
            val requestedEnd = if (right.isEmpty()) total - 1 else
                (right.toLongOrNull() ?: throw IllegalArgumentException("Invalid range end"))
            require(start in 0 until total && requestedEnd >= start)
            end = minOf(requestedEnd, total - 1)
        }
        require(end < total)
        return ByteRange(start, end, end - start + 1, true)
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = java.io.ByteArrayOutputStream()
        while (bytes.size() < 8 * 1024) {
            val value = input.read()
            if (value < 0) return if (bytes.size() == 0) null else bytes.toString("US-ASCII")
            if (value == 10) break
            if (value != 13) bytes.write(value)
        }
        return bytes.toString("US-ASCII")
    }

    private fun respond(output: BufferedOutputStream, status: Int, text: String, extra: String = "") {
        val body = text.toByteArray(StandardCharsets.UTF_8)
        output.write(("HTTP/1.1 $status $text\r\n${extra}Content-Type: text/plain; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray(StandardCharsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private fun mimeType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mkv" -> "video/x-matroska"
        "mp4", "m4v" -> "video/mp4"
        "avi" -> "video/x-msvideo"
        "mov" -> "video/quicktime"
        "webm" -> "video/webm"
        "ts", "m2ts" -> "video/mp2t"
        else -> "application/octet-stream"
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { server.close() }
        synchronized(clientSockets) { clientSockets.toList().forEach { runCatching { it.close() } } }
        ioExecutor.shutdownNow()
    }
}
