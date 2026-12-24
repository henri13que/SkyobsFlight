package com.skyguard.flight

import android.content.Context
import com.google.gson.Gson
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Сервер карты и подпись к нему. */
internal data class MapTiles(val url: String, val attribution: String) {
    fun tile(zoom: Int, x: Int, y: Int): String =
        url.replace("{z}", "$zoom").replace("{x}", "$x").replace("{y}", "$y")

    /** Начало адреса до {z}: в таком виде его принимает osmdroid. */
    val base: String get() = url.substringBefore("{z}")
    val ending: String get() = url.substringAfter("{y}")

    companion object {
        val DEFAULT = MapTiles("https://tile.openstreetmap.org/{z}/{x}/{y}.png", "© OpenStreetMap contributors")

        fun parse(json: String?): MapTiles? {
            val raw = runCatching { Gson().fromJson(json, Map::class.java) }.getOrNull() ?: return null
            val url = (raw["url"] as? String)?.trim() ?: return null
            val attribution = (raw["attribution"] as? String)?.trim()?.takeIf { it.length in 3..120 } ?: return null
            if (!url.startsWith("https://") || !url.matches(Regex("[^{}]+/\\{z\\}/\\{x\\}/\\{y\\}\\.(png|jpg|webp)"))) return null
            return MapTiles(url, attribution).takeIf { it.base.toHttpUrlOrNull()?.host?.contains('.') == true }
        }
    }
}

/**
 * OpenStreetMap может закрыть доступ без предупреждения и просит уметь менять сервер без обновления приложения.
 * Адрес раз в сутки читается из config/map-tiles.json в репозитории. Только в версии для Google Play.
 */
internal object MapTileConfig {
    private const val SOURCE = "https://raw.githubusercontent.com/henri13que/SkyobsFlight/main/config/map-tiles.json"
    private const val PREFS = "skyobs_map_tiles"
    private val INTERVAL = TimeUnit.HOURS.toMillis(24)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun current(context: Context): MapTiles =
        if (!Edition.play) MapTiles.DEFAULT else MapTiles.parse(prefs(context).getString("json", null)) ?: MapTiles.DEFAULT

    fun refresh(context: Context, client: OkHttpClient, now: Long = System.currentTimeMillis()) {
        if (!Edition.play || now - prefs(context).getLong("at", 0) in 0 until INTERVAL) return
        runCatching {
            client.newCall(Request.Builder().url(SOURCE).header("User-Agent", Edition.userAgent("")).build()).execute().use { response ->
                val body = response.body?.source()?.takeIf { response.isSuccessful && !it.request(10_000) }?.readUtf8() ?: return
                if (MapTiles.parse(body) != null) prefs(context).edit().putString("json", body).putLong("at", now).apply()
            }
        }
    }
}
