package com.inmohud.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KakaoRouteParserTest {

    private val sampleBikeJson = """
        {
          "status": "OK",
          "route": {
            "properties": {"totalDistance": 1200, "totalTime": 300},
            "legs": [
              {
                "properties": {"distance": 1200, "time": 300},
                "steps": [
                  {
                    "properties": {"distance": 400, "guidance": "수송로 방면 우회전", "time": 100, "x": 126.7360, "y": 35.9680},
                    "path": {"points": [[126.7350, 35.9675], [126.7360, 35.9680]]}
                  }
                ]
              }
            ]
          }
        }
    """.trimIndent()

    private val sampleTransitJson = """
        {
          "status": "OK",
          "routes": [
            {
              "properties": {"type": "BUS", "totalDistance": 5013, "totalTime": 2115, "transfers": 0},
              "steps": [
                {
                  "properties": {"guidance": "마을 76 (판교역동편 > 성남시청)", "type": "BUS", "distance": 4127, "time": 1158},
                  "path": {"points": [[127.1131, 37.3948], [127.1262, 37.4199]]}
                }
              ]
            }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesKakaoBikeRouteAndPath() {
        val route = KakaoRouteParser.parseWalkOrBikeRoute(sampleBikeJson, "군산시청", RouteMode.KAKAO_BIKE)
        assertEquals(RouteMode.KAKAO_BIKE, route.mode)
        assertEquals(1200, route.totalDistanceMeters)
        assertEquals(2, route.waypoints.size)
        assertEquals(2, route.routePath.size)
        assertTrue(route.waypoints[0].customLabel.contains("↱ 우회전"))
    }

    @Test
    fun parsesKakaoPublicTransitRouteAndPath() {
        val route = KakaoRouteParser.parsePublicTransitRoute(sampleTransitJson, "성남시청")
        assertEquals(RouteMode.KAKAO_TRANSIT, route.mode)
        assertEquals(5013, route.totalDistanceMeters)
        assertEquals(2, route.waypoints.size)
        assertEquals(2, route.routePath.size)
        assertTrue(route.waypoints[0].customLabel.contains("마을 76"))
        assertTrue(route.summaryLine.contains("버스"))
    }
}
