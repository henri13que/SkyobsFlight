package com.skyguard.flight

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.atomic.AtomicReference

class YandexSchedulesApiContractTest {
    @Test
    fun routeSearchRequestsAllStationCodeSystems() = runBlocking {
        val requestUrl = AtomicReference<HttpUrl>()
        val api = apiCapturingUrl(requestUrl)

        api.search("test-key", "IST", "LED", "2026-12-09")

        assertEquals("iata", requestUrl.get().queryParameter("system"))
        assertEquals("all", requestUrl.get().queryParameter("show_systems"))
    }

    @Test
    fun airportBoardRequestsAllStationCodeSystems() = runBlocking {
        val requestUrl = AtomicReference<HttpUrl>()
        val api = apiCapturingUrl(requestUrl)

        api.schedule("test-key", "IST", "2026-12-09", "departure")

        assertEquals("iata", requestUrl.get().queryParameter("system"))
        assertEquals("all", requestUrl.get().queryParameter("show_systems"))
    }

    @Test
    fun routeResultsKeepDistinctFlightsAndSkipNullAndRepeatedRows() {
        val first = """{"thread":{"number":"SU 1"},"departure":"2026-12-09T12:00:00+03:00"}"""
        val second = first.replace("SU 1", "SU 2")
        val json = """{"segments":[null,$first,$first,$second]}"""
        val response = runBlocking {
            apiCapturingUrl(AtomicReference(), json).search("test-key", "IST", "LED", "2026-12-09").body()
        }

        assertEquals(listOf("SU 1", "SU 2"), requireNotNull(response).routeSegments().map { it.thread?.number })
    }

    private fun apiCapturingUrl(
        requestUrl: AtomicReference<HttpUrl>,
        json: String = "{}",
    ): YandexSchedulesApi {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                requestUrl.set(request.url)
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        return Retrofit.Builder()
            .baseUrl("https://example.test/v3.0/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(YandexSchedulesApi::class.java)
    }
}