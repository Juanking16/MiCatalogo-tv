package com.juanking16.micatalogotv.aiostreams

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentPlaybackCandidateTest {
    private fun stream(
        url: String? = null,
        infoHash: String? = null,
        fileIdx: Int? = 0,
        type: String = "p2p",
        sources: List<String>? = null
    ) = AioStreamsStream(
        name = "Test video",
        description = null,
        url = url,
        externalUrl = null,
        infoHash = infoHash,
        fileIdx = fileIdx,
        sources = sources,
        seeders = 12,
        filename = "video.mp4",
        size = 1000L,
        type = type,
        addon = null,
        indexer = null,
        service = null,
        cached = null,
        bitrate = null,
        duration = null,
        ytId = null,
        nzbUrl = null,
        message = null,
        proxied = false,
        notWebReady = null,
        requestHeaders = emptyMap(),
        responseHeaders = emptyMap(),
        raw = JSONObject()
    )

    @Test
    fun acceptsHexInfoHashAndBuildsMagnetWithoutStartingSession() {
        val result = TorrentCandidateFactory.fromStream(
            stream(infoHash = "0123456789012345678901234567890123456789")
        )
        assertTrue(result is TorrentCandidateResult.Ready)
        val candidate = (result as TorrentCandidateResult.Ready).candidate
        assertEquals("0123456789012345678901234567890123456789", candidate.infoHashHex)
        assertEquals(
            "magnet:?xt=urn:btih:0123456789012345678901234567890123456789",
            candidate.magnetUri
        )
    }

    @Test
    fun appendsTrackerSourcesWhenAddonReturnsOnlyInfoHash() {
        val result = TorrentCandidateFactory.fromStream(
            stream(
                infoHash = "0123456789012345678901234567890123456789",
                sources = listOf(
                    "tracker:udp://tracker.example:1337/announce",
                    "dht:"
                )
            )
        )
        assertTrue(result is TorrentCandidateResult.Ready)
        val magnet = (result as TorrentCandidateResult.Ready).candidate.magnetUri
        assertTrue(magnet.contains("tr=udp%3A%2F%2Ftracker.example%3A1337%2Fannounce"))
        assertTrue(!magnet.contains("dht:"))
    }

    @Test
    fun extractsHashFromMagnet() {
        val result = TorrentCandidateFactory.fromStream(
            stream(url = "magnet:?xt=urn:btih:0123456789012345678901234567890123456789&dn=sample")
        )
        assertTrue(result is TorrentCandidateResult.Ready)
        assertEquals(
            "0123456789012345678901234567890123456789",
            (result as TorrentCandidateResult.Ready).candidate.infoHashHex
        )
    }

    @Test
    fun rejectsMismatchedHashes() {
        val result = TorrentCandidateFactory.fromStream(
            stream(
                url = "magnet:?xt=urn:btih:0123456789012345678901234567890123456789",
                infoHash = "1123456789012345678901234567890123456789"
            )
        )
        assertTrue(result is TorrentCandidateResult.Rejected)
    }

    @Test
    fun rejectsMalformedMagnetAndNegativeFileIndex() {
        assertTrue(
            TorrentCandidateFactory.fromStream(stream(url = "magnet:?dn=missing-hash"))
                is TorrentCandidateResult.Rejected
        )
        assertTrue(
            TorrentCandidateFactory.fromStream(
                stream(infoHash = "0123456789012345678901234567890123456789", fileIdx = -1)
            ) is TorrentCandidateResult.Rejected
        )
    }

    @Test
    fun rejectsNonTorrentResultWithoutHash() {
        val result = TorrentCandidateFactory.fromStream(
            stream(type = "http", url = "https://example.invalid/video.mp4")
        )
        assertTrue(result is TorrentCandidateResult.Rejected)
    }
}
