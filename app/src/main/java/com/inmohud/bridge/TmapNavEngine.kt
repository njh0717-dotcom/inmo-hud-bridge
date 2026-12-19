package com.inmohud.bridge

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class NavTickOutput(
    val hudMessage: HudMessage?,
    val statusText: String,
    val arrived: Boolean
)

class TmapNavEngine(
    private val route: TmapPedestrianRoute,
    private val preAlertMeters: Double = 60.0,
    private val nowAlertMeters: Double = 22.0,
    private val passMeters: Double = 16.0
) {
    private var currentIndex: Int = 0
    private var preAlertSentForIndex: Int = -1
    private var nowAlertSentForIndex: Int = -1
    private var finished: Boolean = false

    fun buildStartMessage(): HudMessage {
        val distText = formatMeters(route.totalDistanceMeters)
        val minText = maxOf(1, (route.totalTimeSeconds / 60.0).roundToInt())
        val first = route.waypoints.firstOrNull()
        val nextHint = first?.let { TmapRouteParser.turnLabel(it.turnType) }.orEmpty()
        return HudMessage(
            title = HudFormatter.truncateSafe("▶ ${route.destinationName}"),
            body = HudFormatter.truncateSafe("$distText · 약 ${minText}분 $nextHint".trim())
        )
    }

    @Synchronized
    fun onLocationUpdate(lat: Double, lon: Double): NavTickOutput {
        if (finished || currentIndex >= route.waypoints.size) {
            return NavTickOutput(null, "목적지 도착 완료", true)
        }

        val target = route.waypoints[currentIndex]
        val dist = haversineMeters(lat, lon, target.lat, target.lon)
        val isFinal = currentIndex == route.waypoints.lastIndex || target.pointType == "EP" || target.turnType == 201

        if (isFinal && dist <= nowAlertMeters) {
            finished = true
            val msg = HudMessage(
                title = "◎ 목적지 도착",
                body = HudFormatter.truncateSafe(route.destinationName)
            )
            return NavTickOutput(msg, "도착: ${route.destinationName}", true)
        }

        if (!isFinal && dist <= passMeters) {
            currentIndex += 1
            val next = route.waypoints.getOrNull(currentIndex)
            if (next != null) {
                val nextDist = haversineMeters(lat, lon, next.lat, next.lon)
                val status = "다음(${currentIndex + 1}/${route.waypoints.size}): ${TmapRouteParser.turnLabel(next.turnType)} (${nextDist.roundToInt()}m)"
                return NavTickOutput(null, status, false)
            }
        }

        val active = route.waypoints[currentIndex]
        val activeDist = haversineMeters(lat, lon, active.lat, active.lon)
        val label = TmapRouteParser.turnLabel(active.turnType)
        val detail = active.name.ifBlank { active.description }

        val status = "다음(${currentIndex + 1}/${route.waypoints.size}): $label ${formatMeters(activeDist.roundToInt())} · ${HudFormatter.truncateSafe(detail, 24)}"

        if (activeDist <= nowAlertMeters && nowAlertSentForIndex != currentIndex) {
            nowAlertSentForIndex = currentIndex
            preAlertSentForIndex = currentIndex
            val msg = HudMessage(
                title = HudFormatter.truncateSafe("$label 지금"),
                body = HudFormatter.truncateSafe(detail)
            )
            return NavTickOutput(msg, status, false)
        }

        if (activeDist <= preAlertMeters && preAlertSentForIndex != currentIndex) {
            preAlertSentForIndex = currentIndex
            val rounded = ((activeDist / 10.0).roundToInt() * 10).coerceAtLeast(10)
            val msg = HudMessage(
                title = HudFormatter.truncateSafe("$label ${rounded}m 앞"),
                body = HudFormatter.truncateSafe(detail)
            )
            return NavTickOutput(msg, status, false)
        }

        return NavTickOutput(null, status, false)
    }

    companion object {
        fun formatMeters(meters: Int): String =
            if (meters >= 1000) String.format(java.util.Locale.US, "%.1fkm", meters / 1000.0) else "${meters}m"

        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6371000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return r * c
        }
    }
}
