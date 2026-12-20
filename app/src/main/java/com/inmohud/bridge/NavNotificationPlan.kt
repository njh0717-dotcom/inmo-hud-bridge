package com.inmohud.bridge

/**
 * v0.6.1 단일 길안내 알림 스펙 (순수 데이터 · 단위 테스트 대상).
 * 포그라운드 서비스 알림('GPS 길안내 추적 중')과 HUD 알림을 하나의 notification ID로 통합한다.
 * 첫 startForeground()부터 실제 길안내 텍스트를 보여 주고, 이후 모든 카운트다운/이탈/도착 갱신도 같은 ID로 덮어쓴다.
 */
data class NavNotificationSpec(
    val notificationId: Int,
    val channelId: String,
    val title: String,
    val text: String,
    /** BigTextStyle 본문 (지도 비트맵이 없을 때만 사용), 본문이 비어 있으면 null */
    val bigText: String?,
    val ongoing: Boolean,
    val onlyAlertOnce: Boolean,
    /** setWhen 값: 갱신마다 새 시각을 넣어 INMO GO3가 새 알림으로 인식해 화면을 깨우게 한다 */
    val whenMs: Long,
    val stopActionLabel: String?
)

object NavNotificationPlan {
    /** 길안내 알림(포그라운드 + HUD) 단일 ID */
    const val NAV_NOTIFICATION_ID = 1001

    /** 외부 지도 브리지/HUD 테스트 알림 전용 ID — 길안내 알림을 덮어쓰지 않도록 분리 */
    const val EXTERNAL_NOTIFICATION_ID = 1003

    const val CHANNEL_ID = "inmo_hud_nav_channel"
    const val LEGACY_SERVICE_CHANNEL_ID = "tmap_service_status_channel"

    /** NotificationManager.IMPORTANCE_DEFAULT (3) — 안경 화면 깨움을 위해 이 값 이상 유지(사운드/진동은 채널에서 끔) */
    const val MIN_CHANNEL_IMPORTANCE = 3

    const val STOP_ACTION_LABEL = "안내 종료"
    const val FALLBACK_TITLE = "길안내를 시작합니다"

    fun active(message: HudMessage, nowMs: Long): NavNotificationSpec =
        build(message, nowMs, NAV_NOTIFICATION_ID, ongoing = true, withStop = true)

    /** 도착처럼 안내가 끝난 뒤 남기는 마지막 알림: 같은 ID, 종료 버튼 없음, 스와이프로 지울 수 있음 */
    fun finished(message: HudMessage, nowMs: Long): NavNotificationSpec =
        build(message, nowMs, NAV_NOTIFICATION_ID, ongoing = false, withStop = false)

    fun external(message: HudMessage, nowMs: Long): NavNotificationSpec =
        build(message, nowMs, EXTERNAL_NOTIFICATION_ID, ongoing = false, withStop = false)

    private fun build(
        message: HudMessage,
        nowMs: Long,
        id: Int,
        ongoing: Boolean,
        withStop: Boolean
    ): NavNotificationSpec {
        val title = message.title.trim().ifBlank { message.body.trim().ifBlank { FALLBACK_TITLE } }
        val text = if (message.title.isBlank()) "" else message.body.trim()
        return NavNotificationSpec(
            notificationId = id,
            channelId = CHANNEL_ID,
            title = title,
            text = text,
            bigText = text.ifBlank { null },
            ongoing = ongoing,
            onlyAlertOnce = false,
            whenMs = nowMs,
            stopActionLabel = if (withStop) STOP_ACTION_LABEL else null
        )
    }
}
