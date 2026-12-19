package com.inmohud.bridge

import android.graphics.Bitmap
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object TmapApiClient {

    private const val TIMEOUT_MS = 10_000

    fun searchPois(appKey: String, keyword: String, centerLat: Double?, centerLon: Double?): List<TmapPoi> {
        val encoded = URLEncoder.encode(keyword.trim(), "UTF-8")
        val sb = StringBuilder("https://apis.openapi.sk.com/tmap/pois?version=1&searchKeyword=$encoded&resCoordType=WGS84GEO&count=8")
        if (centerLat != null && centerLon != null) {
            sb.append("&centerLat=$centerLat&centerLon=$centerLon&searchtypCd=A")
        }

        val conn = (URL(sb.toString()).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("appKey", appKey)
        }

        return try {
            val code = conn.responseCode
            if (code == 204) return emptyList()
            val body = readBody(conn)
            if (code !in 200..299) {
                throw IllegalStateException("TMAP POI 검색 실패 (HTTP $code): ${body.take(160)}")
            }
            TmapRouteParser.parsePois(body)
        } finally {
            conn.disconnect()
        }
    }

    fun requestPedestrianRoute(
        appKey: String,
        startLat: Double,
        startLon: Double,
        endLat: Double,
        endLon: Double,
        destinationName: String
    ): TmapPedestrianRoute {
        val url = URL("https://apis.openapi.sk.com/tmap/routes/pedestrian?version=1")
        val payload = JSONObject().apply {
            put("startX", startLon)
            put("startY", startLat)
            put("endX", endLon)
            put("endY", endLat)
            put("reqCoordType", "WGS84GEO")
            put("resCoordType", "WGS84GEO")
            put("startName", URLEncoder.encode("현재위치", "UTF-8"))
            put("endName", URLEncoder.encode(destinationName.ifBlank { "목적지" }, "UTF-8"))
            put("searchOption", "0")
            put("sort", "index")
        }

        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("appKey", appKey)
        }

        return try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
            }
            val code = conn.responseCode
            val body = readBody(conn)
            if (code !in 200..299) {
                throw IllegalStateException("TMAP 보행자 경로 실패 (HTTP $code): ${body.take(180)}")
            }
            TmapRouteParser.parsePedestrianRoute(body, destinationName)
        } finally {
            conn.disconnect()
        }
    }

    fun fetchStaticMapBitmap(appKey: String, lat: Double, lon: Double): Bitmap? {
        if (appKey.isBlank()) return null
        val urlStr = "https://apis.openapi.sk.com/tmap/staticMap?version=1&zoom=16&format=PNG&width=640&height=420&longitude=$lon&latitude=$lat"
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("appKey", appKey)
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { MapBitmapDecoder.decode(it) }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun readBody(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }
}
