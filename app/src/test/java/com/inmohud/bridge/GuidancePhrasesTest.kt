package com.inmohud.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidancePhrasesTest {

    @Test
    fun speechLabelStripsHudSymbols() {
        assertEquals("우회전", GuidancePhrases.speechLabel("▶ 우회전"))
        assertEquals("좌회전", GuidancePhrases.speechLabel("◀ 좌회전"))
        assertEquals("직진", GuidancePhrases.speechLabel("▲ 직진"))
        assertEquals("버스 100번", GuidancePhrases.speechLabel("[버스] 100번"))
        assertEquals("도착", GuidancePhrases.speechLabel("◎도착"))
        assertEquals("횡단", GuidancePhrases.speechLabel("[횡단]"))
    }

    @Test
    fun phrases() {
        assertEquals("50미터 앞에서 우회전하세요.", GuidancePhrases.approach(50, "▶ 우회전"))
        assertEquals("30미터 직진하세요.", GuidancePhrases.approach(30, "▲"))
        assertEquals("이어서 120미터 앞에서 좌회전하세요.", GuidancePhrases.afterTurn(120, "◀ 좌회전"))
        assertTrue(GuidancePhrases.OFF_ROUTE.contains("이탈"))
        assertTrue(GuidancePhrases.ARRIVAL.contains("도착"))
    }

    @Test
    fun deduperBlocksRepeatsAndTooFrequentSpeech() {
        val d = TtsDeduper(sameTextWindowMs = 10_000L, minGapMs = 2_000L)
        assertTrue(d.allow("50미터 앞 우회전", 0L))
        // 같은 문구 10초 이내 차단
        assertFalse(d.allow("50미터 앞 우회전", 5_000L))
        // 다른 문구라도 2초 이내 차단
        assertFalse(d.allow("15미터 앞 우회전", 1_000L))
        // 긴급(이탈·도착)은 최소 간격 무시
        assertTrue(d.allow(GuidancePhrases.OFF_ROUTE, 1_500L, urgent = true))
        // 시간이 지나면 같은 문구도 허용
        assertTrue(d.allow("50미터 앞 우회전", 20_000L))
        // 빈 문구 차단
        assertFalse(d.allow("  ", 40_000L))
    }
}
