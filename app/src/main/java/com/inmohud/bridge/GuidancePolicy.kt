package com.inmohud.bridge

/** HUD 갱신 모드 (설정 화면 선택). */
enum class HudRefreshMode(val id: String, val label: String) {
    ADAPTIVE("adaptive", "절전 적응형(기본)"),
    AGGRESSIVE("aggressive", "초행길 적극 모드");

    companion object {
        fun fromId(id: String?): HudRefreshMode = entries.firstOrNull { it.id == id } ?: ADAPTIVE
    }
}

/**
 * v0.6.0 모드별 안내 기준표 (순수 데이터 · 단위 테스트 대상).
 * - approach: 접근 카운트다운(큰 값 → 작은 값)
 * - aggressive*: 적극 모드 주기 갱신(거리 또는 시간 중 먼저 도달)
 * - offRoute: 경로선 최단 거리 이탈 임계치
 * - tts: 음성 발화 핵심 시점(approach의 부분집합)
 * - pass: 웨이포인트 통과 판정 거리 (마지막 접근 임계치보다 작아야 카운트다운이 끝까지 발화됨)
 */
object GuidancePolicy {
    const val STOP_SUPPRESS_METERS = 10.0
    const val OFF_ROUTE_COOLDOWN_MS = 60_000L
    const val OFF_ROUTE_CONFIRM_FIXES = 2

    fun approachMeters(mode: RouteMode): List<Double> = when (mode) {
        RouteMode.TMAP_WALK, RouteMode.KAKAO_WALK -> listOf(80.0, 50.0, 30.0, 15.0)
        RouteMode.KAKAO_BIKE -> listOf(200.0, 120.0, 60.0, 30.0)
        RouteMode.KAKAO_TRANSIT -> listOf(500.0, 300.0, 150.0, 50.0)
    }

    fun aggressiveMeters(mode: RouteMode): Double = when (mode) {
        RouteMode.TMAP_WALK, RouteMode.KAKAO_WALK -> 25.0
        RouteMode.KAKAO_BIKE -> 60.0
        RouteMode.KAKAO_TRANSIT -> 150.0
    }

    fun aggressiveIntervalMs(mode: RouteMode): Long = when (mode) {
        RouteMode.TMAP_WALK, RouteMode.KAKAO_WALK -> 25_000L
        RouteMode.KAKAO_BIKE -> 20_000L
        RouteMode.KAKAO_TRANSIT -> 25_000L
    }

    fun offRouteMeters(mode: RouteMode): Double = when (mode) {
        RouteMode.TMAP_WALK, RouteMode.KAKAO_WALK -> 30.0
        RouteMode.KAKAO_BIKE -> 40.0
        RouteMode.KAKAO_TRANSIT -> 100.0
    }

    fun ttsMeters(mode: RouteMode): List<Double> = when (mode) {
        RouteMode.TMAP_WALK, RouteMode.KAKAO_WALK -> listOf(50.0, 15.0)
        RouteMode.KAKAO_BIKE -> listOf(120.0, 30.0)
        RouteMode.KAKAO_TRANSIT -> listOf(300.0, 50.0)
    }

    fun passMeters(mode: RouteMode): Double = when (mode) {
        RouteMode.TMAP_WALK, RouteMode.KAKAO_WALK -> 10.0
        RouteMode.KAKAO_BIKE -> 18.0
        RouteMode.KAKAO_TRANSIT -> 30.0
    }

    /** 기존 모드 프로필에서 통과 거리만 v0.6.0 기준으로 교체 */
    fun engineProfile(mode: RouteMode): ModeNavProfile =
        mode.navProfile.copy(passMeters = passMeters(mode))

    fun describe(): String = buildString {
        append("접근 카운트다운 / 적극 모드 / 이탈 기준:\n")
        append("• 도보: 80→50→30→15m / 25m 또는 25초 / 이탈 30m\n")
        append("• 자전거: 200→120→60→30m / 60m 또는 20초 / 이탈 40m\n")
        append("• 대중교통: 500→300→150→50m / 150m 또는 25초 / 이탈 100m\n")
        append("• 정지(직전 알림 위치에서 10m 미만 이동) 시 주기 알림 생략")
    }
}
