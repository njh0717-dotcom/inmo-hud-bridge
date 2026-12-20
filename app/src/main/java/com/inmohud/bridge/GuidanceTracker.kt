package com.inmohud.bridge

/**
 * v0.6.0 적응형 거리 카운트다운 · 초행길 적극 모드 · 정지 억제 · 경로 이탈 감지 · 음성 시점 결정.
 * Android 의존성이 없는 순수 상태 기계이며 위치 fix마다 [onFix]를 호출한다.
 * 웨이포인트 진행(통과·도착)은 [TmapNavEngine]이 담당하고 이 클래스는 알림/발화 타이밍만 결정한다.
 */
data class GuidanceOutput(
    val hud: HudMessage? = null,
    val speech: String? = null,
    val urgentSpeech: Boolean = false,
    val offRoute: Boolean = false
)

class GuidanceTracker(
    private val route: TmapPedestrianRoute,
    private val engine: TmapNavEngine,
    private val aggressive: Boolean,
    private val detailText: Boolean = true
) {
    private val mode = route.mode
    private val approach = GuidancePolicy.approachMeters(mode)
    private val ttsPoints = GuidancePolicy.ttsMeters(mode)
    private val offRouteMeters = GuidancePolicy.offRouteMeters(mode)

    private var trackedIndex = -1
    private var firedLevel = -1
    private var spokenLevel = -1

    private var lastNotifyLat = Double.NaN
    private var lastNotifyLon = Double.NaN
    private var lastNotifyMs = Long.MIN_VALUE

    private var offRouteFixes = 0
    private var lastOffRouteAlertMs = Long.MIN_VALUE

    @Synchronized
    fun onFix(
        lat: Double,
        lon: Double,
        nowMs: Long,
        activeIndex: Int,
        accuracyMeters: Float? = null
    ): GuidanceOutput {
        val wp = route.waypoints.getOrNull(activeIndex) ?: return GuidanceOutput()

        // 1) 경로 이탈 (정확도 낮은 fix는 판정 제외, 연속 N회 확인)
        val offOut = checkOffRoute(lat, lon, nowMs, accuracyMeters)
        if (offRouteFixes >= GuidancePolicy.OFF_ROUTE_CONFIRM_FIXES) {
            // 이탈 중에는 접근 카운트다운이 의미 없으므로 경고만(쿨다운 적용)
            return offOut ?: GuidanceOutput()
        }

        // 2) 웨이포인트 전환(통과) 감지 → 회전 직후 음성
        var speech: String? = null
        if (activeIndex != trackedIndex) {
            val prevIndex = trackedIndex
            trackedIndex = activeIndex
            firedLevel = -1
            spokenLevel = -1
            if (prevIndex >= 0 && activeIndex > prevIndex) {
                val dNext = TmapNavEngine.haversineMeters(lat, lon, wp.lat, wp.lon).toInt()
                speech = GuidancePhrases.afterTurn(EtaFormatter.roundForDisplay(dNext), engine.labelAt(activeIndex))
            }
        }

        val dist = TmapNavEngine.haversineMeters(lat, lon, wp.lat, wp.lon)
        val shown = EtaFormatter.roundForDisplay(dist.toInt())

        // 3) 접근 카운트다운: 가장 작은(가까운) 통과 임계치 레벨
        var crossedLevel = -1
        for (i in approach.indices.reversed()) {
            if (dist <= approach[i]) {
                crossedLevel = i
                break
            }
        }

        var hud: HudMessage? = null
        if (crossedLevel > firedLevel) {
            val display = minOf(approach[crossedLevel].toInt(), shown)
            hud = engine.buildApproachMessage(activeIndex, display)
            firedLevel = crossedLevel
        }

        if (crossedLevel > spokenLevel) {
            // 핵심 음성 시점 중 새로 통과한 가장 가까운 임계치
            var speakLevel = -1
            for (i in crossedLevel downTo (spokenLevel + 1)) {
                if (approach[i] in ttsPoints) {
                    speakLevel = i
                    break
                }
            }
            if (speakLevel >= 0) {
                val display = minOf(approach[speakLevel].toInt(), shown)
                speech = GuidancePhrases.approach(display, engine.labelAt(activeIndex))
            }
            spokenLevel = crossedLevel
        }

        // 4) 적극 모드 주기 갱신 + 정지 억제 (카운트다운 알림이 없을 때만)
        if (hud == null && aggressive) {
            if (lastNotifyMs == Long.MIN_VALUE) {
                hud = engine.buildApproachMessage(activeIndex, shown)
            } else {
                val moved = TmapNavEngine.haversineMeters(lastNotifyLat, lastNotifyLon, lat, lon)
                val elapsed = nowMs - lastNotifyMs
                val stopped = moved < GuidancePolicy.STOP_SUPPRESS_METERS
                if (!stopped &&
                    (moved >= GuidancePolicy.aggressiveMeters(mode) ||
                        elapsed >= GuidancePolicy.aggressiveIntervalMs(mode))
                ) {
                    hud = engine.buildApproachMessage(activeIndex, shown)
                }
            }
        }

        if (hud != null) {
            lastNotifyLat = lat
            lastNotifyLon = lon
            lastNotifyMs = nowMs
        }
        return GuidanceOutput(hud = hud, speech = speech)
    }

    private fun checkOffRoute(lat: Double, lon: Double, nowMs: Long, accuracy: Float?): GuidanceOutput? {
        if (route.routePath.size < 2) return null
        if (accuracy != null && accuracy > offRouteMeters) return null

        val d = RouteGeometry.distanceToPolylineMeters(lat, lon, route.routePath)
        if (d <= offRouteMeters) {
            offRouteFixes = 0
            return null
        }
        offRouteFixes += 1
        if (offRouteFixes < GuidancePolicy.OFF_ROUTE_CONFIRM_FIXES) return null
        if (lastOffRouteAlertMs != Long.MIN_VALUE &&
            nowMs - lastOffRouteAlertMs < GuidancePolicy.OFF_ROUTE_COOLDOWN_MS
        ) {
            return null
        }
        lastOffRouteAlertMs = nowMs
        lastNotifyLat = lat
        lastNotifyLon = lon
        lastNotifyMs = nowMs
        val body = if (detailText) "경로까지 약 ${EtaFormatter.roundForDisplay(d.toInt())}m" else ""
        return GuidanceOutput(
            hud = HudMessage(title = OFF_ROUTE_TITLE, body = body),
            speech = GuidancePhrases.OFF_ROUTE,
            urgentSpeech = true,
            offRoute = true
        )
    }

    companion object {
        const val OFF_ROUTE_TITLE = "[이탈] 경로를 벗어났습니다"
    }
}
