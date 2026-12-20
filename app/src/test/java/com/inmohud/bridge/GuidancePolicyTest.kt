package com.inmohud.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidancePolicyTest {

    @Test
    fun approachCountdownPerMode() {
        assertEquals(listOf(80.0, 50.0, 30.0, 15.0), GuidancePolicy.approachMeters(RouteMode.TMAP_WALK))
        assertEquals(listOf(80.0, 50.0, 30.0, 15.0), GuidancePolicy.approachMeters(RouteMode.KAKAO_WALK))
        assertEquals(listOf(200.0, 120.0, 60.0, 30.0), GuidancePolicy.approachMeters(RouteMode.KAKAO_BIKE))
        assertEquals(listOf(500.0, 300.0, 150.0, 50.0), GuidancePolicy.approachMeters(RouteMode.KAKAO_TRANSIT))
    }

    @Test
    fun aggressiveAndOffRouteCriteriaPerMode() {
        assertEquals(25.0, GuidancePolicy.aggressiveMeters(RouteMode.TMAP_WALK), 0.0)
        assertEquals(25_000L, GuidancePolicy.aggressiveIntervalMs(RouteMode.TMAP_WALK))
        assertEquals(30.0, GuidancePolicy.offRouteMeters(RouteMode.TMAP_WALK), 0.0)

        assertEquals(60.0, GuidancePolicy.aggressiveMeters(RouteMode.KAKAO_BIKE), 0.0)
        assertEquals(20_000L, GuidancePolicy.aggressiveIntervalMs(RouteMode.KAKAO_BIKE))
        assertEquals(40.0, GuidancePolicy.offRouteMeters(RouteMode.KAKAO_BIKE), 0.0)

        assertEquals(150.0, GuidancePolicy.aggressiveMeters(RouteMode.KAKAO_TRANSIT), 0.0)
        assertEquals(25_000L, GuidancePolicy.aggressiveIntervalMs(RouteMode.KAKAO_TRANSIT))
        assertEquals(100.0, GuidancePolicy.offRouteMeters(RouteMode.KAKAO_TRANSIT), 0.0)
    }

    @Test
    fun ttsPointsAreSubsetOfApproachAndPassIsInsideLastThreshold() {
        RouteMode.entries.forEach { mode ->
            val approach = GuidancePolicy.approachMeters(mode)
            GuidancePolicy.ttsMeters(mode).forEach { assertTrue("$mode tts $it", it in approach) }
            assertTrue("$mode pass < last approach", GuidancePolicy.passMeters(mode) < approach.last())
            assertTrue("$mode descending", approach == approach.sortedDescending())
        }
        assertEquals(listOf(50.0, 15.0), GuidancePolicy.ttsMeters(RouteMode.TMAP_WALK))
        assertEquals(listOf(120.0, 30.0), GuidancePolicy.ttsMeters(RouteMode.KAKAO_BIKE))
        assertEquals(listOf(300.0, 50.0), GuidancePolicy.ttsMeters(RouteMode.KAKAO_TRANSIT))
    }

    @Test
    fun engineProfileOnlyReplacesPassDistance() {
        val base = RouteMode.KAKAO_BIKE.navProfile
        val p = GuidancePolicy.engineProfile(RouteMode.KAKAO_BIKE)
        assertEquals(18.0, p.passMeters, 0.0)
        assertEquals(base.nowAlertMeters, p.nowAlertMeters, 0.0)
        assertEquals(base.intersectionCooldownMs, p.intersectionCooldownMs)
    }

    @Test
    fun refreshModeFromIdDefaultsToAdaptive() {
        assertEquals(HudRefreshMode.ADAPTIVE, HudRefreshMode.fromId(null))
        assertEquals(HudRefreshMode.ADAPTIVE, HudRefreshMode.fromId("unknown"))
        assertEquals(HudRefreshMode.AGGRESSIVE, HudRefreshMode.fromId("aggressive"))
    }
}
