package com.inmohud.bridge

/** 한국어 음성 안내 문구 및 TTS 필터 — 순수 로직(Android TTS 의존 없음). */
object GuidancePhrases {

    private val SYMBOLS = Regex("[▲▶◀▼→◎\\[\\]]")
    private val SPACES = Regex("\\s+")

    /** HUD 기호 라벨 → 음성용 텍스트. "▶ 우회전" → "우회전", "[버스] 100번" → "버스 100번" */
    fun speechLabel(label: String): String =
        label.replace(SYMBOLS, " ").replace(SPACES, " ").trim()

    /** v0.6.1: 기호·괄호를 그대로 읽지 않고 자연스러운 안내 문장으로 변환 */
    fun approach(distanceMeters: Int, label: String): String =
        buildApproachSpeech(distanceMeters, label).ifBlank { "${distanceMeters}미터 앞 안내 지점입니다." }

    /** 회전 직후 안내 */
    fun afterTurn(nextDistanceMeters: Int, nextLabel: String): String =
        buildAfterTurnSpeech(nextDistanceMeters, nextLabel).ifBlank { "다음 안내 지점으로 이동하세요." }

    const val OFF_ROUTE = "경로를 이탈했습니다. 경로를 확인해 주세요"
    const val ARRIVAL = "목적지에 도착했습니다"
    const val TEST = "음성 안내 테스트입니다"
}

/**
 * 연속 발화 필터: 같은 문구 반복(기본 10초)과 너무 촘촘한 발화(기본 2초)를 막는다.
 * urgent(이탈·도착)는 최소 간격을 무시하지만 동일 문구 반복은 막는다.
 */
class TtsDeduper(
    private val sameTextWindowMs: Long = 10_000L,
    private val minGapMs: Long = 2_000L
) {
    private var lastText: String? = null
    private var lastAtMs: Long = Long.MIN_VALUE

    @Synchronized
    fun allow(text: String, nowMs: Long, urgent: Boolean = false): Boolean {
        if (text.isBlank()) return false
        if (lastAtMs != Long.MIN_VALUE) {
            val gap = nowMs - lastAtMs
            if (text == lastText && gap < sameTextWindowMs) return false
            if (!urgent && gap < minGapMs) return false
        }
        lastText = text
        lastAtMs = nowMs
        return true
    }
}
