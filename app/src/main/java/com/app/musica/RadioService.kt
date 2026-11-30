package com.app.musica

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class RadioStation(
    val name: String,
    val streamUrl: String,
    val favicon: String,
    val tags: String,
    val state: String
)

object RadioService {
    private val client = OkHttpClient.Builder()
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun getTopBrazilRadios(): List<RadioStation> = fetchStations(
        "https://de1.api.radio-browser.info/json/stations/bycountrycodeexact/BR?limit=40&order=clickcount&reverse=true&hidebroken=true"
    )

    suspend fun searchBrazilRadios(query: String): List<RadioStation> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return fetchStations(
            "https://de1.api.radio-browser.info/json/stations/search?countrycode=BR&name=$encoded&limit=30&order=clickcount&reverse=true&hidebroken=true"
        )
    }

    private suspend fun fetchStations(url: String): List<RadioStation> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "AppMusicaAndroid/1.0")
                .build()

            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext emptyList()
                val body = res.body?.string() ?: return@withContext emptyList()
                val arr = JSONArray(body)
                val list = mutableListOf<RadioStation>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val stream = o.optString("url_resolved").ifBlank { o.optString("url") }
                    val name = o.optString("name").trim()
                    if (stream.startsWith("http") && name.isNotBlank()) {
                        list.add(
                            RadioStation(
                                name = name,
                                streamUrl = stream,
                                favicon = o.optString("favicon"),
                                tags = o.optString("tags").split(",").take(2).joinToString(" • "),
                                state = o.optString("state").ifBlank { "Brasil" }
                            )
                        )
                    }
                }
                list
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
