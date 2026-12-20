package com.inmohud.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidanceTrackerTest {

    private val mPerDegLat = 111194.9

    private val wp0 = NavWaypoint(0, 35.9680, 126.7360, 13, "수송로", "수송로 방면 우회전", "GP")
    private val wp1 = NavWaypoint(1, 35.9680, 126.7370, 201, "군산시청", "도착", "EP")
    private val path = listOf(
        RoutePoint(35.9670, 126.7360),
        RoutePoint(35.9680, 126.7360),
        RoutePoint(35.9680, 126.7370)
    )
    private val route = TmapPedestrianRoute(
        totalDistanceMeters = 220,
        totalTimeSeconds = 180,
        destinationName = "군산시청",
        waypoints = listOf(wp0, wp1),
        mode = RouteMode.TMAP_WALK,
        routePath = path
    )

    /** wp0(우회전 지점)에서 d미터 남쪽 = 경로선 위 */
    private fun south(d: Double) = 35.9680 - d / mPerDegLat

    private fun engine(emit: Boolean = false) = TmapNavEngine(
        route,
        displayOptions = HudDisplayOptions(),
        profile = GuidancePolicy.engineProfile(route.mode),
        emitStepAlerts = emit
    )

    private fun tracker(aggressive: Boolean) = GuidanceTracker(route, engine(), aggressive)

    private val lon0 = 126.7360

    @Test
    fun adaptiveWalkCountdownFiresEachThresholdOnce() {
        val t = tracker(aggressive = false)

        assertNull(t.onFix(south(100.0), lon0, 0L, 0).hud)

        val o80 = t.onFix(south(79.0), lon0, 1_000L, 0)
        assertNotNull(o80.hud)
        assertTrue(o80.hud!!.title.contains("80m"))
        assertNull(o80.speech)

        // 같은 구간에서는 반복하지 않음
        assertNull(t.onFix(south(70.0), lon0, 2_000L, 0).hud)

        val o50 = t.onFix(south(49.0), lon0, 3_000L, 0)
        assertTrue(o50.hud!!.title.contains("50m"))
        assertEquals("50미터 앞에서 우회전하세요.", o50.speech)

        val o30 = t.onFix(south(29.0), lon0, 4_000L, 0)
        assertTrue(o30.hud!!.title.contains("30m"))
        assertNull(o30.speech)

        val o15 = t.onFix(south(14.0), lon0, 5_000L, 0)
        assertTrue(o15.hud!!.title.contains("15m"))
        assertEquals("15미터 앞에서 우회전하세요.", o15.speech)

        // 15m 이후 재발송 없음
        assertNull(t.onFix(south(12.0), lon0, 6_000L, 0).hud)
    }

    @Test
    fun startingInsideThresholdFiresOnlyNearestOnce() {
        val t = tracker(aggressive = false)
        val first = t.onFix(south(40.0), lon0, 0L, 0)
        assertNotNull(first.hud)
        assertTrue(first.hud!!.title.contains("40m"))
        assertNotNull(first.speech)
        assertNull(t.onFix(south(38.0), lon0, 1_000L, 0).hud)
    }

    @Test
    fun adaptiveModeNeverSendsPeriodicUpdates() {
        val t = tracker(aggressive = false)
        assertNull(t.onFix(south(110.0), lon0, 0L, 0).hud)
        assertNull(t.onFix(south(84.0), lon0, 100_000L, 0).hud)
    }

    @Test
    fun aggressiveModeUpdatesByDistance() {
        val t = tracker(aggressive = true)
        val first = t.onFix(south(110.0), lon0, 0L, 0)
        assertNotNull(first.hud)

        // 20m 이동, 3초 경과 -> 아직 아님 (25m/25초 미만)
        assertNull(t.onFix(south(90.0), lon0, 3_000L, 0).hud)
        // 누적 26m 이동 -> 갱신
        val moved = t.onFix(south(84.0), lon0, 6_000L, 0)
        assertNotNull(moved.hud)
        assertTrue(moved.hud!!.title.contains("85m"))
    }

    @Test
    fun aggressiveModeUpdatesByTimeAndStopSuppressionSkipsDuplicates() {
        val t = tracker(aggressive = true)
        assertNotNull(t.onFix(south(110.0), lon0, 0L, 0).hud)

        // 5m 이동(정지로 간주) -> 생략
        assertNull(t.onFix(south(105.0), lon0, 5_000L, 0).hud)
        // 12m 이동 + 10초 -> 거리(25m)/시간(25초) 모두 미달
        assertNull(t.onFix(south(98.0), lon0, 10_000L, 0).hud)
        // 12m 이동 + 30초 경과 -> 시간 기준 갱신
        assertNotNull(t.onFix(south(98.0), lon0, 30_000L, 0).hud)
        // 직후 1m 이동 -> 정지 억제
        assertNull(t.onFix(south(97.0), lon0, 31_000L, 0).hud)
        // 오래 지나도 2m만 움직였다면 정지로 간주 -> 생략
        assertNull(t.onFix(south(96.0), lon0, 200_000L, 0).hud)
    }

    @Test
    fun offRouteRequiresTwoFixesThenCooldown() {
        val t = tracker(aggressive = false)
        // 경로선 동쪽 약 54m (도보 이탈 기준 30m 초과)
        val offLon = lon0 + 0.0006
        val lat = 35.9675

        val first = t.onFix(lat, offLon, 0L, 0)
        assertFalse(first.offRoute)

        val alert = t.onFix(lat, offLon, 5_000L, 0)
        assertTrue(alert.offRoute)
        assertEquals("[이탈] 경로를 벗어났습니다", alert.hud!!.title)
        assertEquals(GuidancePhrases.OFF_ROUTE, alert.speech)
        assertTrue(alert.urgentSpeech)

        // 쿨다운(60초) 중에는 재경고 없음
        val quiet = t.onFix(lat, offLon, 10_000L, 0)
        assertNull(quiet.hud)
        assertNull(quiet.speech)

        // 쿨다운 이후 다시 경고
        assertTrue(t.onFix(lat, offLon, 70_000L, 0).offRoute)
    }

    @Test
    fun backOnRouteResetsOffRouteCounter() {
        val t = tracker(aggressive = false)
        val offLon = lon0 + 0.0006
        t.onFix(35.9675, offLon, 0L, 0)
        // 경로 복귀
        t.onFix(south(100.0), lon0, 1_000L, 0)
        // 다시 1회 이탈은 확인 횟수(2) 미달
        assertFalse(t.onFix(35.9675, offLon, 2_000L, 0).offRoute)
    }

    @Test
    fun lowAccuracyFixesDoNotTriggerOffRoute() {
        val t = tracker(aggressive = false)
        val offLon = lon0 + 0.0006
        t.onFix(35.9675, offLon, 0L, 0, accuracyMeters = 80f)
        val second = t.onFix(35.9675, offLon, 5_000L, 0, accuracyMeters = 80f)
        assertFalse(second.offRoute)
    }

    @Test
    fun speaksAfterPassingWaypoint() {
        val t = tracker(aggressive = false)
        t.onFix(south(14.0), lon0, 0L, 0)
        // 엔진이 다음 웨이포인트(1)로 진행한 뒤의 fix (경로선 위, 도착지까지 약 85m)
        val out = t.onFix(35.9680, 126.73605, 10_000L, 1)
        assertNotNull(out.speech)
        assertTrue(out.speech!!.startsWith("이어서 "))
        assertTrue(out.speech!!.contains("미터 앞"))
    }

    @Test
    fun bikeUsesItsOwnCountdownAndVoicePoints() {
        val bike = route.copy(
            mode = RouteMode.KAKAO_BIKE,
            routePath = listOf(RoutePoint(35.9660, 126.7360), RoutePoint(35.9680, 126.7360))
        )
        val e = TmapNavEngine(bike, profile = GuidancePolicy.engineProfile(bike.mode), emitStepAlerts = false)
        val t = GuidanceTracker(bike, e, aggressive = false)

        // 200m 구간: 화면만, 음성 없음
        val o200 = t.onFix(south(192.0), lon0, 0L, 0)
        assertTrue(o200.hud!!.title.contains("190m"))
        assertNull(o200.speech)

        // 120m 구간: 화면 + 음성
        val o120 = t.onFix(south(118.0), lon0, 5_000L, 0)
        assertTrue(o120.hud!!.title.contains("120m"))
        assertEquals("120미터 앞에서 우회전하세요.", o120.speech)
    }

    @Test
    fun transitCountdownStartsAt500m() {
        val transit = route.copy(
            mode = RouteMode.KAKAO_TRANSIT,
            routePath = listOf(RoutePoint(35.9620, 126.7360), RoutePoint(35.9680, 126.7360))
        )
        val e = TmapNavEngine(transit, profile = GuidancePolicy.engineProfile(transit.mode), emitStepAlerts = false)
        val t = GuidanceTracker(transit, e, aggressive = false)
        assertNull(t.onFix(south(520.0), lon0, 0L, 0).hud)
        assertNotNull(t.onFix(south(480.0), lon0, 1_000L, 0).hud)
    }

    @Test
    fun engineWithoutStepAlertsStillProgressesAndArrives() {
        val e = engine(emit = false)
        val far = e.onLocationUpdate(south(50.0), lon0, 0L)
        assertNull(far.hudMessage)
        assertEquals(0, far.activeWaypointIndex)

        val passed = e.onLocationUpdate(35.9680, lon0, 5_000L)
        assertNull(passed.hudMessage)
        assertEquals(1, passed.activeWaypointIndex)

        val arrive = e.onLocationUpdate(35.9680, 126.73695, 10_000L)
        assertTrue(arrive.arrived)
        assertNotNull(arrive.hudMessage)
        assertTrue(arrive.hudMessage!!.title.contains("도착"))
    }
}
