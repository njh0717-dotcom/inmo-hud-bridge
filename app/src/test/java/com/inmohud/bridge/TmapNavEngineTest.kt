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
    fun parsesPedestrianGeoJsonAndTriggersPreNowAndArrivalOnce() {
        val route = TmapRouteParser.parsePedestrianRoute(sampleRouteJson, "군산시청")
        assertEquals(420, route.totalDistanceMeters)
        assertEquals(2, route.waypoints.size)

        val engine = TmapNavEngine(route, displayOptions = HudDisplayOptions(oneLineSummary = false, detailText = true, bigPictureMap = false))
        val start = engine.buildStartMessage()
        assertTrue(start.title.contains("군산시청"))

        val preTick = engine.onLocationUpdate(35.9676, 126.7360)
        assertNotNull(preTick.hudMessage)
        assertTrue(preTick.hudMessage!!.title.contains("↱ 우회전"))

        val repeatPre = engine.onLocationUpdate(35.96762, 126.7360)
        assertNull(repeatPre.hudMessage)

        val nowTick = engine.onLocationUpdate(35.96784, 126.7360)
        assertNotNull(nowTick.hudMessage)
        assertTrue(nowTick.hudMessage!!.title.contains("지금"))

        engine.onLocationUpdate(35.9680, 126.7360)
        val arriveTick = engine.onLocationUpdate(35.9680, 126.73695)
        assertTrue(arriveTick.arrived)
        assertNotNull(arriveTick.hudMessage)
        assertTrue(arriveTick.hudMessage!!.title.contains("도착"))
    }

    @Test
    fun oneLineSummaryFormatAndDetailToggleWork() {
        val route = TmapRouteParser.parsePedestrianRoute(sampleRouteJson, "군산시청")
        val engine = TmapNavEngine(route, displayOptions = HudDisplayOptions(oneLineSummary = true, detailText = false, bigPictureMap = false))
        val preTick = engine.onLocationUpdate(35.9676, 126.7360)
        assertNotNull(preTick.hudMessage)
        assertTrue(preTick.hudMessage!!.title.contains("▲"))
        assertTrue(preTick.hudMessage!!.title.contains("→"))
        assertEquals("", preTick.hudMessage!!.body)
    }
}
