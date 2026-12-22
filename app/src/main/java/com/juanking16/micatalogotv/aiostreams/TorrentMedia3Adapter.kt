package com.juanking16.micatalogotv.aiostreams

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer

/** Media3 adapter for the loopback HTTP endpoint exposed by LocalTorrentHttpServer. */
@UnstableApi
object TorrentMedia3Adapter {
    fun createPlayer(context: Context): ExoPlayer =
        ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    DefaultHttpDataSource.Factory()
                        .setAllowCrossProtocolRedirects(false)
                        .setConnectTimeoutMs(8_000)
                        .setReadTimeoutMs(25_000)
                )
            )
            .build()

    fun createMediaItem(server: LocalTorrentHttpServer.Started, title: String): MediaItem {
        require(server.url.startsWith("http://127.0.0.1:")) {
            "El servidor torrent debe estar limitado a loopback."
        }
        return MediaItem.Builder()
            .setUri(server.url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            .build()
    }

    fun prepareAndPlay(
        player: ExoPlayer,
        server: LocalTorrentHttpServer.Started,
        title: String
    ) {
        player.setMediaItem(createMediaItem(server, title))
        player.prepare()
        player.playWhenReady = true
    }
}
