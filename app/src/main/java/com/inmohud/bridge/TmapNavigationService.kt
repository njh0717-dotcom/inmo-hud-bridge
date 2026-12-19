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
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.core.content.ContextCompat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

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
    private var activeMode: RouteMode = RouteMode.TMAP_WALK
    private val mapExecutor = Executors.newSingleThreadExecutor()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val route = TmapNavSession.activeRoute
        val destLabel = route?.destinationName ?: "안내"
        val fgNotification = HudNotificationPublisher.buildServiceKeepAliveNotification(this, destLabel)

        if (!hasLocationPermission()) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    HudNotificationPublisher.SERVICE_NOTIFICATION_ID,
                    fgNotification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(HudNotificationPublisher.SERVICE_NOTIFICATION_ID, fgNotification)
            }
        } catch (e: SecurityException) {
            InspectorLogStore.appendSimple("포그라운드 위치 서비스 권한 오류: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_STOP || route == null) {
            stopNavigation(if (route == null) "경로 데이터가 없어 안내를 종료했습니다." else "사용자가 안내를 종료했습니다.")
            return START_NOT_STICKY
        }

        activeMode = route.mode
        val options = HudDisplayOptions(
            oneLineSummary = HudConfig.isOneLineSummaryEnabled(this),
            detailText = HudConfig.isDetailTextEnabled(this),
            bigPictureMap = HudConfig.isBigPictureMapEnabled(this)
        )
        val navEngine = TmapNavEngine(route, displayOptions = options)
        engine = navEngine

        val startMsg = navEngine.buildStartMessage()
        val firstWp = route.waypoints.firstOrNull()
        dispatchHudWithOptionalMap(startMsg, firstWp?.lat, firstWp?.lon, options.bigPictureMap)
        InspectorLogStore.appendSimple("${route.mode.label} 시작 -> ${startMsg.combined}")
        TmapNavSession.updateStatus("안내 중(${route.mode.label}): ${route.destinationName} (${TmapNavEngine.formatMeters(route.totalDistanceMeters)})")

        startLocationTracking()
        return START_NOT_STICKY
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
            stopNavigation("위치 권한 오류: ${e.message}")
        } catch (e: Exception) {
            InspectorLogStore.appendSimple("GPS 추적 오류: ${e.message}")
        }
    }

    override fun onLocationChanged(location: Location) {
        val currentEngine = engine ?: return
        val tick = currentEngine.onLocationUpdate(location.latitude, location.longitude)
        TmapNavSession.updateStatus(tick.statusText)

        if (tick.hudMessage != null) {
            val useMap = HudConfig.isBigPictureMapEnabled(this)
            dispatchHudWithOptionalMap(tick.hudMessage, location.latitude, location.longitude, useMap)
            InspectorLogStore.appendSimple("${activeMode.label} HUD -> ${tick.hudMessage.combined}")
        }

        if (tick.arrived) {
            stopNavigation("목적지 도착으로 안내가 종료되었습니다.")
        }
    }

    private fun dispatchHudWithOptionalMap(
        message: HudMessage,
        lat: Double?,
        lon: Double?,
        includeMap: Boolean
    ) {
        if (!includeMap || lat == null || lon == null) {
            HudNotificationPublisher.publish(this, message, null)
            return
        }

        try { mapExecutor.execute {
            val kakaoKey = HudConfig.getKakaoRestKey(this)
            val tmapKey = HudConfig.getTmapAppKey(this)
            val bitmap = try { when {
                activeMode.usesKakao && kakaoKey.isNotBlank() ->
                    KakaoApiClient.fetchStaticMapBitmap(kakaoKey, lat, lon)
                tmapKey.isNotBlank() ->
                    TmapApiClient.fetchStaticMapBitmap(tmapKey, lat, lon)
                kakaoKey.isNotBlank() ->
                    KakaoApiClient.fetchStaticMapBitmap(kakaoKey, lat, lon)
                else -> null
            } } catch (_: Throwable) { null }
            if (!mapExecutor.isShutdown) HudNotificationPublisher.publish(this, message, bitmap)
        } } catch (_: java.util.concurrent.RejectedExecutionException) {
            HudNotificationPublisher.publish(this, message, null)
        }
    }

    private fun hasLocationPermission(): Boolean {
        val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return hasFine || hasCoarse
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
        InspectorLogStore.appendSimple("안내 종료: $reason")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        try {
            locationManager?.removeUpdates(this)
        } catch (_: Exception) {
        }
        mapExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.inmohud.bridge.ACTION_START_TMAP"
        const val ACTION_STOP = "com.inmohud.bridge.ACTION_STOP_TMAP"
    }
}
