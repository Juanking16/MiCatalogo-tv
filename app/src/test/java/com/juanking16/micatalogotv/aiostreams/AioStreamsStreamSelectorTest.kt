package com.juanking16.micatalogotv.aiostreams

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class AioStreamsStreamSelectorTest {
    private val selector = AioStreamsStreamSelector()

    private fun stream(
        type: String,
        url: String? = null,
        externalUrl: String? = null,
        infoHash: String? = null,
        ytId: String? = null,
        nzbUrl: String? = null,
        notWebReady: Boolean? = null,
        name: String? = null,
        cached: Boolean? = null
    ) = AioStreamsStream(
        name = name,
        description = null,
        url = url,
        externalUrl = externalUrl,
        infoHash = infoHash,
        fileIdx = null,
        sources = null,
        seeders = null,
        filename = null,
        size = null,
        type = type,
        addon = null,
        indexer = null,
        service = null,
        cached = cached,
        bitrate = null,
        duration = null,
        ytId = ytId,
        nzbUrl = nzbUrl,
        message = null,
        proxied = false,
        notWebReady = notWebReady,
        requestHeaders = emptyMap(),
        responseHeaders = emptyMap(),
        raw = JSONObject()
    )

    @Test
    fun directHttpUrlIsRoutedToMedia3() {
        val result = selector.classify(stream(type = "http", url = "https://media.example/video.m3u8"))
        assertEquals(StreamPlaybackRoute.MEDIA3_DIRECT, result.route)
    }

    @Test
    fun notWebReadyStreamIsNotSentToMedia3() {
        val result = selector.classify(
            stream(type = "http", url = "https://media.example/video.m3u8", notWebReady = true)
        )
        assertEquals(StreamPlaybackRoute.UNSUPPORTED, result.route)
    }

    @Test
    fun torrentIsKeptAsPendingRoute() {
        val result = selector.classify(stream(type = "p2p", infoHash = "abc123"))
        assertEquals(StreamPlaybackRoute.TORRENT_PENDING, result.route)
    }

    @Test
    fun externalUrlIsNotTreatedAsDirectMedia() {
        val result = selector.classify(
            stream(type = "external", externalUrl = "https://provider.example/watch")
        )
        assertEquals(StreamPlaybackRoute.EXTERNAL_HANDLER, result.route)
    }

    @Test
    fun preferred720pSpanishH264CachedResultRanksHigher() {
        val preferred = stream(
            type = "http",
            url = "https://media.example/a",
            name = "Película 720p H.264 Español Latino",
            cached = true
        )
        val other = stream(
            type = "http",
            url = "https://media.example/b",
            name = "Película 2160p HEVC",
            cached = false
        )

        val ranked = selector.rank(listOf(other, preferred))
        assertEquals(preferred, ranked.first().stream)
    }
}
