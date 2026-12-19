package com.inmohud.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalMapLauncherTest {

    private val sLat = 35.9677
    private val sLon = 126.7366
    private val eLat = 35.9700
    private val eLon = 126.7400

    @Test
    fun byParam_mapsAllFourModes() {
        assertEquals("foot", ExternalMapLauncher.byParam(RouteMode.TMAP_WALK))
        assertEquals("foot", ExternalMapLauncher.byParam(RouteMode.KAKAO_WALK))
        assertEquals("bicycle", ExternalMapLauncher.byParam(RouteMode.KAKAO_BIKE))
        assertEquals("publictransit", ExternalMapLauncher.byParam(RouteMode.KAKAO_TRANSIT))
    }

    @Test
    fun appUri_includesStartEndAndBy_forEachMode() {
        val expected = mapOf(
            RouteMode.TMAP_WALK to "foot",
            RouteMode.KAKAO_WALK to "foot",
            RouteMode.KAKAO_BIKE to "bicycle",
            RouteMode.KAKAO_TRANSIT to "publictransit"
        )
        expected.forEach { (mode, by) ->
            val uri = ExternalMapLauncher.buildKakaoRouteUri(sLat, sLon, eLat, eLon, mode)
            assertEquals(
                "kakaomap://route?sp=35.967700,126.736600&ep=35.970000,126.740000&by=$by",
                uri
            )
        }
    }

    @Test
    fun appUri_omitsSp_whenStartMissing() {
        val uri = ExternalMapLauncher.buildKakaoRouteUri(null, null, eLat, eLon, RouteMode.KAKAO_BIKE)
        assertEquals("kakaomap://route?ep=35.970000,126.740000&by=bicycle", uri)
        assertFalse(uri.contains("sp="))
        val partial = ExternalMapLauncher.buildKakaoRouteUri(sLat, null, eLat, eLon, RouteMode.KAKAO_WALK)
        assertFalse(partial.contains("sp="))
    }

    @Test
    fun webFallback_usesMobileWebSchemeRoute_forEachMode() {
        RouteMode.entries.forEach { mode ->
            val web = ExternalMapLauncher.buildKakaoWebFallbackUri(sLat, sLon, eLat, eLon, mode)
            assertTrue(web.startsWith("https://m.map.kakao.com/scheme/route?"))
            assertTrue(web.contains("sp=35.967700,126.736600"))
            assertTrue(web.contains("ep=35.970000,126.740000"))
            assertTrue(web.endsWith("by=" + ExternalMapLauncher.byParam(mode)))
        }
        val noStart = ExternalMapLauncher.buildKakaoWebFallbackUri(null, null, eLat, eLon, RouteMode.KAKAO_TRANSIT)
        assertEquals("https://m.map.kakao.com/scheme/route?ep=35.970000,126.740000&by=publictransit", noStart)
    }
}
