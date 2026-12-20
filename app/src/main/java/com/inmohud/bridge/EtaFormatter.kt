package com.inmohud.bridge

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** 경로 요약(소요시간 · 거리 · 도착 예정 시각) 포맷터 — 순수 함수. */
object EtaFormatter {

    /** 1080초 → "18분", 3900초 → "1시간 5분", 7200초 → "2시간". 최소 1분. */
    fun formatDuration(seconds: Int): String {
        val totalMin = maxOf(1, (seconds + 30) / 60)
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h == 0 -> "${m}분"
            m == 0 -> "${h}시간"
            else -> "${h}시간 ${m}분"
        }
    }

    /** 1300 → "1.3km", 850 → "850m" */
    fun formatDistance(meters: Int): String = TmapNavEngine.formatMeters(meters)

    /** "오후 2:45 도착" (12시간제, 정오=오후 12:00, 자정=오전 12:00) */
    fun formatArrival(nowMs: Long, durationSeconds: Int, zone: TimeZone = TimeZone.getDefault()): String {
        val cal = Calendar.getInstance(zone)
        cal.timeInMillis = nowMs + durationSeconds * 1000L
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val ampm = if (hour < 12) "오전" else "오후"
        val h12 = when (val h = hour % 12) {
            0 -> 12
            else -> h
        }
        return String.format(Locale.US, "%s %d:%02d 도착", ampm, h12, minute)
    }

    /**
     * API가 시간을 주지 않을 때의 보수적 추정(도보 4.5km/h, 자전거 15km/h).
     * 대중교통은 시간표 기반이라 추정하지 않고 0을 반환(카드에서 시간 생략).
     */
    fun estimateSeconds(mode: RouteMode, meters: Int): Int {
        if (meters <= 0) return 0
        return when (mode) {
            RouteMode.TMAP_WALK, RouteMode.KAKAO_WALK -> (meters / 1.25).toInt()
            RouteMode.KAKAO_BIKE -> (meters / 4.17).toInt()
            RouteMode.KAKAO_TRANSIT -> 0
        }
    }

    /** 경로 거리 합(폴리라인) — API가 총 거리를 주지 않을 때 대체 */
    fun pathLengthMeters(path: List<RoutePoint>): Int {
        var sum = 0.0
        for (i in 0 until path.size - 1) {
            sum += TmapNavEngine.haversineMeters(path[i].lat, path[i].lon, path[i + 1].lat, path[i + 1].lon)
        }
        return sum.toInt()
    }

    /** 다음 회전 배너: ("▶ 우회전", 50) → "▶ 50m 앞 우회전" */
    fun formatNextTurnBanner(label: String, meters: Int): String {
        val trimmed = label.trim()
        val dist = TmapNavEngine.formatMeters(roundForDisplay(meters))
        val first = trimmed.firstOrNull()
        return if (first != null && first in "▲▶◀▼") {
            val rest = trimmed.substring(1).trim()
            if (rest.isEmpty()) "$first $dist 앞" else "$first $dist 앞 $rest"
        } else {
            "$dist 앞 $trimmed"
        }
    }

    /** 표시용 반올림: 100m 이상 10m 단위, 미만 5m 단위(최소 5m) */
    fun roundForDisplay(meters: Int): Int {
        if (meters >= 100) return ((meters + 5) / 10) * 10
        return (((meters + 2) / 5) * 5).coerceAtLeast(5)
    }
}
