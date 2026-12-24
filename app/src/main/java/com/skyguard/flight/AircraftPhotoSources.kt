package com.skyguard.flight

import android.content.Context
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query

internal data class AirportDataAircraft(val reg: String?, @SerializedName("mode_s_code") val modeS: String?) {
    fun matches(key: String, hex: String): Boolean =
        modeS.openSkyHex() == hex && SkyGuardRepository.normalizeRegKey(reg.orEmpty()) == key
}
internal data class AirportDataImages(val data: List<AirportDataImage?>?)
internal data class AirportDataImage(val image: String?, val link: String?, val photographer: String?) {
    fun picture(key: String): AircraftPicture? {
        if (image == null || !image.startsWith("https://airport-data.com/images/aircraft/thumbnails/") ||
            link == null || !link.startsWith("https://airport-data.com/aircraft/photo/") ||
            photographer.isNullOrBlank()) return null
        return AircraftPicture(key, image, photographer.trim(), link)
    }
}
internal interface AirportDataApi {
    @GET("api/ac_info.json")
    suspend fun info(@Query("m") hex: String): Response<AirportDataAircraft>
    @GET("api/ac_thumb.json")
    suspend fun images(@Query("m") hex: String, @Query("r") reg: String, @Query("n") count: Int = 3): Response<AirportDataImages>
}

internal data class PhotoResult(val picture: AircraftPicture?, val issue: String? = null)
internal data class PhotoRecord(val result: PhotoResult, val time: Long, val ttl: Long) {
    fun fresh(now: Long) = now - time in 0 until ttl
}
internal val AircraftPicture.credit: String get() = when {
    page.startsWith("https://airport-data.com/") -> "Airport-Data"
    page.startsWith("https://commons.wikimedia.org/") -> "Commons · " + license.orEmpty()
    page == "https://aerodatabox.com/" -> "AeroDataBox"
    else -> "Planespotters.net"
}

internal suspend fun firstDecoded(options: List<AircraftPicture>, seen: MutableSet<String>,
    decode: suspend (AircraftPicture) -> Boolean): AircraftPicture? {
    for (candidate in options) if (seen.add(candidate.url) && decode(candidate)) return candidate
    return null
}

internal class AircraftPhotoSources(
    private val context: Context,
    private val airport: AirportDataApi,
    private val commons: CommonsPhotoApi,
    private val spotters: PlanespottersApi
) {
    private val cache = context.getSharedPreferences("aircraft_photo_v328", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val pending = PendingRequests<PhotoResult>()

    suspend fun resolve(flight: TrackedFlight, refresh: Boolean): PhotoResult {
        val reg = flight.aircraftReg ?: return PhotoResult(null)
        val key = SkyGuardRepository.normalizeRegKey(reg)
        if (!key.matches(Regex("[A-Z0-9]{4,10}")) || !key.any(Char::isLetter)) return PhotoResult(null)
        val hex = flight.aircraftModeS.openSkyHex()
        val id = key + "_" + hex.orEmpty()
        return pending.get(id) {
            val record = runCatching { gson.fromJson(cache.getString(id,null), PhotoRecord::class.java) }.getOrNull()
            val now = System.currentTimeMillis()
            val seen = mutableSetOf<String>()
            var failed = false
            var mismatch = false
            var unavailable = false
            suspend fun decode(picture: AircraftPicture): Boolean {
                val request = ImageRequest.Builder(context).data(picture.url).size(560,360).build()
                val ok = context.imageLoader.execute(request) is SuccessResult
                if (!ok) failed = true
                return ok
            }
            fun store(result: PhotoResult, ttl: Long): PhotoResult {
                cache.edit().putString(id,gson.toJson(PhotoRecord(result,now,ttl))).apply()
                return result
            }
            suspend fun choose(options: List<AircraftPicture>): PhotoResult? =
                firstDecoded(options,seen,::decode)?.let { store(PhotoResult(it), 30L * 86400000) }
            suspend fun <T> request(fetch: suspend () -> Response<T>): T? = try {
                val response = fetch()
                if (!response.isSuccessful && response.code() != 404) unavailable = true
                response.body()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
              catch (_: Exception) { unavailable = true; null }

            val cached = record?.takeIf { it.fresh(now) }?.result
            if (!refresh) {
                if (cached != null && cached.picture == null) return@get cached
                if (cached?.picture != null && seen.add(cached.picture.url) && decode(cached.picture)) return@get cached
                flight.matchedPicture?.let { choose(listOf(it)) }?.let { return@get it }
            }
            val registration = commonsRegistration(reg)
            // Условия фотосервисов для публичного приложения не подтверждены: там остаётся только Wikimedia Commons.
            val result = if (Edition.play) null else request { spotters.photosByReg(registration) }
            choose(result?.pictures(key).orEmpty())?.let { return@get it }
            if (registration != key && result != null && result.photos.isNullOrEmpty()) {
                val compact = request { spotters.photosByReg(key) }
                choose(compact?.pictures(key).orEmpty())?.let { return@get it }
            }
            if (hex != null && !Edition.play) {
                val info = request { airport.info(hex) }
                if (info?.matches(key, hex) == true) {
                    val images = request { airport.images(hex,registration) }
                    choose(images?.data.orEmpty().filterNotNull().mapNotNull { it.picture(key) })?.let { return@get it }
                } else if (info != null) mismatch = true
            }
            // Only an existing image URL. No access to the paid provider client or its key.
            flight.providerPhoto?.takeUnless { Edition.play }?.let { url ->
                choose(listOf(AircraftPicture(key,url,"","https://aerodatabox.com/")))?.let { return@get it }
            }
            val wiki = request { commons.photos("Category:$registration (aircraft)") }
            wiki?.commonsPicture(key)?.let { choose(listOf(it)) }?.let { return@get it }
            if (refresh) choose(listOfNotNull(flight.matchedPicture, cached?.picture))?.let { return@get it }
            val message = when {
                failed -> tr("Не удалось загрузить или декодировать миниатюру", "Couldn't load the photo preview")
                unavailable -> tr("Фотосервис недоступен", "Photo service unavailable")
                mismatch -> tr("Регистрация в справочнике отличается", "The registration in the photo database is different")
                else -> tr("Нет снимка для этой регистрации", "No photo for this registration")
            }
            store(PhotoResult(null,message), if (failed || unavailable) 900000L else 86400000L)
        }
    }
}
