package com.inmohud.bridge

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * v0.6.1: 길안내 알림은 포그라운드 서비스 알림과 HUD 알림을 하나로 합쳐 단일 ID([NavNotificationPlan.NAV_NOTIFICATION_ID])로 갱신한다.
 * '안내 종료' 액션은 이 알림에 항상 붙는다. 외부 지도 브리지·HUD 테스트는 별도 ID를 쓴다.
 */
object HudNotificationPublisher {
    private const val CHANNEL_NAME = "INMO GO3 길안내 HUD"

    private const val REQUEST_STOP_NAVIGATION = 3001
    private const val REQUEST_OPEN_APP = 3002

    /** 길안내 알림 ID (서비스의 startForeground에도 같은 ID 사용) */
    const val NAV_NOTIFICATION_ID = NavNotificationPlan.NAV_NOTIFICATION_ID

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // v0.6.0까지의 'GPS 백그라운드 유지' 채널은 더 이상 쓰지 않으므로 제거
        if (manager.getNotificationChannel(NavNotificationPlan.LEGACY_SERVICE_CHANNEL_ID) != null) {
            manager.deleteNotificationChannel(NavNotificationPlan.LEGACY_SERVICE_CHANNEL_ID)
        }
        val existing = manager.getNotificationChannel(NavNotificationPlan.CHANNEL_ID)
        // 중요도는 안경 화면 깨움을 위해 DEFAULT 이상이어야 함: 낮게 만들어진 채널은 삭제 후 재생성
        if (existing != null && existing.importance < NavNotificationPlan.MIN_CHANNEL_IMPORTANCE) {
            manager.deleteNotificationChannel(NavNotificationPlan.CHANNEL_ID)
        }
        if (manager.getNotificationChannel(NavNotificationPlan.CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                NavNotificationPlan.CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "TMAP/카카오맵 턴바이턴 및 정제된 길안내 문구/지도를 전달합니다."
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    /** 스펙을 실제 Notification으로 만든다. startForeground() 첫 알림과 이후 갱신이 같은 경로를 쓴다. */
    fun build(context: Context, spec: NavNotificationSpec, mapBitmap: Bitmap? = null): Notification {
        ensureChannel(context)
        val builder = NotificationCompat.Builder(context, spec.channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle(spec.title)
            .setContentText(spec.text)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setSilent(true)
            .setOnlyAlertOnce(spec.onlyAlertOnce)
            .setWhen(spec.whenMs)
            .setShowWhen(true)
            .setOngoing(spec.ongoing)
            .setAutoCancel(!spec.ongoing)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (spec.stopActionLabel != null) {
            val stopPending = PendingIntent.getService(
                context,
                REQUEST_STOP_NAVIGATION,
                Intent(context, TmapNavigationService::class.java).apply {
                    action = TmapNavigationService.ACTION_STOP_NAVIGATION
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val openPending = PendingIntent.getActivity(
                context,
                REQUEST_OPEN_APP,
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setContentIntent(openPending)
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, spec.stopActionLabel, stopPending)
        }

        if (mapBitmap != null) {
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(mapBitmap)
                    .setBigContentTitle(spec.title)
                    .setSummaryText(spec.text.ifBlank { null })
            )
        } else if (spec.bigText != null) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(spec.bigText))
        }
        return builder.build()
    }

    /** startForeground()에 넘길 첫 길안내 알림 ('GPS 길안내 추적 중' 문구 없이 실제 안내 텍스트) */
    fun buildNavNotification(context: Context, message: HudMessage, mapBitmap: Bitmap? = null): Notification =
        build(context, NavNotificationPlan.active(message, System.currentTimeMillis()), mapBitmap)

    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    private fun notify(context: Context, spec: NavNotificationSpec, bitmap: Bitmap?): Boolean {
        if (!canNotify(context)) return false
        return try {
            NotificationManagerCompat.from(context).notify(spec.notificationId, build(context, spec, bitmap))
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * 길안내 알림 갱신(같은 ID). 안내가 이미 끝났다면(늦게 도착한 지도 비트맵 등) 알림을 되살리지 않는다.
     */
    fun publishNav(context: Context, message: HudMessage, mapBitmap: Bitmap? = null): Boolean {
        if (!TmapNavSession.navigating) return false
        return notify(context, NavNotificationPlan.active(message, System.currentTimeMillis()), mapBitmap)
    }

    /** 도착 등 종료 후 남기는 마지막 알림(같은 ID, 종료 버튼 없음) */
    fun publishFinal(context: Context, message: HudMessage): Boolean =
        notify(context, NavNotificationPlan.finished(message, System.currentTimeMillis()), null)

    fun cancelNav(context: Context) {
        NotificationManagerCompat.from(context).cancel(NavNotificationPlan.NAV_NOTIFICATION_ID)
    }

    /** 외부 지도 알림 브리지 / HUD 테스트: 길안내 알림과 분리된 ID */
    fun publish(context: Context, message: HudMessage, mapBitmap: Bitmap? = null): Boolean =
        notify(context, NavNotificationPlan.external(message, System.currentTimeMillis()), mapBitmap)
}
