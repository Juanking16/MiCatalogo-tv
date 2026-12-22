package com.juanking16.micatalogotv.aiostreams

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * Builds a Media3 player for a stream already classified as a direct HTTP source.
 * Request headers from AIOStreams are applied to this player's HTTP data source.
 * Response headers are intentionally not sent as request headers.
 */
@UnstableApi
object AioStreamsMedia3Adapter {

    fun createPlayer(
        context: Context,
        candidate: RankedAioStream
    ): ExoPlayer {
        require(candidate.route == StreamPlaybackRoute.MEDIA3_DIRECT) {
            "Este resultado no está clasificado como reproducción directa de Media3."
        }

        val streamUrl = candidate.stream.url
            ?: throw IllegalArgumentException("El resultado no contiene una URL directa.")

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(false)
            .setDefaultRequestProperties(candidate.stream.requestHeaders)

        val dataSourceFactory = DefaultDataSource.Factory(
            context.applicationContext,
            httpFactory
        )
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        return ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
    }

    fun createMediaItem(candidate: RankedAioStream): MediaItem {
        require(candidate.route == StreamPlaybackRoute.MEDIA3_DIRECT) {
            "Este resultado no está clasificado como reproducción directa de Media3."
        }
        val streamUrl = candidate.stream.url
            ?: throw IllegalArgumentException("El resultado no contiene una URL directa.")

        val metadata = MediaMetadata.Builder()
            .setTitle(candidate.stream.name ?: candidate.stream.filename ?: "MiCatalogo")
            .build()

        return MediaItem.Builder()
            .setUri(streamUrl)
            .setMediaMetadata(metadata)
            .build()
    }

    fun prepareAndPlay(player: ExoPlayer, candidate: RankedAioStream) {
        player.setMediaItem(createMediaItem(candidate))
        player.prepare()
        player.playWhenReady = true
    }
}
