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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

data class NavLiveUpdate(
    val lat: Double,
    val lon: Double,
    val activeWaypointIndex: Int
)

object TmapNavSession {
    @Volatile
    var activeRoute: TmapPedestrianRoute? = null

    @Volatile
    var latestStatus: String = "안내 대기 중 — 위에서 목적지를 검색하세요"

    @Volatile
    var latestLocation: NavLiveUpdate? = null

    /** 안내(서비스) 진행 여부 — MainActivity가 알림창 '안내 종료'와 UI를 동기화하는 데 사용 */
    @Volatile
    var navigating: Boolean = false
        private set

    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()
    private val locationListeners = CopyOnWriteArrayList<(NavLiveUpdate) -> Unit>()
    private val navStateListeners = CopyOnWriteArrayList<(Boolean) -> Unit>()

    fun setNavigating(active: Boolean) {
        if (navigating == active) return
        navigating = active
        navStateListeners.forEach { it.invoke(active) }
    }

    fun addNavStateListener(listener: (Boolean) -> Unit) {
        navStateListeners.add(listener)
    }

    fun removeNavStateListener(listener: (Boolean) -> Unit) {
        navStateListeners.remove(listener)
    }

    fun updateStatus(text: String) {
        latestStatus = text
        listeners.forEach { it.invoke(text) }
    }

    fun updateLocation(update: NavLiveUpdate) {
        latestLocation = update
        locationListeners.forEach { it.invoke(update) }
    }

    fun addListener(listener: (String) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (String) -> Unit) {
        listeners.remove(listener)
    }

    fun addLocationListener(listener: (NavLiveUpdate) -> Unit) {
        locationListeners.add(listener)
    }

    fun removeLocationListener(listener: (NavLiveUpdate) -> Unit) {
        locationListeners.remove(listener)
    }
}

class TmapNavigationService : Service(), LocationListener {

    private var locationManager: LocationManager? = null
    private var engine: TmapNavEngine? = null
    private var tracker: GuidanceTracker? = null
    private var voice: VoiceGuide? = null
    private var activeMode: RouteMode = RouteMode.TMAP_WALK
    private val mapExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val finishRunnable = Runnable { finishService() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 알림창 '안내 종료' 버튼/메인 종료 버튼: GPS·TTS·포그라운드 서비스를 즉시 종료
        if (intent?.action == ACTION_STOP_NAVIGATION) {
            stopNavigation("사용자가 안내를 종료했습니다.")
            return START_NOT_STICKY
        }

        val route = TmapNavSession.activeRoute

        if (!hasLocationPermission()) {
            stopSelf()
            return START_NOT_STICKY
        }

        val options = HudDisplayOptions(
            oneLineSummary = HudConfig.isOneLineSummaryEnabled(this),
            detailText = HudConfig.isDetailTextEnabled(this),
            bigPictureMap = HudConfig.isBigPictureMapEnabled(this)
        )
        // v0.6.0: 알림 타이밍은 GuidanceTracker(적응형 카운트다운/적극 모드), 통과·도착 진행은 엔진
        val navEngine = route?.let {
            TmapNavEngine(
                it,
                displayOptions = options,
                profile = GuidancePolicy.engineProfile(it.mode),
                emitStepAlerts = false
            )
        }

        // v0.6.1: 'GPS 길안내 추적 중' 대신 실제 첫 길안내 텍스트를 단일 알림(ID 1001)으로 즉시 표시
        val startMsg = navEngine?.buildStartMessage() ?: HudMessage(title = "안내를 종료합니다", body = "")
        val fgNotification = HudNotificationPublisher.buildNavNotification(this, startMsg)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    HudNotificationPublisher.NAV_NOTIFICATION_ID,
                    fgNotification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(HudNotificationPublisher.NAV_NOTIFICATION_ID, fgNotification)
            }
        } catch (e: SecurityException) {
            InspectorLogStore.appendSimple("포그라운드 위치 서비스 권한 오류: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }

        if (route == null || navEngine == null) {
            stopNavigation("경로 데이터가 없어 안내를 종료했습니다.")
            return START_NOT_STICKY
        }

        activeMode = route.mode
        engine = navEngine
        val refreshMode = HudConfig.getRefreshMode(this)
        tracker = GuidanceTracker(
            route = route,
            engine = navEngine,
            aggressive = refreshMode == HudRefreshMode.AGGRESSIVE,
            detailText = options.detailText
        )
        voice?.shutdown()
        voice = if (HudConfig.isTtsEnabled(this)) VoiceGuide(this) else null
        mainHandler.removeCallbacks(finishRunnable)

        // 알림 갱신 가드(navigating)가 켜진 뒤 지도 비트맵 첨부 갱신을 보낸다(같은 ID)
        TmapNavSession.setNavigating(true)
        val firstWp = route.waypoints.firstOrNull()
        if (options.bigPictureMap) {
            dispatchHudWithOptionalMap(startMsg, firstWp?.lat, firstWp?.lon, true)
        }
        InspectorLogStore.appendSimple(
            "${route.mode.label} 시작 (${refreshMode.label}, TTS ${if (voice != null) "ON" else "OFF"}) -> ${startMsg.combined}"
        )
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
        val now = System.currentTimeMillis()
        val tick = currentEngine.onLocationUpdate(location.latitude, location.longitude, now)
        TmapNavSession.updateStatus(tick.statusText)
        TmapNavSession.updateLocation(NavLiveUpdate(location.latitude, location.longitude, tick.activeWaypointIndex))

        if (tick.arrived) {
            val arrivalMsg = tick.hudMessage ?: HudMessage(title = "◎도착", body = "")
            InspectorLogStore.appendSimple("${activeMode.label} HUD -> ${arrivalMsg.combined}")
            voice?.speak(GuidancePhrases.ARRIVAL, urgent = true, nowMs = now)
            // 도착 음성이 끝날 시간을 준 뒤 TTS/서비스를 해제하고, 도착 알림은 같은 ID로 남긴다
            stopNavigation(
                "목적지 도착으로 안내가 종료되었습니다.",
                speechGraceMs = ARRIVAL_SPEECH_GRACE_MS,
                finalMessage = arrivalMsg
            )
            return
        }

        val accuracy = if (location.hasAccuracy()) location.accuracy else null
        val out = tracker?.onFix(location.latitude, location.longitude, now, tick.activeWaypointIndex, accuracy)
            ?: return
        if (out.hud != null) {
            dispatchHud(out.hud, location.latitude, location.longitude)
        }
        if (out.speech != null) {
            voice?.speak(out.speech, urgent = out.urgentSpeech, nowMs = now)
        }
    }

    private fun dispatchHud(message: HudMessage, lat: Double, lon: Double) {
        val useMap = HudConfig.isBigPictureMapEnabled(this)
        dispatchHudWithOptionalMap(message, lat, lon, useMap)
        InspectorLogStore.appendSimple("${activeMode.label} HUD -> ${message.combined}")
    }

    private fun dispatchHudWithOptionalMap(
        message: HudMessage,
        lat: Double?,
        lon: Double?,
        includeMap: Boolean
    ) {
        if (!includeMap || lat == null || lon == null || mapExecutor.isShutdown) {
            HudNotificationPublisher.publishNav(this, message, null)
            return
        }

        try {
            mapExecutor.execute {
                val bitmap = try {
                    val kakaoKey = HudConfig.getKakaoRestKey(this)
                    val tmapKey = HudConfig.getTmapAppKey(this)
                    when {
                        activeMode.usesKakao && kakaoKey.isNotBlank() ->
                            KakaoApiClient.fetchStaticMapBitmap(kakaoKey, lat, lon)
                        tmapKey.isNotBlank() ->
                            TmapApiClient.fetchStaticMapBitmap(tmapKey, lat, lon)
                        kakaoKey.isNotBlank() ->
                            KakaoApiClient.fetchStaticMapBitmap(kakaoKey, lat, lon)
                        else -> null
                    }
                } catch (_: Exception) {
                    null
                }
                HudNotificationPublisher.publishNav(this, message, bitmap)
            }
        } catch (_: RejectedExecutionException) {
            HudNotificationPublisher.publishNav(this, message, null)
        }
    }

    private fun hasLocationPermission(): Boolean {
        val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return hasFine || hasCoarse
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    // API 26~29에서는 아래 두 콜백이 추상 메서드라 미구현 시 AbstractMethodError 위험
    override fun onProviderEnabled(provider: String) {}

    override fun onProviderDisabled(provider: String) {}

    /**
     * GPS 해제 + 상태 동기화는 즉시 수행. speechGraceMs > 0이면 마지막 음성(도착)이 끝나도록
     * TTS 해제·서비스 종료만 지연한다. 사용자가 종료하면 지연 중이어도 즉시 종료한다.
     */
    private fun stopNavigation(reason: String, speechGraceMs: Long = 0L, finalMessage: HudMessage? = null) {
        try {
            locationManager?.removeUpdates(this)
        } catch (_: Exception) {
        }
        locationManager = null
        engine = null
        tracker = null
        TmapNavSession.activeRoute = null
        TmapNavSession.setNavigating(false)
        TmapNavSession.updateStatus(reason)
        InspectorLogStore.appendSimple("안내 종료: $reason")
        if (finalMessage != null) {
            // 도착: 알림은 남기되 포그라운드에서는 분리하고, 같은 ID로 종료 버튼 없는 마지막 알림으로 교체
            stopForeground(STOP_FOREGROUND_DETACH)
            HudNotificationPublisher.publishFinal(this, finalMessage)
        } else {
            stopForeground(STOP_FOREGROUND_REMOVE)
            HudNotificationPublisher.cancelNav(this)
        }

        mainHandler.removeCallbacks(finishRunnable)
        if (speechGraceMs > 0L) {
            mainHandler.postDelayed(finishRunnable, speechGraceMs)
        } else {
            finishService()
        }
    }

    private fun finishService() {
        mainHandler.removeCallbacks(finishRunnable)
        voice?.shutdown()
        voice = null
        stopSelf()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(finishRunnable)
        try {
            locationManager?.removeUpdates(this)
        } catch (_: Exception) {
        }
        voice?.shutdown()
        voice = null
        TmapNavSession.setNavigating(false)
        mapExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.inmohud.bridge.ACTION_START_TMAP"
        const val ACTION_STOP_NAVIGATION = "com.inmohud.bridge.ACTION_STOP_NAVIGATION"
        private const val ARRIVAL_SPEECH_GRACE_MS = 4_500L
    }
}
