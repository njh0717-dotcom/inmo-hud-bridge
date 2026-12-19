package com.inmohud.bridge

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.CopyOnWriteArrayList

object TmapNavSession {
    @Volatile
    var activeRoute: TmapPedestrianRoute? = null

    @Volatile
    var latestStatus: String = "안내 대기 중 (목적지를 검색해 선택하세요)"

    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()

    fun updateStatus(text: String) {
        latestStatus = text
        listeners.forEach { it.invoke(text) }
    }

    fun addListener(listener: (String) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (String) -> Unit) {
        listeners.remove(listener)
    }
}

class TmapNavigationService : Service(), LocationListener {

    private var locationManager: LocationManager? = null
    private var engine: TmapNavEngine? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopNavigation("사용자가 도보 안내를 종료했습니다.")
            return START_NOT_STICKY
        }

        val route = TmapNavSession.activeRoute

        // Android 14+: location FGS는 위치 권한 없이 시작하면 SecurityException -> 사전 확인
        if (!hasLocationPermission()) {
            TmapNavSession.activeRoute = null
            TmapNavSession.updateStatus("위치 권한이 없어 안내를 시작하지 못했습니다.")
            stopSelf()
            return START_NOT_STICKY
        }

        // startForegroundService() 호출 후 5초 내 startForeground()를 반드시 호출해야 하므로 route 검사보다 먼저 수행
        val fgNotification = HudNotificationPublisher.buildServiceKeepAliveNotification(this, route?.destinationName ?: "도보 안내")
        try {
            ServiceCompat.startForeground(
                this,
                HudNotificationPublisher.SERVICE_NOTIFICATION_ID,
                fgNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } catch (e: Exception) {
            InspectorLogStore.appendSimple("포그라운드 서비스 시작 실패: ${e.javaClass.simpleName}")
            TmapNavSession.activeRoute = null
            stopSelf()
            return START_NOT_STICKY
        }

        if (route == null) {
            stopNavigation("활성 경로가 없어 안내를 종료했습니다.")
            return START_NOT_STICKY
        }

        val navEngine = TmapNavEngine(route)
        engine = navEngine

        val startMsg = navEngine.buildStartMessage()
        HudNotificationPublisher.publish(this, startMsg)
        InspectorLogStore.appendSimple("TMAP 시작 -> ${startMsg.combined}")
        TmapNavSession.updateStatus("안내 중: ${route.destinationName} (${TmapNavEngine.formatMeters(route.totalDistanceMeters)})")

        startLocationTracking()
        return START_NOT_STICKY
    }

    private fun hasLocationPermission(): Boolean {
        val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return hasFine || hasCoarse
    }

    private fun startLocationTracking() {
        if (!hasLocationPermission()) {
            stopNavigation("위치 권한이 없어 안내를 종료했습니다.")
            return
        }

        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        locationManager = lm
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 3f, this)
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 4000L, 5f, this)
            }
        } catch (e: SecurityException) {
            stopNavigation("위치 권한 오류로 안내를 종료했습니다.")
        } catch (e: Exception) {
            InspectorLogStore.appendSimple("GPS 추적 오류: ${e.message}")
        }
    }

    override fun onLocationChanged(location: Location) {
        val currentEngine = engine ?: return
        val tick = currentEngine.onLocationUpdate(location.latitude, location.longitude)
        TmapNavSession.updateStatus(tick.statusText)

        if (tick.hudMessage != null) {
            HudNotificationPublisher.publish(this, tick.hudMessage)
            InspectorLogStore.appendSimple("TMAP HUD -> ${tick.hudMessage.combined}")
        }

        if (tick.arrived) {
            stopNavigation("목적지 도착으로 도보 안내가 종료되었습니다.")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    private fun stopNavigation(reason: String) {
        try {
            locationManager?.removeUpdates(this)
        } catch (_: Exception) {
        }
        engine = null
        TmapNavSession.activeRoute = null
        TmapNavSession.updateStatus(reason)
        InspectorLogStore.appendSimple("TMAP 종료: $reason")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        try {
            locationManager?.removeUpdates(this)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.inmohud.bridge.ACTION_START_TMAP"
        const val ACTION_STOP = "com.inmohud.bridge.ACTION_STOP_TMAP"
    }
}
