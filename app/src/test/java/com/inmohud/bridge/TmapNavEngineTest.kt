package com.inmohud.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TmapNavEngineTest {

    private val sampleRouteJson = """
        {
          "type": "FeatureCollection",
          "features": [
            {
              "type": "Feature",
              "geometry": {"type": "Point", "coordinates": [126.7360, 35.9670]},
              "properties": {"totalDistance": 420, "totalTime": 360, "pointType": "SP", "turnType": 200, "description": "출발"}
            },
            {
              "type": "Feature",
              "geometry": {"type": "LineString", "coordinates": [[126.7360, 35.9670], [126.7360, 35.9680]]},
              "properties": {"name": "수송로"}
            },
            {
              "type": "Feature",
              "geometry": {"type": "Point", "coordinates": [126.7360, 35.9680]},
              "properties": {"pointType": "GP", "turnType": 13, "name": "수송로", "description": "수송로 방면 우회전"}
            },
            {
              "type": "Feature",
              "geometry": {"type": "Point", "coordinates": [126.7370, 35.9680]},
              "properties": {"pointType": "EP", "turnType": 201, "name": "군산시청", "description": "도착"}
            }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesPedestrianGeoJsonLineStringAndTriggersPreNowAndArrivalOnce() {
        val route = TmapRouteParser.parsePedestrianRoute(sampleRouteJson, "군산시청")
        assertEquals(420, route.totalDistanceMeters)
        assertEquals(2, route.waypoints.size)
        assertEquals(2, route.routePath.size)

        val engine = TmapNavEngine(route, displayOptions = HudDisplayOptions(oneLineSummary = false, detailText = true, bigPictureMap = false))
        val start = engine.buildStartMessage()
        assertTrue(start.title.contains("군산시청"))

        val preTick = engine.onLocationUpdate(35.9676, 126.7360, nowMs = 10_000L)
        assertNotNull(preTick.hudMessage)
        assertTrue(preTick.hudMessage!!.title.contains("▶ 우회전"))

        val repeatPre = engine.onLocationUpdate(35.96762, 126.7360, nowMs = 12_000L)
        assertNull(repeatPre.hudMessage)

        val nowTick = engine.onLocationUpdate(35.96784, 126.7360, nowMs = 20_000L)
        assertNotNull(nowTick.hudMessage)
        assertTrue(nowTick.hudMessage!!.title.contains("지금"))

        engine.onLocationUpdate(35.9680, 126.7360, nowMs = 24_000L)
        val arriveTick = engine.onLocationUpdate(35.9680, 126.73695, nowMs = 26_000L)
        assertTrue(arriveTick.arrived)
        assertNotNull(arriveTick.hudMessage)
        assertTrue(arriveTick.hudMessage!!.title.contains("도착"))
    }

    @Test
    fun bikeModeUsesWiderTriggerDistancesAndRespectsIntersectionCooldown() {
        val waypoints = listOf(
            NavWaypoint(0, 35.9680, 126.7360, 13, "첫 교차로", "우회전", "GP"),
            NavWaypoint(1, 35.9685, 126.7360, 12, "두번째 교차로", "좌회전", "GP"),
            NavWaypoint(2, 35.9695, 126.7360, 201, "목적지", "도착", "EP")
        )
        val bikeRoute = TmapPedestrianRoute(
            totalDistanceMeters = 500,
            totalTimeSeconds = 120,
            destinationName = "목적지",
            waypoints = waypoints,
            mode = RouteMode.KAKAO_BIKE
        )
        val engine = TmapNavEngine(bikeRoute)

        // ~111m away from wp0 -> triggers bike preAlert (140m)
        val pre0 = engine.onLocationUpdate(35.9670, 126.7360, nowMs = 1_000L)
        assertNotNull(pre0.hudMessage)

        // Pass wp0 at t=5_000ms -> now targeting wp1 (~55m away), within 9s bike cooldown -> suppressed
        val cooldownSuppressed = engine.onLocationUpdate(35.9680, 126.7360, nowMs = 5_000L)
        assertNull(cooldownSuppressed.hudMessage)

        // After 9s cooldown expires (t=11_000ms) -> wp1 alert fires
        val afterCooldown = engine.onLocationUpdate(35.9681, 126.7360, nowMs = 11_000L)
        assertNotNull(afterCooldown.hudMessage)
        assertTrue(afterCooldown.hudMessage!!.title.contains("◀ 좌회전"))
    }

    @Test
    fun transitModeTriggersAt350m() {
        val waypoints = listOf(
            NavWaypoint(0, 35.9700, 126.7360, 11, "시청 정류장", "버스 하차", "GP", "[버스] 100번"),
            NavWaypoint(1, 35.9720, 126.7360, 201, "목적지", "도착", "EP")
        )
        val transitRoute = TmapPedestrianRoute(
            totalDistanceMeters = 1200,
            totalTimeSeconds = 300,
            destinationName = "목적지",
            waypoints = waypoints,
            mode = RouteMode.KAKAO_TRANSIT
        )
        val engine = TmapNavEngine(transitRoute)

        // ~333m south of wp0 -> inside 350m transit preAlert
        val pre = engine.onLocationUpdate(35.9670, 126.7360, nowMs = 1_000L)
        assertNotNull(pre.hudMessage)
    }
}
