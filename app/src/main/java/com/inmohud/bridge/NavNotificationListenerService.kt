package com.inmohud.bridge

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class NavNotificationListenerService : NotificationListenerService() {

    @Volatile
    private var deduplicator = HudDeduplicator()

    override fun onListenerConnected() {
        super.onListenerConnected()
        deduplicator = HudDeduplicator(HudConfig.getDebounceMs(this))
        HudNotificationPublisher.ensureChannel(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        try {
            handlePosted(sbn)
        } catch (e: Exception) {
            // 알림 처리 중 예외가 서비스 크래시로 번지지 않도록 차단
        }
    }

    private fun handlePosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return

        // 자기 자신이 재발송한 알림은 무시해 무한 루프 방지
        if (pkg == packageName) return
        if (!HudConfig.isPackageWatched(this, pkg)) return

        val extras = sbn.notification.extras
        val raw = RawNavNotification(
            packageName = pkg,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty(),
            subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty(),
            isOngoing = sbn.isOngoing,
            timestampMs = System.currentTimeMillis()
        )

        if (!HudConfig.isBridgeEnabled(this)) {
            InspectorLogStore.append(raw, "SKIPPED (브리지 비활성화)")
            return
        }

        when (val result = HudFormatter.format(raw)) {
            is FormatResult.Skipped -> {
                InspectorLogStore.append(raw, "SKIPPED (${result.reason})")
            }
            is FormatResult.Ready -> {
                if (!deduplicator.shouldDispatch(result.message, raw.timestampMs)) {
                    InspectorLogStore.append(raw, "DEBOUNCED (${result.message.combined})")
                    return
                }
                val sent = HudNotificationPublisher.publish(this, result.message)
                val status = if (sent) "SENT -> ${result.message.combined}" else "FAILED (POST_NOTIFICATIONS 권한 없음)"
                InspectorLogStore.append(raw, status)
            }
        }
    }
}
