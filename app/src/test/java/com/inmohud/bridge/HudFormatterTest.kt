package com.inmohud.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudFormatterTest {

    @Test
    fun formatsKoreanTurnAndDistance() {
        val raw = RawNavNotification(
            packageName = HudConfig.PKG_NAVER_MAP,
            title = "80 m 앞 우회전",
            text = "수송로 방면으로 이동",
            bigText = "",
            subText = "",
            isOngoing = true,
            timestampMs = 1000L
        )
        val result = HudFormatter.format(raw)
        assertTrue(result is FormatResult.Ready)
        val msg = (result as FormatResult.Ready).message
        assertEquals("80m 앞 ↱ 우회전", msg.title)
        assertEquals("수송로 방면으로 이동", msg.body)
    }

    @Test
    fun skipsBoilerplateOnlyNotification() {
        val raw = RawNavNotification(
            packageName = HudConfig.PKG_NAVER_MAP,
            title = "네이버 지도",
            text = "도보 길안내 진행 중",
            bigText = "",
            subText = "",
            isOngoing = true,
            timestampMs = 1000L
        )
        val result = HudFormatter.format(raw)
        assertTrue(result is FormatResult.Skipped)
    }

    @Test
    fun deduplicatesIdenticalAndRapidSameDirectionUpdates() {
        val dedup = HudDeduplicator(debounceMs = 2500L)
        val first = HudMessage("↱ 100m 우회전", "수송로")
        val rapidSameDir = HudMessage("↱ 90m 우회전", "수송로")
        val differentDir = HudMessage("↰ 50m 좌회전", "월명로")

        assertTrue(dedup.shouldDispatch(first, 1000L))
        assertFalse(dedup.shouldDispatch(first, 5000L))
        assertFalse(dedup.shouldDispatch(rapidSameDir, 2000L))
        assertTrue(dedup.shouldDispatch(differentDir, 2200L))
    }

    @Test
    fun truncateSafeDoesNotSplitSurrogatePair() {
        val emojiStr = "😀".repeat(20)
        val truncated = HudFormatter.truncateSafe(emojiStr, 10)
        assertTrue(truncated.endsWith("…"))
        assertFalse(Character.isHighSurrogate(truncated[truncated.length - 2]))
    }
}
