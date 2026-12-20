package com.inmohud.bridge

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.Locale

/**
 * 카카오맵 앱 길찾기 딥링크 실행기 (v0.5.0~).
 * URI 생성 함수는 Android 의존성이 없는 순수 함수라 단위 테스트가 가능하다.
 */
object ExternalMapLauncher {

    const val KAKAO_APP_ROUTE = "kakaomap://route"
    const val KAKAO_WEB_ROUTE = "https://m.map.kakao.com/scheme/route"

    /** 이동 모드 → 카카오맵 by 파라미터. TMAP 도보도 폰 지도는 카카오맵 도보로 연다. */
    fun byParam(mode: RouteMode): String = when (mode) {
        RouteMode.TMAP_WALK -> "foot"
        RouteMode.KAKAO_WALK -> "foot"
        RouteMode.KAKAO_BIKE -> "bicycle"
        RouteMode.KAKAO_TRANSIT -> "publictransit"
    }

    private fun coord(lat: Double, lon: Double): String =
        String.format(Locale.US, "%.6f,%.6f", lat, lon)

    private fun query(
        startLat: Double?,
        startLon: Double?,
        endLat: Double,
        endLon: Double,
        mode: RouteMode
    ): String {
        val parts = ArrayList<String>(3)
        if (startLat != null && startLon != null) {
            parts.add("sp=" + coord(startLat, startLon))
        }
        parts.add("ep=" + coord(endLat, endLon))
        parts.add("by=" + byParam(mode))
        return parts.joinToString("&")
    }

    /** kakaomap://route?sp={lat},{lon}&ep={lat},{lon}&by={by} (출발 좌표가 없으면 sp 생략) */
    fun buildKakaoRouteUri(
        startLat: Double?,
        startLon: Double?,
        endLat: Double,
        endLon: Double,
        mode: RouteMode
    ): String = "$KAKAO_APP_ROUTE?" + query(startLat, startLon, endLat, endLon, mode)

    /** 미설치 시 모바일 웹 폴백 URL */
    fun buildKakaoWebFallbackUri(
        startLat: Double?,
        startLon: Double?,
        endLat: Double,
        endLon: Double,
        mode: RouteMode
    ): String = "$KAKAO_WEB_ROUTE?" + query(startLat, startLon, endLat, endLon, mode)

    /**
     * 카카오맵 앱 실행 → 미설치(ActivityNotFoundException) 시 모바일 웹으로 폴백.
     * @return 실행 성공 여부 (앱 또는 웹)
     */
    fun launchKakaoRoute(
        context: Context,
        startLat: Double?,
        startLon: Double?,
        endLat: Double,
        endLon: Double,
        mode: RouteMode
    ): Boolean {
        val appUri = buildKakaoRouteUri(startLat, startLon, endLat, endLon, mode)
        return try {
            context.startActivity(newViewIntent(context, appUri))
            true
        } catch (_: ActivityNotFoundException) {
            val webUri = buildKakaoWebFallbackUri(startLat, startLon, endLat, endLon, mode)
            try {
                context.startActivity(newViewIntent(context, webUri))
                true
            } catch (e: Exception) {
                InspectorLogStore.appendSimple("카카오맵 웹 폴백 실행 실패: ${e.message}")
                false
            }
        } catch (e: Exception) {
            InspectorLogStore.appendSimple("카카오맵 실행 실패: ${e.message}")
            false
        }
    }

    private fun newViewIntent(context: Context, uri: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
