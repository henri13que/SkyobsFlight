package com.skyguard.flight

import kotlin.math.roundToInt

/**
 * Pure, stateless METAR and weather classification helpers extracted from SkyGuardRepository.
 */
internal object WeatherParsers {
    fun weatherSeverity(
        wx: String,
        windMs: Int?,
        gustMs: Int?,
        visM: Int?,
        ceilingM: Int?,
    ): WeatherSeverity {
        val wind = maxOf(windMs ?: 0, gustMs ?: 0)
        return when {
            wx.contains("TS") || wx.contains("FZ") || wx.contains("+SN") ||
                wind >= 18 || (visM != null && visM < 1000) || (ceilingM != null && ceilingM < 100) ->
                WeatherSeverity.SEVERE
            wx.contains("SN") || wx.contains("FG") ||
                wind >= 12 || (visM != null && visM < 3000) || (ceilingM != null && ceilingM < 200) ->
                WeatherSeverity.MODERATE
            else -> WeatherSeverity.GOOD
        }
    }

    fun parseVisibilityMeters(visib: Any?, raw: String): Int? {
        if (raw.contains("CAVOK")) return 10_000
        Regex("""\s(\d{4})(?:\s|NDV)""").find(raw)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        val s = visib?.toString()?.replace("+", "")?.trim() ?: return null
        val miles = when {
            s.contains("/") -> s.split("/").let {
                (it[0].toDoubleOrNull() ?: return null) / (it.getOrNull(1)?.toDoubleOrNull() ?: return null)
            }
            else -> s.toDoubleOrNull() ?: return null
        }
        return (miles * 1609.34).roundToInt().coerceAtMost(10_000)
    }

    /** Нижняя граница облачности в метрах из METAR (BKN005 -> 150м, OVC003 -> 90м, VV002 -> 60м). */
    fun parseCloudCeilingMeters(raw: String): Int? {
        val m = Regex("""\b(BKN|OVC|VV)(\d{3})\b""").find(raw) ?: return null
        val hundredsOfFeet = m.groupValues[2].toIntOrNull() ?: return null
        return (hundredsOfFeet * 100 * 0.3048).roundToInt()
    }
}
