package com.inmohud.bridge

import android.graphics.Bitmap
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object KakaoApiClient {

    private const val TIMEOUT_MS = 10_000

    fun searchPois(restKey: String, keyword: String, centerLat: Double?, centerLon: Double?): List<TmapPoi> {
        val encoded = URLEncoder.encode(keyword.trim(), "UTF-8")
        val sb = StringBuilder("https://dapi.kakao.com/v2/local/search/keyword.json?query=$encoded&size=8")
        if (centerLat != null && centerLon != null) {
            sb.append("&x=$centerLon&y=$centerLat&sort=accuracy")
        }

        val conn = openGet(sb.toString(), restKey)
        return try {
            val code = conn.responseCode
            val body = readBody(conn)
            if (code !in 200..299) {
                throw IllegalStateException("카카오맵 장소 검색 실패 (HTTP $code): ${body.take(160)}")
            }
            KakaoRouteParser.parsePois(body)
        } finally {
            conn.disconnect()
        }
    }

    /** 지도 탭 좌표 → 건물명/도로명/지번 주소 (카카오 로컬 coord2address). 실패 시 예외. */
    fun reverseGeocode(restKey: String, lat: Double, lon: Double): TappedPlace {
        val conn = openGet(KakaoAddressParser.coord2AddressUrl(lat, lon), restKey)
        return try {
            val code = conn.responseCode
            val body = readBody(conn)
            if (code !in 200..299) {
                throw IllegalStateException("주소 조회 실패 (HTTP $code)")
            }
            KakaoAddressParser.parseCoord2Address(body)
        } finally {
            conn.disconnect()
        }
    }

    fun requestRoute(
        restKey: String,
        mode: RouteMode,
        startLat: Double,
        startLon: Double,
        endLat: Double,
        endLon: Double,
        destinationName: String
    ): TmapPedestrianRoute {
        val endpoint = when (mode) {
            RouteMode.KAKAO_WALK -> "https://dapi.kakao.com/v2/routing/walk"
            RouteMode.KAKAO_BIKE -> "https://dapi.kakao.com/v2/routing/bicycle"
            RouteMode.KAKAO_TRANSIT -> "https://dapi.kakao.com/v2/routing/publictraffic"
            else -> throw IllegalArgumentException("지원하지 않는 카카오맵 모드: $mode")
        }
        val sName = URLEncoder.encode("현재위치", "UTF-8")
        val eName = URLEncoder.encode(destinationName.ifBlank { "목적지" }, "UTF-8")
        val urlStr = "$endpoint?start_x=$startLon&start_y=$startLat&end_x=$endLon&end_y=$endLat&s_name=$sName&e_name=$eName"

        val conn = openGet(urlStr, restKey)
        return try {
            val code = conn.responseCode
            val body = readBody(conn)
            if (code !in 200..299) {
                throw IllegalStateException("카카오맵 경로 조회 실패 (HTTP $code): ${body.take(180)}")
            }
            when (mode) {
                RouteMode.KAKAO_TRANSIT -> KakaoRouteParser.parsePublicTransitRoute(body, destinationName)
                else -> KakaoRouteParser.parseWalkOrBikeRoute(body, destinationName, mode)
            }
        } finally {
            conn.disconnect()
        }
    }

    fun fetchStaticMapBitmap(restKey: String, lat: Double, lon: Double): Bitmap? {
        if (restKey.isBlank()) return null
        val markers = URLEncoder.encode("location:$lon,$lat|option:false", "UTF-8")
        val urlStr = "https://dapi.kakao.com/v2/maps/staticmap?center=$lon,$lat&size=640x420&format=png&scale=1&lv=3&markers=$markers"
        val conn = openGet(urlStr, restKey)
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { MapBitmapDecoder.decodeSafely(it) }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun openGet(urlStr: String, restKey: String): HttpURLConnection =
        (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "KakaoAK $restKey")
        }

    private fun readBody(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }
}
