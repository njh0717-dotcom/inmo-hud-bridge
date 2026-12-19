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

        val engine = TmapNavEngine(route)
        val start = engine.buildStartMessage()
        assertTrue(start.title.contains("군산시청"))

        // 1) 45m 앞 접근 -> 60m 사전 알림 1회
        val preTick = engine.onLocationUpdate(35.9676, 126.7360)
        assertNotNull(preTick.hudMessage)
        assertTrue(preTick.hudMessage!!.title.contains("↱ 우회전"))

        // 2) 같은 구간 재수신 -> 중복 발송 없음
        val repeatPre = engine.onLocationUpdate(35.96762, 126.7360)
        assertNull(repeatPre.hudMessage)

        // 3) 18m 앞 임박 -> 지금 회전 알림 1회
        val nowTick = engine.onLocationUpdate(35.96784, 126.7360)
        assertNotNull(nowTick.hudMessage)
        assertTrue(nowTick.hudMessage!!.title.contains("지금"))

        // 4) 통과 후 목적지 10m 이내 -> 도착 알림 및 종료
        engine.onLocationUpdate(35.9680, 126.7360)
        val arriveTick = engine.onLocationUpdate(35.9680, 126.73695)
        assertTrue(arriveTick.arrived)
        assertNotNull(arriveTick.hudMessage)
        assertTrue(arriveTick.hudMessage!!.title.contains("도착"))
    }
}
