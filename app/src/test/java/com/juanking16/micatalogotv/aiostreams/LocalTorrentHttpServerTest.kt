package com.juanking16.micatalogotv.aiostreams

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class LocalTorrentHttpServerTest {
    @Test
    fun servesOnlyLoopbackAndSupportsSingleByteRange() {
        val payload = "0123456789".toByteArray()
        val file = File.createTempFile("torrent-http-test", ".mp4")
        file.writeBytes(payload)
        val server = LocalTorrentHttpServer(
            file = file,
            contentLength = payload.size.toLong(),
            readinessGate = LocalTorrentHttpServer.ReadinessGate { _, _, _, _ -> true }
        )
        try {
            val started = server.start()
            assertTrue(started.url.startsWith("http://127.0.0.1:"))
            val connection = URL(started.url).openConnection() as HttpURLConnection
            connection.setRequestProperty("Range", "bytes=2-5")
            connection.connectTimeout = 2_000
            connection.readTimeout = 2_000
            try {
                assertEquals(206, connection.responseCode)
                assertEquals("bytes 2-5/10", connection.getHeaderField("Content-Range"))
                assertArrayEquals("2345".toByteArray(), connection.inputStream.use { it.readBytes() })
            } finally {
                connection.disconnect()
            }
        } finally {
            server.close()
            file.delete()
        }
    }

    @Test
    fun rejectsUnknownTokenPath() {
        val file = File.createTempFile("torrent-http-test", ".mp4").apply { writeText("test") }
        val server = LocalTorrentHttpServer(
            file = file,
            contentLength = 4,
            readinessGate = LocalTorrentHttpServer.ReadinessGate { _, _, _, _ -> true }
        )
        try {
            val url = URL(server.start().url.substringBeforeLast('/') + "/wrong")
            val connection = url.openConnection() as HttpURLConnection
            try {
                assertEquals(404, connection.responseCode)
            } finally {
                connection.disconnect()
            }
        } finally {
            server.close()
            file.delete()
        }
    }
}
