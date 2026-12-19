package com.inmohud.bridge

import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class HudDisplayOptions(
    val oneLineSummary: Boolean = true,
    val detailText: Boolean = true,
    val bigPictureMap: Boolean = true
)

data class NavTickOutput(
    val hudMessage: HudMessage?,
    val statusText: String,
    val arrived: Boolean
)

class TmapNavEngine(
    private val route: TmapPedestrianRoute,
    private val displayOptions: HudDisplayOptions = HudDisplayOptions(),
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
        val firstLabel = first?.let { waypointLabel(it) }.orEmpty()

        val title = if (displayOptions.oneLineSummary) {
            HudFormatter.truncateSafe("▲ ${route.mode.label} → $firstLabel → ◎")
        } else {
            HudFormatter.truncateSafe("▶ ${route.destinationName}")
        }

        val body = if (displayOptions.detailText) {
            val base = "${route.destinationName} · $distText · 약 ${minText}분"
            if (route.summaryLine.isNotBlank()) {
                HudFormatter.truncateSafe("$base (${route.summaryLine})")
            } else {
                HudFormatter.truncateSafe(base)
            }
        } else {
            ""
        }

        return HudMessage(title = title, body = body)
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
                body = if (displayOptions.detailText) HudFormatter.truncateSafe(route.destinationName) else ""
            )
            return NavTickOutput(msg, "도착: ${route.destinationName}", true)
        }

        if (!isFinal && dist <= passMeters) {
            currentIndex += 1
        }

        val active = route.waypoints[currentIndex]
        val next = route.waypoints.getOrNull(currentIndex + 1)
        val activeDist = haversineMeters(lat, lon, active.lat, active.lon)
        val label = waypointLabel(active)
        val detail = active.name.ifBlank { active.description }

        val status = "다음(${currentIndex + 1}/${route.waypoints.size}): $label ${formatMeters(activeDist.roundToInt())} · ${HudFormatter.truncateSafe(detail, 24)}"

        if (activeDist <= nowAlertMeters && nowAlertSentForIndex != currentIndex) {
            nowAlertSentForIndex = currentIndex
            preAlertSentForIndex = currentIndex
            return NavTickOutput(buildStepMessage(label, "지금", detail, next, activeDist.roundToInt()), status, false)
        }

        if (activeDist <= preAlertMeters && preAlertSentForIndex != currentIndex) {
            preAlertSentForIndex = currentIndex
            val rounded = ((activeDist / 10.0).roundToInt() * 10).coerceAtLeast(10)
            return NavTickOutput(buildStepMessage(label, "${rounded}m 앞", detail, next, rounded), status, false)
        }

        return NavTickOutput(null, status, false)
    }

    private fun buildStepMessage(
        label: String,
        timing: String,
        detail: String,
        next: NavWaypoint?,
        roundedDist: Int
    ): HudMessage {
        val nextShort = next?.let { shortArrow(it) } ?: "◎"
        val title = if (displayOptions.oneLineSummary) {
            HudFormatter.truncateSafe("▲ ${roundedDist}m → $label → $nextShort")
        } else {
            HudFormatter.truncateSafe("$label $timing")
        }
        val body = if (displayOptions.detailText) HudFormatter.truncateSafe(detail) else ""
        return HudMessage(title = title, body = body)
    }

    private fun waypointLabel(wp: NavWaypoint): String =
        wp.customLabel.ifBlank { TmapRouteParser.turnLabel(wp.turnType) }

    private fun shortArrow(wp: NavWaypoint): String = when (wp.turnType) {
        12 -> "↰"
        13 -> "↱"
        14 -> "↶"
        201 -> "◎"
        211 -> "∥"
        else -> "↑"
    }

    companion object {
        fun formatMeters(meters: Int): String =
            if (meters >= 1000) String.format(Locale.US, "%.1fkm", meters / 1000.0) else "${meters}m"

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
