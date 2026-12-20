package com.inmohud.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class EtaFormatterTest {

    private val seoul = TimeZone.getTimeZone("Asia/Seoul")

    // 2026-12-21 14:27:00 KST = 05:27:00 UTC
    private val baseMs = java.util.GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(2026, java.util.Calendar.DECEMBER, 21, 5, 27, 0)
    }.timeInMillis

    @Test
    fun durationFormats() {
        assertEquals("1분", EtaFormatter.formatDuration(0))
        assertEquals("1분", EtaFormatter.formatDuration(20))
        assertEquals("18분", EtaFormatter.formatDuration(1080))
        assertEquals("6분", EtaFormatter.formatDuration(360))
        assertEquals("59분", EtaFormatter.formatDuration(3510))
        assertEquals("1시간", EtaFormatter.formatDuration(3600))
        assertEquals("1시간 5분", EtaFormatter.formatDuration(3900))
        assertEquals("2시간", EtaFormatter.formatDuration(7200))
    }

    @Test
    fun distanceFormats() {
        assertEquals("1.3km", EtaFormatter.formatDistance(1300))
        assertEquals("850m", EtaFormatter.formatDistance(850))
        assertEquals("12.0km", EtaFormatter.formatDistance(12000))
    }

    @Test
    fun arrivalTimeIsTwelveHourKoreanStyle() {
        // 14:27 + 18분 = 14:45 -> 오후 2:45
        assertEquals("오후 2:45 도착", EtaFormatter.formatArrival(baseMs, 18 * 60, seoul))
        // 14:27 + 10시간 = 00:27 (다음날) -> 오전 12:27
        assertEquals("오전 12:27 도착", EtaFormatter.formatArrival(baseMs, 10 * 3600, seoul))
        // 14:27 + 33분 = 15:00 -> 오후 3:00
        assertEquals("오후 3:00 도착", EtaFormatter.formatArrival(baseMs, 33 * 60, seoul))
        // 14:27 + 21시간 33분 = 다음날 12:00 (정오는 오후 12:00)
        assertEquals("오후 12:00 도착", EtaFormatter.formatArrival(baseMs, (21 * 60 + 33) * 60, seoul))
    }

    @Test
    fun estimateAndPathLength() {
        assertEquals(0, EtaFormatter.estimateSeconds(RouteMode.KAKAO_WALK, 0))
        assertEquals(800, EtaFormatter.estimateSeconds(RouteMode.TMAP_WALK, 1000))
        assertEquals(0, EtaFormatter.estimateSeconds(RouteMode.KAKAO_TRANSIT, 5000))
        assertTrue(EtaFormatter.estimateSeconds(RouteMode.KAKAO_BIKE, 1000) in 230..250)

        val path = listOf(RoutePoint(35.9670, 126.7360), RoutePoint(35.9680, 126.7360))
        assertEquals(111, EtaFormatter.pathLengthMeters(path))
        assertEquals(0, EtaFormatter.pathLengthMeters(emptyList()))
    }

    @Test
    fun nextTurnBanner() {
        assertEquals("▶ 50m 앞 우회전", EtaFormatter.formatNextTurnBanner("▶ 우회전", 50))
        assertEquals("◀ 30m 앞 좌회전", EtaFormatter.formatNextTurnBanner("◀ 좌회전", 31))
        assertEquals("▲ 1.2km 앞 직진", EtaFormatter.formatNextTurnBanner("▲ 직진", 1200))
        assertEquals("120m 앞 [버스] 100번", EtaFormatter.formatNextTurnBanner("[버스] 100번", 118))
    }

    @Test
    fun displayRounding() {
        assertEquals(5, EtaFormatter.roundForDisplay(0))
        assertEquals(50, EtaFormatter.roundForDisplay(48))
        assertEquals(80, EtaFormatter.roundForDisplay(79))
        assertEquals(15, EtaFormatter.roundForDisplay(14))
        assertEquals(120, EtaFormatter.roundForDisplay(118))
    }

    @Test
    fun tmapAndKakaoParsersExposeTotalTimeAndDistance() {
        val tmap = """
            {"features":[
              {"geometry":{"type":"Point","coordinates":[126.7360,35.9670]},
               "properties":{"totalDistance":1300,"totalTime":1080,"pointType":"SP","turnType":200,"description":"출발"}},
              {"geometry":{"type":"Point","coordinates":[126.7370,35.9680]},
               "properties":{"pointType":"EP","turnType":201,"name":"군산시청","description":"도착"}}
            ]}
        """.trimIndent()
        val tr = TmapRouteParser.parsePedestrianRoute(tmap, "군산시청")
        assertEquals(1300, tr.totalDistanceMeters)
        assertEquals(1080, tr.totalTimeSeconds)
        assertEquals("18분", EtaFormatter.formatDuration(tr.totalTimeSeconds))

        val kakao = """
            {"status":"OK","route":{"properties":{"totalDistance":2400,"duration":600},
             "legs":[{"steps":[{"properties":{"guidance":"우회전","x":126.7360,"y":35.9680},
               "path":{"points":[[126.7350,35.9675],[126.7360,35.9680]]}}]}]}}
        """.trimIndent()
        val kr = KakaoRouteParser.parseWalkOrBikeRoute(kakao, "목적지", RouteMode.KAKAO_BIKE)
        assertEquals(2400, kr.totalDistanceMeters)
        assertEquals(600, kr.totalTimeSeconds)
    }

    @Test
    fun kakaoWalkFallsBackToPathLengthAndEstimate() {
        val kakao = """
            {"status":"OK","route":{"properties":{},
             "legs":[{"steps":[{"properties":{"guidance":"직진","x":126.7360,"y":35.9680},
               "path":{"points":[[126.7360,35.9670],[126.7360,35.9680]]}}]}]}}
        """.trimIndent()
        val r = KakaoRouteParser.parseWalkOrBikeRoute(kakao, "목적지", RouteMode.KAKAO_WALK)
        assertEquals(111, r.totalDistanceMeters)
        assertEquals((111 / 1.25).toInt(), r.totalTimeSeconds)
    }
}
