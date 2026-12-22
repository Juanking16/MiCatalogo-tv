package com.juanking16.micatalogotv.aiostreams

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Resolves a movie title to its IMDb ID using Cinemeta's public Stremio catalog.
 * The result is then passed to AIOStreams; this class does not fetch video streams.
 */
class AioStreamsMetadataResolver(
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 12_000
) {
    fun findMovieImdbId(title: String): String {
        require(title.isNotBlank()) { "Escribe el título de la película." }
        val encoded = URLEncoder.encode(title.trim(), "UTF-8")
        val url = URL("https://v3-cinemeta.strem.io/catalog/movie/top/search=$encoded.json")
        val http = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = http.responseCode
            if (status !in 200..299) {
                throw IOException("El buscador de películas respondió HTTP $status.")
            }
            val body = http.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val metas = JSONObject(body).optJSONArray("metas")
                ?: throw IOException("El buscador no devolvió resultados.")
            if (metas.length() == 0) {
                throw IOException("No se encontró la película. Prueba con su IMDb ID (tt…).")
            }
            val normalized = title.trim().lowercase()
            var bestId: String? = null
            for (i in 0 until metas.length()) {
                val item = metas.optJSONObject(i) ?: continue
                val id = item.optString("imdb_id", item.optString("id", ""))
                if (id.matches(Regex("(?i)^tt[0-9]{7,10}$"))) {
                    val candidateTitle = item.optString("name", "").trim().lowercase()
                    if (bestId == null) bestId = id
                    if (candidateTitle == normalized) return id
                }
            }
            return bestId ?: throw IOException(
                "No se pudo obtener un IMDb ID. Introduce el identificador tt… manualmente."
            )
        } finally {
            http.disconnect()
        }
    }
}
