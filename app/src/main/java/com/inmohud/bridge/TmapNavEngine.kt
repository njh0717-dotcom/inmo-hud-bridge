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
    val bigPictureMap: Boolean = false
)

data class NavTickOutput(
    val hudMessage: HudMessage?,
    val statusText: String,
    val arrived: Boolean,
    val activeWaypointIndex: Int = 0
)

class TmapNavEngine(
    private val route: TmapPedestrianRoute,
    private val displayOptions: HudDisplayOptions = HudDisplayOptions(),
    private val profile: ModeNavProfile = route.mode.navProfile,
    /** false면 예비/직전 알림은 생략하고 통과·도착 진행만 수행(v0.6.0 GuidanceTracker가 알림 담당) */
    private val emitStepAlerts: Boolean = true
) {
    private var currentIndex: Int = 0
    private var preAlertSentForIndex: Int = -1
    private var nowAlertSentForIndex: Int = -1
    private var lastAlertWaypointIndex: Int = -1
    private var lastAlertSentAtMs: Long = Long.MIN_VALUE
    private var finished: Boolean = false

    fun buildStartMessage(): HudMessage {
        val distText = formatMeters(route.totalDistanceMeters)
        val minText = maxOf(1, (route.totalTimeSeconds / 60.0).roundToInt())
        val first = route.waypoints.firstOrNull()
        val firstLabel = first?.let { waypointLabel(it) }.orEmpty()

        val title = if (displayOptions.oneLineSummary) {
            HudFormatter.truncateSafe("▲ ${route.mode.label} → $firstLabel → ◎도착")
        } else {
            HudFormatter.truncateSafe("◎ ${route.destinationName}")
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
    fun onLocationUpdate(
        lat: Double,
        lon: Double,
        nowMs: Long = System.currentTimeMillis()
    ): NavTickOutput {
        if (finished || currentIndex >= route.waypoints.size) {
            return NavTickOutput(null, "목적지 도착 완료", true, route.waypoints.lastIndex.coerceAtLeast(0))
        }

        val target = route.waypoints[currentIndex]
        val dist = haversineMeters(lat, lon, target.lat, target.lon)
        val isFinal = currentIndex == route.waypoints.lastIndex || target.pointType == "EP" || target.turnType == 201

        // 도착 알림은 쿨다운과 무관하게 항상 즉시 발송
        if (isFinal && dist <= profile.nowAlertMeters) {
            finished = true
            lastAlertSentAtMs = nowMs
            lastAlertWaypointIndex = currentIndex
            val msg = HudMessage(
                title = "◎도착",
                body = if (displayOptions.detailText) HudFormatter.truncateSafe(route.destinationName) else ""
            )
            return NavTickOutput(msg, "도착: ${route.destinationName}", true, currentIndex)
        }

        if (!isFinal && dist <= profile.passMeters) {
            currentIndex += 1
        }

        val active = route.waypoints[currentIndex]
        val next = route.waypoints.getOrNull(currentIndex + 1)
        val activeDist = haversineMeters(lat, lon, active.lat, active.lon)
        val label = waypointLabel(active)
        val detail = active.name.ifBlank { active.description }

        val status = "다음(${currentIndex + 1}/${route.waypoints.size}): $label ${formatMeters(activeDist.roundToInt())} · ${HudFormatter.truncateSafe(detail, 24)}"

        val inIntersectionCooldown =
            lastAlertWaypointIndex != -1 &&
                lastAlertWaypointIndex != currentIndex &&
                lastAlertSentAtMs != Long.MIN_VALUE &&
                (nowMs - lastAlertSentAtMs) < profile.intersectionCooldownMs

        if (!emitStepAlerts) {
            return NavTickOutput(null, status, false, currentIndex)
        }

        if (activeDist <= profile.nowAlertMeters && nowAlertSentForIndex != currentIndex) {
            if (inIntersectionCooldown) {
                return NavTickOutput(null, status, false, currentIndex)
            }
            nowAlertSentForIndex = currentIndex
            preAlertSentForIndex = currentIndex
            lastAlertWaypointIndex = currentIndex
            lastAlertSentAtMs = nowMs
            return NavTickOutput(
                buildStepMessage(label, "지금", detail, next, activeDist.roundToInt()),
                status,
                false,
                currentIndex
            )
        }

        if (activeDist <= profile.preAlertMeters && preAlertSentForIndex != currentIndex) {
            if (inIntersectionCooldown) {
                return NavTickOutput(null, status, false, currentIndex)
            }
            preAlertSentForIndex = currentIndex
            lastAlertWaypointIndex = currentIndex
            lastAlertSentAtMs = nowMs
            val rounded = ((activeDist / 10.0).roundToInt() * 10).coerceAtLeast(10)
            return NavTickOutput(
                buildStepMessage(label, "${rounded}m 앞", detail, next, rounded),
                status,
                false,
                currentIndex
            )
        }

        return NavTickOutput(null, status, false, currentIndex)
    }

    /** v0.6.0: 접근 카운트다운/주기 갱신용 HUD 메시지 (기존 호환 기호 재사용) */
    fun buildApproachMessage(waypointIndex: Int, distanceMeters: Int): HudMessage? {
        val active = route.waypoints.getOrNull(waypointIndex) ?: return null
        val next = route.waypoints.getOrNull(waypointIndex + 1)
        val detail = active.name.ifBlank { active.description }
        return buildStepMessage(waypointLabel(active), "${distanceMeters}m 앞", detail, next, distanceMeters)
    }

    fun labelAt(waypointIndex: Int): String =
        route.waypoints.getOrNull(waypointIndex)?.let { waypointLabel(it) }.orEmpty()

    private fun buildStepMessage(
        label: String,
        timing: String,
        detail: String,
        next: NavWaypoint?,
        roundedDist: Int
    ): HudMessage {
        val nextShort = next?.let { shortArrow(it) } ?: "◎도착"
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
        12, 16, 17 -> "◀"
        13, 18, 19 -> "▶"
        14 -> "▼"
        201 -> "◎도착"
        211, 212, 213, 214, 215, 216, 217 -> "[횡단]"
        else -> "▲"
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
