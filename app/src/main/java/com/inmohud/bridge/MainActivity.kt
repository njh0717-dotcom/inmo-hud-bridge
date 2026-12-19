package com.inmohud.bridge

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.inmohud.bridge.databinding.ActivityMainBinding
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity(), LocationListener {

    private lateinit var binding: ActivityMainBinding
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var selectedPoi: TmapPoi? = null
    private var mapLoaded = false
    private var previewLocationManager: LocationManager? = null

    private val navStatusListener: (String) -> Unit = { status ->
        runOnUiThread {
            if (!isDestroyed && !isFinishing) {
                binding.tvNavState.text = status
            }
        }
    }

    private val navLocationListener: (NavLiveUpdate) -> Unit = { update ->
        runOnUiThread {
            if (!isDestroyed && !isFinishing && mapLoaded) {
                evalMapJs("window.updateUserLocation(${update.lat}, ${update.lon}, false);")
                val route = TmapNavSession.activeRoute
                val wp = route?.waypoints?.getOrNull(update.activeWaypointIndex)
                if (wp != null) {
                    val label = JSONObject.quote(wp.customLabel.ifBlank { TmapRouteParser.turnLabel(wp.turnType) })
                    evalMapJs("window.highlightWaypoint(${wp.lat}, ${wp.lon}, $label);")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyEdgeToEdgeInsets()
        HudNotificationPublisher.ensureChannel(this)
        setupMapWebView()
        setupControls()
    }

    private fun applyEdgeToEdgeInsets() {
        val topBasePadding = binding.topBarContainer.paddingTop
        val bottomBasePadding = binding.bottomPanel.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootMain) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            binding.topBarContainer.setPadding(
                binding.topBarContainer.paddingLeft,
                topBasePadding + sysBars.top,
                binding.topBarContainer.paddingRight,
                binding.topBarContainer.paddingBottom
            )
            binding.bottomPanel.setPadding(
                binding.bottomPanel.paddingLeft,
                binding.bottomPanel.paddingTop,
                binding.bottomPanel.paddingRight,
                bottomBasePadding + sysBars.bottom
            )
            insets
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupMapWebView() {
        val webView = binding.mapWebView
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = "InmoHudBridge/0.5.0 (Android)"
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                // 지도 저작권 링크 등이 WebView 안에서 열려 지도 화면이 사라지는 것을 방지
                val uri = request?.url ?: return true
                if (uri.scheme == "https" || uri.scheme == "http") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                    } catch (_: Exception) {
                    }
                }
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                mapLoaded = true
                syncMapWithCurrentState()
            }
        }
        // file:// Referer를 OSM 타일 서버가 차단하므로 https baseURL로 HTML을 직접 로드
        val html = try {
            assets.open("map.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            InspectorLogStore.appendSimple("map.html 로드 실패: ${e.message}")
            null
        }
        if (html != null) {
            webView.loadDataWithBaseURL(
                "https://njh0717-dotcom.github.io/inmo-hud-bridge/",
                html,
                "text/html",
                "UTF-8",
                null
            )
        } else {
            binding.tvNavState.text = "지도 화면을 불러오지 못했습니다."
        }
    }

    override fun onResume() {
        super.onResume()
        syncModeSelection()
        TmapNavSession.addListener(navStatusListener)
        TmapNavSession.addLocationListener(navLocationListener)
        binding.tvNavState.text = TmapNavSession.latestStatus
        binding.mapWebView.onResume()
        startPreviewLocationUpdates()
        if (mapLoaded) {
            syncMapWithCurrentState()
        }
    }

    override fun onPause() {
        binding.mapWebView.onPause()
        stopPreviewLocationUpdates()
        TmapNavSession.removeListener(navStatusListener)
        TmapNavSession.removeLocationListener(navLocationListener)
        super.onPause()
    }

    override fun onDestroy() {
        ioExecutor.shutdownNow()
        mapLoaded = false
        binding.mapWebView.apply {
            stopLoading()
            (parent as? android.view.ViewGroup)?.removeView(this)
            destroy()
        }
        super.onDestroy()
    }

    private fun syncMapWithCurrentState() {
        val loc = getBestLastKnownLocation()
        if (loc != null) {
            evalMapJs("window.updateUserLocation(${loc.latitude}, ${loc.longitude}, false);")
        }
        val activeRoute = TmapNavSession.activeRoute
        if (activeRoute != null) {
            renderRouteOnMap(activeRoute)
        } else {
            val poi = selectedPoi
            if (poi != null) {
                evalMapJs("window.setDestinationPin(${poi.lat}, ${poi.lon}, ${JSONObject.quote(poi.name)});")
            }
        }
    }

    private fun syncModeSelection() {
        when (HudConfig.getRouteMode(this)) {
            RouteMode.TMAP_WALK -> binding.rbTmapWalk.isChecked = true
            RouteMode.KAKAO_WALK -> binding.rbKakaoWalk.isChecked = true
            RouteMode.KAKAO_BIKE -> binding.rbKakaoBike.isChecked = true
            RouteMode.KAKAO_TRANSIT -> binding.rbKakaoTransit.isChecked = true
        }
    }

    private fun setupControls() {
        syncModeSelection()
        binding.rgMode.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbKakaoWalk -> RouteMode.KAKAO_WALK
                R.id.rbKakaoBike -> RouteMode.KAKAO_BIKE
                R.id.rbKakaoTransit -> RouteMode.KAKAO_TRANSIT
                else -> RouteMode.TMAP_WALK
            }
            HudConfig.setRouteMode(this, mode)
        }

        binding.btnOpenSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.etSearchQuery.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                performPoiSearch()
                true
            } else {
                false
            }
        }

        binding.btnSearchPoi.setOnClickListener { performPoiSearch() }
        binding.btnStartTmapNav.setOnClickListener { startNavigation() }

        binding.btnStopTmapNav.setOnClickListener {
            val stopIntent = Intent(this, TmapNavigationService::class.java).apply {
                action = TmapNavigationService.ACTION_STOP
            }
            startService(stopIntent)
            evalMapJs("window.clearRouteOverlay();")
        }

        binding.btnTestHud.setOnClickListener { sendTestHud() }
        binding.btnOpenMapApp.setOnClickListener { openKakaoMapRoute(manual = true) }

        binding.btnCenterMe.setOnClickListener {
            val loc = getBestLastKnownLocation()
            if (loc != null) {
                evalMapJs("window.updateUserLocation(${loc.latitude}, ${loc.longitude}, true);")
            }
            evalMapJs("window.recenterOnUser();")
        }
    }

    private fun sendTestHud() {
        val useOneLine = HudConfig.isOneLineSummaryEnabled(this)
        val useDetail = HudConfig.isDetailTextEnabled(this)
        val useMap = HudConfig.isBigPictureMapEnabled(this)
        val mode = HudConfig.getRouteMode(this)

        val title = if (useOneLine) "▲ 50m → ▶ 우회전 → ◎도착" else "▶ 50m 앞 우회전"
        val body = if (useDetail) "수송로 방면 (테스트 · ${mode.label})" else ""
        val sample = HudMessage(title = title, body = body)

        val loc = getBestLastKnownLocation()
        val lat = loc?.latitude ?: 35.9677
        val lon = loc?.longitude ?: 126.7366

        ioExecutor.execute {
            val bitmap = if (useMap) {
                val kakaoKey = HudConfig.getKakaoRestKey(this)
                val tmapKey = HudConfig.getTmapAppKey(this)
                when {
                    mode.usesKakao && kakaoKey.isNotBlank() -> KakaoApiClient.fetchStaticMapBitmap(kakaoKey, lat, lon)
                    tmapKey.isNotBlank() -> TmapApiClient.fetchStaticMapBitmap(tmapKey, lat, lon)
                    kakaoKey.isNotBlank() -> KakaoApiClient.fetchStaticMapBitmap(kakaoKey, lat, lon)
                    else -> null
                }
            } else {
                null
            }

            val sent = HudNotificationPublisher.publish(this, sample, bitmap)
            runOnUiThread {
                val mapTag = if (bitmap != null) " (지도 포함)" else ""
                val msg = if (sent) "테스트 HUD 알림을 전송했습니다$mapTag." else "설정에서 알림 권한을 먼저 허용해 주세요."
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun performPoiSearch() {
        val mode = HudConfig.getRouteMode(this)
        val keyword = binding.etSearchQuery.text.toString().trim()
        if (keyword.isBlank()) {
            Toast.makeText(this, "목적지 검색어를 입력해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }

        val tmapKey = HudConfig.getTmapAppKey(this)
        val kakaoKey = HudConfig.getKakaoRestKey(this)
        val useKakaoSearch = mode.usesKakao && kakaoKey.isNotBlank()
        if (mode.usesKakao && kakaoKey.isBlank()) {
            Toast.makeText(this, "우측 상단 ⚙ 설정에서 카카오 REST API Key를 먼저 저장해 주세요.", Toast.LENGTH_LONG).show()
            return
        }
        if (!mode.usesKakao && tmapKey.isBlank()) {
            Toast.makeText(this, "우측 상단 ⚙ 설정에서 TMAP App Key를 먼저 저장해 주세요.", Toast.LENGTH_LONG).show()
            return
        }

        binding.tvNavState.text = "'$keyword' 검색 중 (${mode.label})..."
        val lastLoc = getBestLastKnownLocation()

        ioExecutor.execute {
            try {
                val pois = if (useKakaoSearch) {
                    KakaoApiClient.searchPois(kakaoKey, keyword, lastLoc?.latitude, lastLoc?.longitude)
                } else {
                    TmapApiClient.searchPois(tmapKey, keyword, lastLoc?.latitude, lastLoc?.longitude)
                }
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) renderPoiResults(pois)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) {
                        binding.tvNavState.text = "검색 오류: ${e.message}"
                        InspectorLogStore.appendSimple("POI 검색 실패: ${e.message}")
                    }
                }
            }
        }
    }

    private fun renderPoiResults(pois: List<TmapPoi>) {
        binding.layoutPoiResults.removeAllViews()
        if (pois.isEmpty()) {
            binding.scrollPoiResults.visibility = View.GONE
            binding.tvNavState.text = "검색 결과가 없습니다."
            return
        }
        binding.scrollPoiResults.visibility = View.VISIBLE
        binding.tvNavState.text = "검색 결과 ${pois.size}건 — 목적지를 선택하세요."
        pois.forEach { poi ->
            val btn = Button(this).apply {
                text = "${poi.name}\n${poi.address}"
                isAllCaps = false
                textSize = 12f
                setOnClickListener {
                    selectedPoi = poi
                    binding.scrollPoiResults.visibility = View.GONE
                    binding.layoutPoiResults.removeAllViews()
                    binding.tvNavState.text = "선택됨: ${poi.name} (${poi.address})\n'HUD 시작'을 누르세요."
                    evalMapJs("window.setDestinationPin(${poi.lat}, ${poi.lon}, ${JSONObject.quote(poi.name)});")
                }
            }
            binding.layoutPoiResults.addView(btn)
        }
    }

    private fun startNavigation() {
        val mode = HudConfig.getRouteMode(this)
        val dest = selectedPoi
        if (dest == null) {
            Toast.makeText(this, "먼저 목적지를 검색해서 선택해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!hasLocationPermission()) {
            Toast.makeText(this, "우측 상단 ⚙ 설정에서 위치 권한을 먼저 허용해 주세요.", Toast.LENGTH_LONG).show()
            return
        }
        val currentLoc = getBestLastKnownLocation()
        if (currentLoc == null) {
            Toast.makeText(this, "현재 GPS 위치를 가져올 수 없습니다. 야외나 창가에서 GPS를 확인해 주세요.", Toast.LENGTH_LONG).show()
            return
        }

        val tmapKey = HudConfig.getTmapAppKey(this)
        val kakaoKey = HudConfig.getKakaoRestKey(this)
        if (mode.usesKakao && kakaoKey.isBlank()) {
            Toast.makeText(this, "⚙ 설정에서 카카오 REST API Key를 먼저 저장해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!mode.usesKakao && tmapKey.isBlank()) {
            Toast.makeText(this, "⚙ 설정에서 TMAP App Key를 먼저 저장해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }

        binding.tvNavState.text = "'${dest.name}'까지 ${mode.label} 경로 계산 중..."
        ioExecutor.execute {
            try {
                val route = if (mode.usesKakao) {
                    KakaoApiClient.requestRoute(
                        restKey = kakaoKey,
                        mode = mode,
                        startLat = currentLoc.latitude,
                        startLon = currentLoc.longitude,
                        endLat = dest.lat,
                        endLon = dest.lon,
                        destinationName = dest.name
                    )
                } else {
                    TmapApiClient.requestPedestrianRoute(
                        appKey = tmapKey,
                        startLat = currentLoc.latitude,
                        startLon = currentLoc.longitude,
                        endLat = dest.lat,
                        endLon = dest.lon,
                        destinationName = dest.name
                    )
                }
                TmapNavSession.activeRoute = route
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) {
                        renderRouteOnMap(route)
                        val intent = Intent(this, TmapNavigationService::class.java).apply {
                            action = TmapNavigationService.ACTION_START
                        }
                        ContextCompat.startForegroundService(this, intent)
                        if (HudConfig.isAutoOpenMapAppEnabled(this)) {
                            openKakaoMapRoute(manual = false)
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) {
                        binding.tvNavState.text = "경로 계산 실패: ${e.message}"
                        InspectorLogStore.appendSimple("경로 요청 실패: ${e.message}")
                    }
                }
            }
        }
    }

    /**
     * 카카오맵 앱(미설치 시 모바일 웹)으로 현재 모드 길찾기를 연다.
     * 목적지: 선택된 POI 우선, 없으면 안내 중 경로의 마지막 지점.
     */
    private fun openKakaoMapRoute(manual: Boolean) {
        val mode = HudConfig.getRouteMode(this)
        val poi = selectedPoi
        val route = TmapNavSession.activeRoute
        val lastWp = route?.waypoints?.lastOrNull()
        val endLat = poi?.lat ?: lastWp?.lat
        val endLon = poi?.lon ?: lastWp?.lon
        if (endLat == null || endLon == null) {
            if (manual) {
                Toast.makeText(this, "먼저 목적지를 선택하거나 안내를 시작해 주세요.", Toast.LENGTH_SHORT).show()
            }
            return
        }
        val loc = getBestLastKnownLocation()
        val ok = ExternalMapLauncher.launchKakaoRoute(
            context = this,
            startLat = loc?.latitude,
            startLon = loc?.longitude,
            endLat = endLat,
            endLon = endLon,
            mode = mode
        )
        if (!ok) {
            Toast.makeText(this, "카카오맵을 열 수 없습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun renderRouteOnMap(route: TmapPedestrianRoute) {
        if (!mapLoaded) return
        val pathArr = JSONArray()
        route.routePath.forEach { pt ->
            pathArr.put(JSONArray().apply {
                put(pt.lat)
                put(pt.lon)
            })
        }
        val wpArr = JSONArray()
        route.waypoints.forEach { wp ->
            wpArr.put(JSONObject().apply {
                put("lat", wp.lat)
                put("lon", wp.lon)
                put("label", wp.customLabel.ifBlank { TmapRouteParser.turnLabel(wp.turnType) })
            })
        }
        val destQuoted = JSONObject.quote(route.destinationName)
        evalMapJs("window.setRouteOverlay($pathArr, $wpArr, $destQuoted);")
    }

    private fun evalMapJs(script: String) {
        if (!mapLoaded || isDestroyed || isFinishing) return
        binding.mapWebView.evaluateJavascript(script, null)
    }

    private fun startPreviewLocationUpdates() {
        if (!hasLocationPermission()) return
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        previewLocationManager = lm
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 3000L, 4f, this)
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 8f, this)
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    private fun stopPreviewLocationUpdates() {
        try {
            previewLocationManager?.removeUpdates(this)
        } catch (_: Exception) {
        }
    }

    override fun onLocationChanged(location: Location) {
        evalMapJs("window.updateUserLocation(${location.latitude}, ${location.longitude}, false);")
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    // API 26~29에서는 아래 두 콜백이 추상 메서드라 미구현 시 AbstractMethodError 위험
    override fun onProviderEnabled(provider: String) {}

    override fun onProviderDisabled(provider: String) {}

    private fun hasLocationPermission(): Boolean {
        val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return hasFine || hasCoarse
    }

    private fun getBestLastKnownLocation(): Location? {
        if (!hasLocationPermission()) return null
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        return providers.mapNotNull { provider ->
            try {
                lm.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            }
        }.maxByOrNull { it.time }
    }
}
