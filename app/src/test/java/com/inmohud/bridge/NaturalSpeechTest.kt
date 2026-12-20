package com.inmohud.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalSpeechTest {

    @Test
    fun specExampleMovesRoadNameInFront() {
        assertEquals(
            "40미터 직진 후 칠성4길에서 더센트까지 163미터 이동하세요.",
            buildNaturalKoreanSpeech("▲ 40m → 더센트까지 163m 이동(칠성4길)")
        )
    }

    @Test
    fun approachWithKakaoStyleLabelGivesSameSentence() {
        assertEquals(
            "40미터 직진 후 칠성4길에서 더센트까지 163미터 이동하세요.",
            buildApproachSpeech(40, "▲ 더센트까지 163m 이동(칠성4길)")
        )
    }

    @Test
    fun turnsCrossingsAndFacilities() {
        assertEquals("50미터 앞에서 좌회전하세요.", buildApproachSpeech(50, "◀ 좌회전"))
        assertEquals("50미터 앞에서 우회전하세요.", buildApproachSpeech(50, "▶ 우회전"))
        assertEquals("30미터 앞에서 유턴하세요.", buildApproachSpeech(30, "▼ 유턴"))
        assertEquals("30미터 앞에서 8시 방향 좌회전하세요.", buildApproachSpeech(30, "◀ 8시 좌회전"))
        assertEquals("30미터 앞 횡단보도를 건너세요.", buildApproachSpeech(30, "[횡단]"))
        assertEquals("15미터 앞 육교를 건너세요.", buildApproachSpeech(15, "[육교]"))
        assertEquals("15미터 앞 계단을 이용하세요.", buildApproachSpeech(15, "[계단]"))
        assertEquals("50미터 앞 승강기를 이용하세요.", buildApproachSpeech(50, "[승강기]"))
        assertEquals("120미터 직진하세요.", buildApproachSpeech(120, "▲ 직진"))
    }

    @Test
    fun arrivalAndApproachToDestination() {
        assertEquals("목적지에 도착했습니다.", buildNaturalKoreanSpeech("◎도착"))
        assertEquals("목적지에 도착했습니다.", buildNaturalKoreanSpeech("◎ 도착"))
        assertEquals("50미터 앞이 목적지입니다.", buildApproachSpeech(50, "◎도착"))
    }

    @Test
    fun oneLineSummaryWithTrailingArrival() {
        assertEquals(
            "50미터 앞에서 우회전하세요. 이후 목적지에 도착합니다.",
            buildNaturalKoreanSpeech("▲ 50m → ▶ 우회전 → ◎도착")
        )
    }

    @Test
    fun offRoute() {
        assertEquals(
            "${GuidancePhrases.OFF_ROUTE}.",
            buildNaturalKoreanSpeech("[이탈] 경로를 벗어났습니다")
        )
    }

    @Test
    fun transitBoardingAndAlighting() {
        assertEquals("300미터 앞 버스 100번 승차하세요.", buildApproachSpeech(300, "[버스] 100번 승차"))
        assertEquals("50미터 앞 지하철 군산역 하차하세요.", buildApproachSpeech(50, "[지하철] 군산역 하차"))
    }

    @Test
    fun unitsAndSymbolsAreSpelledOut() {
        assertEquals(
            "1.2킬로미터 이동하세요.",
            buildNaturalKoreanSpeech("1.2km 이동")
        )
        val text = buildNaturalKoreanSpeech("▲ 40m → [횡단] → ▶ 우회전(수송로) → ◎도착")
        listOf("▲", "▶", "◀", "▼", "→", "◎", "[", "]", "(", ")", "m ").forEach {
            assertFalse("기호 '$it' 가 남음: $text", text.contains(it))
        }
        assertTrue(text.contains("미터"))
    }

    @Test
    fun nonRoadParenthesesAreDroppedAndRoadIsNotReadAtTheEnd() {
        val s = buildNaturalKoreanSpeech("▲ 20m → 시청 방면 이동(군산시청)")
        assertFalse(s.contains("("))
        assertFalse(s.contains("군산시청"))
        val road = buildNaturalKoreanSpeech("▲ 20m → 시청까지 80m 이동(수송로12번길)")
        assertTrue(road.contains("수송로12번길에서 시청까지 80미터 이동하세요"))
        assertFalse(road.endsWith("(수송로12번길)."))
    }

    @Test
    fun hudTimingFormatWithNowAndAhead() {
        assertEquals("50미터 앞에서 우회전하세요.", buildNaturalKoreanSpeech("▶ 우회전 50m 앞"))
        assertEquals("우회전하세요.", buildNaturalKoreanSpeech("▶ 우회전 지금"))
    }

    @Test
    fun afterTurnPrefix() {
        assertEquals("이어서 120미터 앞에서 좌회전하세요.", buildAfterTurnSpeech(120, "◀ 좌회전"))
    }

    @Test
    fun blankAndSymbolOnlyInputs() {
        assertEquals("", buildNaturalKoreanSpeech(""))
        assertEquals("", buildNaturalKoreanSpeech("   "))
        assertEquals("", buildNaturalKoreanSpeech("→ →"))
    }
}
