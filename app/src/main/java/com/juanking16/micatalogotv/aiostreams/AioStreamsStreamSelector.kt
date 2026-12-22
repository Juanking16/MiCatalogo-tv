package com.juanking16.micatalogotv.aiostreams

import java.util.Locale

enum class StreamPlaybackRoute {
    MEDIA3_DIRECT,
    EXTERNAL_HANDLER,
    TORRENT_PENDING,
    YOUTUBE_PENDING,
    USENET_PENDING,
    UNSUPPORTED
}

data class RankedAioStream(
    val stream: AioStreamsStream,
    val route: StreamPlaybackRoute,
    val score: Int,
    val reason: String
)

/**
 * Conservative first-pass classifier.
 *
 * It never treats an arbitrary URL as playable. Direct Media3 candidates must
 * be identified as HTTP/debrid/live streams and must not be marked notWebReady.
 * Torrent, YouTube, Usenet and external results remain separate routes; torrent
 * playback is handled by the local engine after explicit user selection.
 */
class AioStreamsStreamSelector {

    fun rank(streams: List<AioStreamsStream>): List<RankedAioStream> =
        streams.map { stream -> classify(stream) }
            .sortedWith(
                compareByDescending<RankedAioStream> { routePriority(it.route) }
                    .thenByDescending { it.score }
            )

    fun classify(stream: AioStreamsStream): RankedAioStream {
        val route = resolveRoute(stream)
        val score = score(stream)
        val reason = when (route) {
            StreamPlaybackRoute.MEDIA3_DIRECT ->
                "URL HTTP compatible para intentar con Media3; la compatibilidad real se valida al abrirla."
            StreamPlaybackRoute.EXTERNAL_HANDLER ->
                "El proveedor entrega un enlace externo; requiere un adaptador específico."
            StreamPlaybackRoute.TORRENT_PENDING ->
                "Resultado torrent; se procesa mediante el motor P2P local cuando el usuario lo selecciona."
            StreamPlaybackRoute.YOUTUBE_PENDING ->
                "Resultado YouTube; necesita un adaptador específico."
            StreamPlaybackRoute.USENET_PENDING ->
                "Resultado Usenet; necesita un servicio o adaptador compatible."
            StreamPlaybackRoute.UNSUPPORTED ->
                "El resultado no contiene una ruta de reproducción implementada."
        }
        return RankedAioStream(stream, route, score, reason)
    }

    private fun resolveRoute(stream: AioStreamsStream): StreamPlaybackRoute {
        val type = stream.type.trim().lowercase(Locale.ROOT)

        if (!stream.externalUrl.isNullOrBlank()) {
            return StreamPlaybackRoute.EXTERNAL_HANDLER
        }
        if (!stream.ytId.isNullOrBlank() || type == "youtube") {
            return StreamPlaybackRoute.YOUTUBE_PENDING
        }
        if (!stream.nzbUrl.isNullOrBlank() || type == "usenet") {
            return StreamPlaybackRoute.USENET_PENDING
        }
        if (!stream.infoHash.isNullOrBlank() || type in setOf("p2p", "torrent") ||
            stream.url?.startsWith("magnet:?", ignoreCase = true) == true
        ) {
            return StreamPlaybackRoute.TORRENT_PENDING
        }

        val directType = type in setOf("http", "debrid", "live")
        val validHttpUrl = stream.url?.let {
            it.startsWith("https://", ignoreCase = true) ||
                it.startsWith("http://", ignoreCase = true)
        } == true

        if (directType && validHttpUrl && stream.notWebReady != true) {
            return StreamPlaybackRoute.MEDIA3_DIRECT
        }
        return StreamPlaybackRoute.UNSUPPORTED
    }

    private fun score(stream: AioStreamsStream): Int {
        val text = listOfNotNull(stream.name, stream.description, stream.filename)
            .joinToString(" ")
            .lowercase(Locale.ROOT)

        var score = 0
        when {
            Regex("(?<![0-9])720p(?![0-9])").containsMatchIn(text) -> score += 60
            Regex("(?<![0-9])1080p(?![0-9])").containsMatchIn(text) -> score += 35
            Regex("2160p|4k").containsMatchIn(text) -> score -= 25
            Regex("480p").containsMatchIn(text) -> score -= 10
        }

        if (Regex("h[ ._-]?264|avc|x264").containsMatchIn(text)) score += 20
        if (Regex("h[ ._-]?265|hevc|x265").containsMatchIn(text)) score -= 5
        if (Regex("latino|latam|español|spanish|castellano").containsMatchIn(text)) score += 18
        if (stream.cached == true) score += 12
        if (stream.cached == false) score -= 8

        return score
    }

    private fun routePriority(route: StreamPlaybackRoute): Int = when (route) {
        StreamPlaybackRoute.MEDIA3_DIRECT -> 5
        StreamPlaybackRoute.EXTERNAL_HANDLER -> 4
        StreamPlaybackRoute.TORRENT_PENDING -> 3
        StreamPlaybackRoute.YOUTUBE_PENDING -> 2
        StreamPlaybackRoute.USENET_PENDING -> 1
        StreamPlaybackRoute.UNSUPPORTED -> 0
    }
}
