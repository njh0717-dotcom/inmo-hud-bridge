package com.inmohud.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavNotificationPlanTest {

    private val msg = HudMessage(title = "▲ 40m → ▶ 우회전 → ◎도착", body = "수송로 방면")

    @Test
    fun firstForegroundNotificationShowsRealGuidanceNotTrackingText() {
        val spec = NavNotificationPlan.active(msg, 1_000L)
        assertEquals("▲ 40m → ▶ 우회전 → ◎도착", spec.title)
        assertEquals("수송로 방면", spec.text)
        listOf(spec.title, spec.text).forEach { assertFalse(it.contains("GPS 길안내 추적 중")) }
    }

    @Test
    fun everyNavUpdateUsesTheSameSingleId() {
        val ids = listOf(
            NavNotificationPlan.active(msg, 1L).notificationId,
            NavNotificationPlan.active(HudMessage("[이탈] 경로를 벗어났습니다", ""), 2L).notificationId,
            NavNotificationPlan.finished(HudMessage("◎도착", "군산시청"), 3L).notificationId
        )
        assertEquals(1, ids.toSet().size)
        assertEquals(NavNotificationPlan.NAV_NOTIFICATION_ID, ids.first())
        assertEquals(NavNotificationPlan.NAV_NOTIFICATION_ID, HudNotificationPublisher.NAV_NOTIFICATION_ID)
    }

    @Test
    fun externalAndTestNotificationsDoNotOverwriteNavigation() {
        val ext = NavNotificationPlan.external(msg, 1L)
        assertNotEquals(NavNotificationPlan.NAV_NOTIFICATION_ID, ext.notificationId)
        assertNull(ext.stopActionLabel)
        assertFalse(ext.ongoing)
    }

    @Test
    fun activeNotificationAlwaysHasStopActionAndIsOngoing() {
        val spec = NavNotificationPlan.active(msg, 1L)
        assertEquals("안내 종료", spec.stopActionLabel)
        assertTrue(spec.ongoing)
    }

    @Test
    fun finalNotificationKeepsIdButDropsStopActionAndIsDismissable() {
        val spec = NavNotificationPlan.finished(HudMessage("◎도착", "군산시청"), 1L)
        assertNull(spec.stopActionLabel)
        assertFalse(spec.ongoing)
    }

    @Test
    fun glassesWakePolicy() {
        val a = NavNotificationPlan.active(msg, 1_000L)
        val b = NavNotificationPlan.active(msg, 2_500L)
        assertFalse(a.onlyAlertOnce)
        assertEquals(1_000L, a.whenMs)
        assertEquals(2_500L, b.whenMs)
        assertTrue(NavNotificationPlan.MIN_CHANNEL_IMPORTANCE >= 3)
        assertEquals("inmo_hud_nav_channel", a.channelId)
    }

    @Test
    fun blankMessageFallsBackToSafeTitle() {
        val s = NavNotificationPlan.active(HudMessage("", ""), 1L)
        assertEquals(NavNotificationPlan.FALLBACK_TITLE, s.title)
        assertNull(s.bigText)
        val bodyOnly = NavNotificationPlan.active(HudMessage("", "본문만"), 1L)
        assertEquals("본문만", bodyOnly.title)
        assertEquals("", bodyOnly.text)
    }

    @Test
    fun bigTextOnlyWhenBodyPresent() {
        assertEquals("수송로 방면", NavNotificationPlan.active(msg, 1L).bigText)
        assertNull(NavNotificationPlan.active(HudMessage("◎도착", ""), 1L).bigText)
        assertNotEquals(NavNotificationPlan.CHANNEL_ID, NavNotificationPlan.LEGACY_SERVICE_CHANNEL_ID)
    }
}
