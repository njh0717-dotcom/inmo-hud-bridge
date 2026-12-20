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

object HudNotificationPublisher {
    private const val CHANNEL_ID = "inmo_hud_nav_channel"
    private const val CHANNEL_NAME = "INMO GO3 길안내 HUD"
    private const val SERVICE_CHANNEL_ID = "tmap_service_status_channel"
    private const val SERVICE_CHANNEL_NAME = "GPS 백그라운드 유지"

    private const val HUD_NOTIFICATION_ID = 1001
    const val SERVICE_NOTIFICATION_ID = 2001
    private const val REQUEST_STOP_NAVIGATION = 3001
    private const val REQUEST_OPEN_APP = 3002

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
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

        if (manager.getNotificationChannel(SERVICE_CHANNEL_ID) == null) {
            val serviceChannel = NotificationChannel(
                SERVICE_CHANNEL_ID,
                SERVICE_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "GPS 백그라운드 유지용 무음 고정 알림"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            manager.createNotificationChannel(serviceChannel)
        }
    }

    fun buildServiceKeepAliveNotification(context: Context, destinationName: String): Notification {
        ensureChannel(context)
        // 알림창을 드래그(확장)하면 보이는 '안내 종료' 액션: GPS·TTS·포그라운드 서비스 즉시 종료
        val stopIntent = Intent(context, TmapNavigationService::class.java).apply {
            action = TmapNavigationService.ACTION_STOP_NAVIGATION
        }
        val stopPending = PendingIntent.getService(
            context,
            REQUEST_STOP_NAVIGATION,
            stopIntent,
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
        return NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle("GPS 길안내 추적 중")
            .setContentText(destinationName)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "안내 종료", stopPending)
            .build()
    }

    fun publish(context: Context, message: HudMessage, mapBitmap: Bitmap? = null): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }

        ensureChannel(context)

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setSilent(true)
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)

        if (mapBitmap != null) {
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(mapBitmap)
                    .setBigContentTitle(message.title)
                    .setSummaryText(message.body.ifBlank { null })
            )
        } else if (message.body.isNotBlank()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
        }

        NotificationManagerCompat.from(context).notify(HUD_NOTIFICATION_ID, builder.build())
        return true
    }
}
