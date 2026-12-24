package com.skyguard.flight

import com.google.gson.JsonObject
import retrofit2.Response
import retrofit2.http.*

internal interface CommonsPhotoApi {
    @GET("w/api.php?action=query&generator=categorymembers&gcmtype=file&gcmlimit=5&prop=imageinfo&iiprop=url%7Cextmetadata&iiextmetadatafilter=Artist%7CLicenseShortName%7CLicenseUrl&iiurlwidth=640&format=json&formatversion=2")
    suspend fun photos(
        @Query("gcmtitle") category: String,
        @Header("User-Agent") agent: String = Edition.userAgent("SkyObs/3.3.4 (Android; com.skyguard.flight)"),
    ): Response<JsonObject>
}

internal fun commonsRegistration(reg: String): String {
    val key = SkyGuardRepository.normalizeRegKey(reg)
    if ('-' in reg) return reg.uppercase().filter { it.isLetterOrDigit() || it == '-' }
    val n = when {
        key.take(2) in setOf("RA","VP","VQ","EI","PH","HB","OE","TC","9V","EC","VH","VT","A6","SU","CS","LN","SE","OH","OK","OO","SP") -> 2
        key.isNotEmpty() && key.first() in "FDGBCI" -> 1
        else -> return key
    }
    return key.take(n) + "-" + key.drop(n)
}

internal fun JsonObject.commonsPicture(reg: String): AircraftPicture? =
    getAsJsonObject("query")?.getAsJsonArray("pages")?.firstNotNullOfOrNull { entry ->
        runCatching {
            val info = entry.asJsonObject.getAsJsonArray("imageinfo").first().asJsonObject
            val meta = info.getAsJsonObject("extmetadata")
            fun value(name: String) = meta.getAsJsonObject(name).get("value").asString
                .replace(Regex("<[^>]+>"), "").replace("&amp;", "&").trim()
            val url = info.get("thumburl").asString
            val author = value("Artist")
            val license = value("LicenseShortName")
            val link = info.get("descriptionurl").asString
            require(author.isNotBlank() && license.isNotBlank() && link.startsWith("https://commons.wikimedia.org/wiki/File:"))
            require(url.startsWith("https://thumb.wikimedia.org/") || url.startsWith("https://upload.wikimedia.org/"))
            AircraftPicture(SkyGuardRepository.normalizeRegKey(reg),url,author,link,license)
        }.getOrNull()
    }
