package com.inmohud.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteGeometryTest {

    // 위도 1도 ≈ 111,195m (R=6,371km)
    private val mPerDegLat = 111194.9

    private val path = listOf(
        RoutePoint(35.9670, 126.7360),
        RoutePoint(35.9680, 126.7360),
        RoutePoint(35.9680, 126.7370)
    )

    @Test
    fun pointOnLineIsZero() {
        assertEquals(0.0, RouteGeometry.distanceToPolylineMeters(35.9675, 126.7360, path), 0.5)
    }

    @Test
    fun perpendicularDistanceToSegment() {
        // 수직 세그먼트(경도 126.7360)에서 동쪽으로 0.0003도 ≈ 27m
        val expected = Math.toRadians(0.0003) * 6371000.0 * Math.cos(Math.toRadians(35.9675))
        val d = RouteGeometry.distanceToPolylineMeters(35.9675, 126.7363, path)
        assertEquals(expected, d, 1.0)
        assertTrue(d in 25.0..29.0)
    }

    @Test
    fun distanceBeyondEndpointUsesEndpoint() {
        // 시작점 남쪽 100m
        val lat = 35.9670 - 100.0 / mPerDegLat
        assertEquals(100.0, RouteGeometry.distanceToPolylineMeters(lat, 126.7360, path), 1.0)
    }

    @Test
    fun emptyAndSinglePoint() {
        assertTrue(RouteGeometry.distanceToPolylineMeters(35.0, 126.0, emptyList()).isInfinite())
        val one = listOf(RoutePoint(35.9670, 126.7360))
        val lat = 35.9670 + 50.0 / mPerDegLat
        assertEquals(50.0, RouteGeometry.distanceToPolylineMeters(lat, 126.7360, one), 1.0)
    }
}
