package com.inmohud.bridge

import kotlin.math.cos
import kotlin.math.hypot

/** 경로선(폴리라인)과 점 사이 최단 거리 (등장방형 근사, 수 km 이내 정확). */
object RouteGeometry {
    private const val EARTH_R = 6371000.0

    fun distanceToPolylineMeters(lat: Double, lon: Double, path: List<RoutePoint>): Double {
        if (path.isEmpty()) return Double.POSITIVE_INFINITY
        val cosLat = cos(Math.toRadians(lat))
        // 기준점(lat, lon)을 원점으로 하는 평면 좌표(m)
        fun x(p: RoutePoint) = Math.toRadians(p.lon - lon) * cosLat * EARTH_R
        fun y(p: RoutePoint) = Math.toRadians(p.lat - lat) * EARTH_R

        if (path.size == 1) return hypot(x(path[0]), y(path[0]))

        var best = Double.POSITIVE_INFINITY
        for (i in 0 until path.size - 1) {
            val ax = x(path[i])
            val ay = y(path[i])
            val bx = x(path[i + 1])
            val by = y(path[i + 1])
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val d = hypot(ax + t * dx, ay + t * dy)
            if (d < best) best = d
        }
        return best
    }
}
