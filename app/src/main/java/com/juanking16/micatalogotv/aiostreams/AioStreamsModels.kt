package com.juanking16.micatalogotv.aiostreams

import org.json.JSONObject

/**
 * Credentials belong to an AIOStreams connection, never to a MiCatalogo account.
 * Store the password using Android Keystore-backed encryption before persisting it.
 */
data class AioStreamsConnection(
    val instanceUrl: String,
    val uuid: String,
    val password: String
)

data class AioStreamsSearchResponse(
    val success: Boolean,
    val detail: String?,
    val error: AioStreamsApiError?,
    val data: AioStreamsSearchData?
)

data class AioStreamsApiError(
    val code: String?,
    val message: String?
)

data class AioStreamsSearchData(
    val results: List<AioStreamsStream>,
    val filtered: Int,
    val statistics: List<AioStreamsNotice>,
    val errors: List<AioStreamsNotice>
)

data class AioStreamsNotice(
    val title: String,
    val description: String
)

/** Typed fields used by MiCatalogo's selector; raw JSON preserves future fields. */
data class AioStreamsStream(
    val name: String?,
    val description: String?,
    val url: String?,
    val externalUrl: String?,
    val infoHash: String?,
    val fileIdx: Int?,
    val sources: List<String>?,
    val seeders: Int?,
    val filename: String?,
    val size: Long?,
    val type: String,
    val addon: String?,
    val indexer: String?,
    val service: String?,
    val cached: Boolean?,
    val bitrate: Long?,
    val duration: Long?,
    val ytId: String?,
    val nzbUrl: String?,
    val message: String?,
    val proxied: Boolean,
    val notWebReady: Boolean?,
    val requestHeaders: Map<String, String>,
    val responseHeaders: Map<String, String>,
    val raw: JSONObject
)
