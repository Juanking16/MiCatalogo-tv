package com.juanking16.micatalogotv.aiostreams

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import android.util.Base64

/**
 * Minimal client for GET /api/v1/search.
 * Call from a background thread. It does not own profile storage, catalog, or playback.
 */
class AioStreamsClient(
    private val connection: AioStreamsConnection,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000
) {
    fun search(
        type: String,
        id: String,
        requiredFields: List<String> = emptyList(),
        format: Boolean = true
    ): AioStreamsSearchData {
        require(type.isNotBlank()) { "El tipo de contenido es obligatorio." }
        require(id.isNotBlank()) { "El identificador del contenido es obligatorio." }

        val baseUrl = connection.instanceUrl.trim().trimEnd('/')
        require(baseUrl.startsWith("https://", ignoreCase = true)) {
            "La instancia de AIOStreams debe usar HTTPS para proteger las credenciales."
        }
        require(connection.uuid.isNotBlank() && connection.password.isNotBlank()) {
            "Faltan las credenciales de AIOStreams."
        }

        val query = buildString {
            append("type=").append(encode(type))
            append("&id=").append(encode(id))
            append("&format=").append(format)
            requiredFields.forEach { field ->
                append("&requiredFields%5B%5D=").append(encode(field))
            }
        }

        val url = URL("$baseUrl/api/v1/search?$query")
        val credentialBytes = "${connection.uuid}:${connection.password}".toByteArray(Charsets.UTF_8)
        val authorization = "Basic " + Base64.encodeToString(credentialBytes, Base64.NO_WRAP)

        val http = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", authorization)
        }

        try {
            val status = http.responseCode
            val body = (if (status in 200..299) http.inputStream else http.errorStream)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()

            if (status !in 200..299) {
                throw IOException("AIOStreams respondió HTTP $status: ${extractApiMessage(body)}")
            }

            val root = JSONObject(body)
            val apiError = root.optJSONObject("error")?.let {
                AioStreamsApiError(
                    code = it.stringOrNull("code"),
                    message = it.stringOrNull("message")
                )
            }

            if (!root.optBoolean("success", false)) {
                throw IOException(apiError?.message ?: root.stringOrNull("detail") ?: "La búsqueda de AIOStreams falló.")
            }

            val data = root.optJSONObject("data")
                ?: throw IOException("AIOStreams devolvió una respuesta sin datos.")

            return parseSearchData(data)
        } finally {
            http.disconnect()
        }
    }

    private fun parseSearchData(data: JSONObject): AioStreamsSearchData {
        val resultsJson = data.optJSONArray("results") ?: JSONArray()
        val results = buildList {
            for (index in 0 until resultsJson.length()) {
                val item = resultsJson.optJSONObject(index) ?: continue
                add(item.toAioStreamsStream())
            }
        }

        return AioStreamsSearchData(
            results = results,
            filtered = data.optInt("filtered", 0),
            statistics = data.optJSONArray("statistics").toNotices(),
            errors = data.optJSONArray("errors").toNotices()
        )
    }

    private fun JSONObject.toAioStreamsStream() = AioStreamsStream(
        name = stringOrNull("name"),
        description = stringOrNull("description"),
        url = stringOrNull("url"),
        externalUrl = stringOrNull("externalUrl"),
        infoHash = stringOrNull("infoHash"),
        fileIdx = intOrNull("fileIdx"),
        sources = optJSONArray("sources").toStringListOrNull(),
        seeders = intOrNull("seeders"),
        filename = stringOrNull("filename"),
        size = longOrNull("size"),
        type = optString("type", ""),
        addon = stringOrNull("addon"),
        indexer = stringOrNull("indexer"),
        service = stringOrNull("service"),
        cached = booleanOrNull("cached"),
        bitrate = longOrNull("bitrate"),
        duration = longOrNull("duration"),
        ytId = stringOrNull("ytId"),
        nzbUrl = stringOrNull("nzbUrl"),
        message = stringOrNull("message"),
        proxied = optBoolean("proxied", false),
        notWebReady = booleanOrNull("notWebReady"),
        requestHeaders = optJSONObject("requestHeaders").toStringMap(),
        responseHeaders = optJSONObject("responseHeaders").toStringMap(),
        raw = this
    )

    private fun JSONArray?.toNotices(): List<AioStreamsNotice> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until length()) {
                val item = optJSONObject(index) ?: continue
                add(AioStreamsNotice(
                    title = item.optString("title", ""),
                    description = item.optString("description", "")
                ))
            }
        }
    }

    private fun JSONArray?.toStringListOrNull(): List<String>? {
        if (this == null) return null
        return buildList {
            for (index in 0 until length()) {
                val value = opt(index)
                if (value is String) add(value)
            }
        }
    }

    private fun JSONObject?.toStringMap(): Map<String, String> {
        if (this == null) return emptyMap()
        return buildMap {
            val keys = keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = opt(key)
                if (value is String) put(key, value)
            }
        }
    }

    private fun JSONObject.stringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun JSONObject.intOrNull(key: String): Int? =
        if (isNull(key) || !has(key)) null else optInt(key)

    private fun JSONObject.longOrNull(key: String): Long? =
        if (isNull(key) || !has(key)) null else optLong(key)

    private fun JSONObject.booleanOrNull(key: String): Boolean? =
        if (isNull(key) || !has(key)) null else optBoolean(key)

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun extractApiMessage(body: String): String {
        if (body.isBlank()) return "sin detalles"
        return try {
            val root = JSONObject(body)
            root.optJSONObject("error")?.optString("message")
                ?.takeIf { it.isNotBlank() }
                ?: root.optString("detail").takeIf { it.isNotBlank() }
                ?: "sin detalles"
        } catch (_: Exception) {
            body.take(240)
        }
    }
}
