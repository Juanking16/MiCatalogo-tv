package com.juanking16.micatalogotv.aiostreams

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Validates a torrent result without starting network activity.
 *
 * A candidate is inert data: creating it must never add a torrent, contact a
 * tracker, or download metadata. The playback layer must require an explicit
 * user action before creating a native libtorrent session.
 */
data class TorrentPlaybackCandidate(
    val infoHashHex: String,
    val magnetUri: String,
    val fileIndex: Int?,
    val displayName: String?,
    val sizeBytes: Long?,
    val seeders: Int?
)

sealed interface TorrentCandidateResult {
    data class Ready(val candidate: TorrentPlaybackCandidate) : TorrentCandidateResult
    data class Rejected(val reason: String) : TorrentCandidateResult
}

object TorrentCandidateFactory {
    private val hexHash = Regex("^[0-9a-fA-F]{40}$")
    private val base32Hash = Regex("^[A-Z2-7]{32}$")

    fun fromStream(stream: AioStreamsStream): TorrentCandidateResult {
        if (stream.externalUrl != null || !stream.ytId.isNullOrBlank() ||
            !stream.nzbUrl.isNullOrBlank()
        ) {
            return TorrentCandidateResult.Rejected("El resultado no es un torrent.")
        }

        val magnet = stream.url?.takeIf { it.startsWith("magnet:?", ignoreCase = true) }
        val type = stream.type.trim().lowercase(Locale.ROOT)
        if (magnet == null && type !in setOf("p2p", "torrent")) {
            return TorrentCandidateResult.Rejected("El proveedor no identificó este resultado como torrent.")
        }
        val magnetHash = magnet?.let(::extractInfoHash)
        val suppliedHash = stream.infoHash?.let(::normalizeInfoHash)

        if (magnet != null && magnetHash == null) {
            return TorrentCandidateResult.Rejected("El magnet no contiene un info-hash BitTorrent válido.")
        }
        if (suppliedHash != null && magnetHash != null && suppliedHash != magnetHash) {
            return TorrentCandidateResult.Rejected("El info-hash no coincide con el magnet.")
        }

        val hash = suppliedHash ?: magnetHash
            ?: return TorrentCandidateResult.Rejected("El resultado no contiene un info-hash válido.")

        if (stream.fileIdx != null && stream.fileIdx < 0) {
            return TorrentCandidateResult.Rejected("El índice de archivo no es válido.")
        }

        // Some addons return the info-hash and tracker sources separately.
        // Preserve those trackers in the magnet; a bare btih magnet can stall
        // on devices/networks where DHT discovery is slow or unavailable.
        val trackerUrls = stream.sources.orEmpty()
            .mapNotNull { source ->
                val tracker = source.trim().takeIf { it.startsWith("tracker:", ignoreCase = true) }
                    ?.substringAfter(':')
                    ?.takeIf { it.startsWith("udp://", ignoreCase = true) ||
                        it.startsWith("http://", ignoreCase = true) ||
                        it.startsWith("https://", ignoreCase = true) }
                tracker
            }
            .distinct()
        val baseMagnet = magnet ?: "magnet:?xt=urn:btih:$hash"
        val existingTrackers = baseMagnet.substringAfter('?', "")
            .split('&')
            .filter { it.startsWith("tr=", ignoreCase = true) }
            .mapNotNull { runCatching { decode(it.substringAfter('=')) }.getOrNull() }
            .toSet()
        val missingTrackers = trackerUrls.filterNot(existingTrackers::contains)
        val safeMagnet = baseMagnet + missingTrackers.joinToString(separator = "") { tracker ->
            "&tr=" + URLEncoder.encode(tracker, StandardCharsets.UTF_8.name())
        }
        return TorrentCandidateResult.Ready(
            TorrentPlaybackCandidate(
                infoHashHex = hash,
                magnetUri = safeMagnet,
                fileIndex = stream.fileIdx,
                displayName = stream.filename ?: stream.name,
                sizeBytes = stream.size?.takeIf { it > 0 },
                seeders = stream.seeders?.takeIf { it >= 0 }
            )
        )
    }

    private fun extractInfoHash(magnet: String): String? {
        val query = magnet.substringAfter('?', missingDelimiterValue = "")
        if (query.isBlank()) return null
        val hashes = query.split('&').mapNotNull { part ->
            val keyValue = part.split('=', limit = 2)
            if (keyValue.size != 2 || !keyValue[0].equals("xt", ignoreCase = true)) return@mapNotNull null
            val value = decode(keyValue[1])
            if (!value.startsWith("urn:btih:", ignoreCase = true)) return@mapNotNull null
            normalizeInfoHash(value.substringAfter("urn:btih:", ""))
        }
        return hashes.distinct().singleOrNull()
    }

    private fun normalizeInfoHash(value: String): String? {
        val normalized = value.trim()
        if (hexHash.matches(normalized)) return normalized.lowercase(Locale.ROOT)
        if (!base32Hash.matches(normalized.uppercase(Locale.ROOT))) return null
        return base32ToHex(normalized.uppercase(Locale.ROOT))
    }

    private fun base32ToHex(value: String): String? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val output = StringBuilder(40)
        var buffer = 0
        var bits = 0
        for (character in value) {
            val digit = alphabet.indexOf(character)
            if (digit < 0) return null
            buffer = (buffer shl 5) or digit
            bits += 5
            if (bits >= 8) {
                bits -= 8
                output.append("%02x".format((buffer shr bits) and 0xff))
            }
        }
        return output.toString().takeIf { it.length == 40 }
    }

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    } catch (_: IllegalArgumentException) {
        ""
    }
}
