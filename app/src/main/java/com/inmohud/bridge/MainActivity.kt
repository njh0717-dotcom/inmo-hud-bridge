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
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.inmohud.bridge.databinding.ActivityMainBinding
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

class MainActivity : AppCompatActivity(), LocationListener {

    private lateinit var binding: ActivityMainBinding
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var selectedPoi: TmapPoi? = null

    /** 경로 탐색 완료(안내 시작 전) 미리보기 경로 */
    private var previewRoute: TmapPedestrianRoute? = null
    private var previewAtMs: Long = 0L
    private var routeRequestSeq = 0

    private var mapLoaded = false
    /** 마지막으로 WebView에 주입한 카카오 JS 키의 해시(키 자체는 보관/로그하지 않음) — 변경 시에만 리로드 */
    private var loadedKeyHash: Int? = null
    private var engineToastShown = false
    private var previewLocationManager: LocationManager? = null
    private var lastNavigating = false

    /** 지도 탭 후보(확정 전). 확정 버튼을 누르기 전에는 진행 중 경로/목적지를 바꾸지 않는다. */
    private data class TapCandidate(val lat: Double, val lon: Double, val place: TappedPlace?)

    private var pendingTap: TapCandidate? = null
    private var tapSeq = 0

    private val modeChips by lazy {
        mapOf(
            RouteMode.TMAP_WALK to binding.chipTmapWalk,
            RouteMode.KAKAO_WALK to binding.chipKakaoWalk,
            RouteMode.KAKAO_BIKE to binding.chipKakaoBike,
            RouteMode.KAKAO_TRANSIT to binding.chipKakaoTransit
        )
    }

    private val navStatusListener: (String) -> Unit = { status ->
        runOnUiThread {
            if (!isDestroyed && !isFinishing) {
                binding.tvNavState.text = status
            }
        }
    }

    private val navLocationListener: (NavLiveUpdate) -> Unit = { update ->
        runOnUiThread {
            if (!isDestroyed && !isFinishing) {
                val route = TmapNavSession.activeRoute
                val wp = route?.waypoints?.getOrNull(update.activeWaypointIndex)
                if (wp != null) {
                    val label = wp.customLabel.ifBlank { TmapRouteParser.turnLabel(wp.turnType) }
                    val meters = TmapNavEngine.haversineMeters(update.lat, update.lon, wp.lat, wp.lon).toInt()
                    binding.tvNextTurn.text = EtaFormatter.formatNextTurnBanner(label, meters)
                }
                if (mapLoaded) {
                    evalMapJs("window.updateUserLocation(${update.lat}, ${update.lon}, false);")
                    if (wp != null) {
                        val label = JSONObject.quote(wp.customLabel.ifBlank { TmapRouteParser.turnLabel(wp.turnType) })
                        evalMapJs("window.highlightWaypoint(${wp.lat}, ${wp.lon}, $label);")
                    }
                }
            }
        }
    }

    /** 알림창 '안내 종료'·도착·메인 종료 버튼 모두 이 리스너로 UI를 동기화한다. */
    private val navStateListener: (Boolean) -> Unit = { active ->
        runOnUiThread {
            if (!isDestroyed && !isFinishing) {
                lastNavigating = active
                if (active) clearPendingTap()
                if (!active) {
                    previewRoute = null
                    evalMapJs("window.clearRouteOverlay();")
                }
                renderBottomCard()
            }
        }
    }

    /** 지도 WebView → 앱: 사용 중인 지도 엔진(카카오/MapLibre) 통지. 입력은 화이트리스트로 검증. */
    private inner class MapBridge {
        @JavascriptInterface
        fun onMapTap(lat: Double, lon: Double) {
            onMapTapped(lat, lon)
        }

        @JavascriptInterface
        fun onMapEngine(engine: String?, reason: String?) {
            val e = engine.orEmpty().take(12)
            val r = reason.orEmpty().take(32).filter { it.isLetterOrDigit() || it == '-' }
            if (e != "kakao" && e != "maplibre" && e != "none") return
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                InspectorLogStore.appendSimple("지도 엔진: $e ($r)")
                if (e != "kakao" && r != "no-key" && !engineToastShown) {
                    engineToastShown = true
                    Toast.makeText(
                        this@MainActivity,
                        "카카오맵을 불러오지 못해 OpenFreeMap으로 전환했습니다. (JavaScript 키·Web 도메인 등록 확인)",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    /** 지도 WebView → 앱: 사용자가 지도를 탭한 좌표. 숫자 범위만 검증하고 UI 스레드에서 처리한다. */
    private fun onMapTapped(lat: Double, lon: Double) {
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return
        runOnUiThread {
            if (!isDestroyed && !isFinishing) handleMapTap(lat, lon)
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
        renderBottomCard()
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
            userAgentString = "InmoHudBridge/0.6.1 (Android)"
        }
        webView.addJavascriptInterface(MapBridge(), "InmoBridge")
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
        loadMapIfNeeded()
    }

    /**
     * 카카오 JS 키가 바뀌었거나 아직 로드하지 않은 경우에만 WebView를 (다시) 로드한다.
     * 화면 회전(configChanges 처리)·설정 다녀오기·재진입에서는 리로드하지 않는다.
     */
    private fun loadMapIfNeeded() {
        val key = HudConfig.getKakaoJsKey(this)
        val hash = key.hashCode()
        if (loadedKeyHash == hash) return

        val html = try {
            assets.open("map.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            InspectorLogStore.appendSimple("map.html 로드 실패: ${e.message}")
            null
        }
        if (html == null) {
            binding.tvNavState.text = "지도 화면을 불러오지 못했습니다."
            return
        }
        loadedKeyHash = hash
        mapLoaded = false
        engineToastShown = false
        // https baseURL: 카카오 Web 도메인 검증 + 타일 서버 Referer 요건 충족
        binding.mapWebView.loadDataWithBaseURL(
            MapHtmlBuilder.BASE_URL,
            MapHtmlBuilder.inject(html, key),
            "text/html",
            "UTF-8",
            null
        )
    }

    override fun onResume() {
        super.onResume()
        syncModeSelection()
        TmapNavSession.addListener(navStatusListener)
        TmapNavSession.addLocationListener(navLocationListener)
        TmapNavSession.addNavStateListener(navStateListener)
        binding.tvNavState.text = TmapNavSession.latestStatus
        binding.mapWebView.onResume()
        // 백그라운드(알림창 '안내 종료' 등)에서 안내가 끝난 경우 오래된 경로 표시를 정리
        val nav = TmapNavSession.navigating
        if (lastNavigating && !nav) {
            previewRoute = null
            evalMapJs("window.clearRouteOverlay();")
        }
        lastNavigating = nav
        loadMapIfNeeded()
        startPreviewLocationUpdates()
        if (mapLoaded) {
            syncMapWithCurrentState()
        }
        renderBottomCard()
    }

    override fun onPause() {
        binding.mapWebView.onPause()
        stopPreviewLocationUpdates()
        TmapNavSession.removeListener(navStatusListener)
        TmapNavSession.removeLocationListener(navLocationListener)
        TmapNavSession.removeNavStateListener(navStateListener)
        super.onPause()
    }

    override fun onDestroy() {
        ioExecutor.shutdownNow()
        mapLoaded = false
        binding.mapWebView.apply {
            stopLoading()
            removeJavascriptInterface("InmoBridge")
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        }
        super.onDestroy()
    }

    private fun syncMapWithCurrentState() {
        val loc = getBestLastKnownLocation()
        if (loc != null) {
            evalMapJs("window.updateUserLocation(${loc.latitude}, ${loc.longitude}, false);")
        }
        val route = TmapNavSession.activeRoute ?: previewRoute
        if (route != null) {
            renderRouteOnMap(route)
        } else {
            val poi = selectedPoi
            if (poi != null) {
                evalMapJs("window.setDestinationPin(${poi.lat}, ${poi.lon}, ${JSONObject.quote(poi.name)});")
            }
        }
        pendingTap?.let { evalMapJs("window.setTempPin(${it.lat}, ${it.lon});") }
    }

    private fun syncModeSelection() {
        val current = HudConfig.getRouteMode(this)
        modeChips.forEach { (mode, chip) -> chip.isSelected = (mode == current) }
    }

    private fun onModeSelected(mode: RouteMode) {
        if (HudConfig.getRouteMode(this) == mode) return
        HudConfig.setRouteMode(this, mode)
        syncModeSelection()
        val poi = selectedPoi
        if (poi != null && !TmapNavSession.navigating) {
            // 이동수단이 바뀌면 같은 목적지로 경로를 다시 계산해 소요시간을 갱신
            previewRoute = null
            evalMapJs("window.clearRouteOverlay();")
            evalMapJs("window.setDestinationPin(${poi.lat}, ${poi.lon}, ${JSONObject.quote(poi.name)});")
            renderBottomCard()
            requestRoute(poi, startNav = false)
        }
    }

    private fun setupControls() {
        syncModeSelection()
        modeChips.forEach { (mode, chip) -> chip.setOnClickListener { onModeSelected(mode) } }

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
                action = TmapNavigationService.ACTION_STOP_NAVIGATION
            }
            startService(stopIntent)
        }

        binding.btnOpenMapApp.setOnClickListener { openKakaoMapRoute(manual = true) }
        binding.btnTapRoute.setOnClickListener { confirmTapDestination() }
        binding.btnTapCancel.setOnClickListener {
            clearPendingTap()
            renderBottomCard()
        }

        binding.btnCenterMe.setOnClickListener {
            val loc = getBestLastKnownLocation()
            if (loc != null) {
                evalMapJs("window.updateUserLocation(${loc.latitude}, ${loc.longitude}, true);")
            }
            evalMapJs("window.recenterOnUser();")
        }
    }

    /** 하단 바텀 카드: 대기(요약 + 시작/지도앱) · 안내 중(요약 + 다음 회전 배너 + 종료) */
    private fun renderBottomCard() {
        val nav = TmapNavSession.navigating

        // 지도 탭 후보: 장소명(건물명 우선) + 주소 + '여기로 길찾기' (안내 중에는 표시하지 않음)
        val tap = pendingTap
        if (tap != null && !nav) {
            binding.layoutTapCandidate.visibility = View.VISIBLE
            binding.tvTapName.text = tap.place?.name ?: "주소 확인 중..."
            binding.tvTapAddress.text = tap.place?.address ?: ""
            binding.btnTapRoute.isEnabled = tap.place != null
            binding.layoutRouteSummary.visibility = View.GONE
            binding.layoutIdleButtons.visibility = View.GONE
            binding.btnStopTmapNav.visibility = View.GONE
            binding.tvNextTurn.visibility = View.GONE
            return
        }
        binding.layoutTapCandidate.visibility = View.GONE
        val route = if (nav) (TmapNavSession.activeRoute ?: previewRoute) else previewRoute

        if (route != null) {
            binding.layoutRouteSummary.visibility = View.VISIBLE
            val now = System.currentTimeMillis()
            if (route.totalTimeSeconds > 0) {
                binding.tvEta.text = EtaFormatter.formatDuration(route.totalTimeSeconds)
                binding.tvRouteDistance.text = EtaFormatter.formatDistance(route.totalDistanceMeters)
                binding.tvArrivalTime.text = EtaFormatter.formatArrival(now, route.totalTimeSeconds)
                binding.tvRouteDistance.visibility = View.VISIBLE
                binding.tvArrivalTime.visibility = View.VISIBLE
            } else {
                // 대중교통 등 소요시간 미제공: 거리만 강조 표시
                binding.tvEta.text = EtaFormatter.formatDistance(route.totalDistanceMeters)
                binding.tvRouteDistance.visibility = View.GONE
                binding.tvArrivalTime.visibility = View.GONE
            }
        } else {
            binding.layoutRouteSummary.visibility = View.GONE
        }

        binding.layoutIdleButtons.visibility = if (nav) View.GONE else View.VISIBLE
        binding.btnStopTmapNav.visibility = if (nav) View.VISIBLE else View.GONE
        binding.tvNextTurn.visibility = if (nav) View.VISIBLE else View.GONE
        if (nav && binding.tvNextTurn.text.isNullOrBlank()) {
            binding.tvNextTurn.text = "▲ 안내를 시작합니다"
        }
        if (!nav) binding.tvNextTurn.text = ""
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
            Toast.makeText(this, "우측 상단 설정(톱니바퀴)에서 카카오 REST API Key를 먼저 저장해 주세요.", Toast.LENGTH_LONG).show()
            return
        }
        if (!mode.usesKakao && tmapKey.isBlank()) {
            Toast.makeText(this, "우측 상단 설정(톱니바퀴)에서 TMAP App Key를 먼저 저장해 주세요.", Toast.LENGTH_LONG).show()
            return
        }

        binding.tvNavState.text = "'$keyword' 검색 중 (${mode.label})..."
        val lastLoc = getBestLastKnownLocation()

        try {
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
        } catch (_: RejectedExecutionException) {
        }
    }

    /** 검색 결과: 지도 위 플로팅 카드(장소명 굵게 + 도로명 주소 회색), 선택 시 자동 접힘 */
    private fun renderPoiResults(pois: List<TmapPoi>) {
        binding.layoutPoiResults.removeAllViews()
        if (pois.isEmpty()) {
            binding.cardPoiResults.visibility = View.GONE
            binding.tvNavState.text = "검색 결과가 없습니다."
            return
        }
        clearPendingTap()
        renderBottomCard()
        binding.cardPoiResults.visibility = View.VISIBLE
        binding.tvNavState.text = "검색 결과 ${pois.size}건 — 목적지를 선택하세요."
        val maxHeightPx = (260 * resources.displayMetrics.density).toInt()
        binding.scrollPoiResults.layoutParams = binding.scrollPoiResults.layoutParams.apply {
            height = if (pois.size > 4) maxHeightPx else ViewGroup.LayoutParams.WRAP_CONTENT
        }
        val inflater = LayoutInflater.from(this)
        pois.forEach { poi ->
            val row = inflater.inflate(R.layout.item_poi, binding.layoutPoiResults, false)
            row.findViewById<TextView>(R.id.tvPoiName).text = poi.name
            row.findViewById<TextView>(R.id.tvPoiAddress).text = poi.address
            row.setOnClickListener { onPoiSelected(poi) }
            binding.layoutPoiResults.addView(row)
        }
    }

    /**
     * 지도 탭: 임시 핀 + 주소(건물명) 조회 후 하단 카드에 확인 버튼을 보여 준다.
     * 안내 중에는 탭을 무시해 진행 중인 안내가 끊기지 않게 한다.
     */
    private fun handleMapTap(lat: Double, lon: Double) {
        if (TmapNavSession.navigating) {
            Toast.makeText(this, "안내 중에는 지도를 탭해도 목적지가 바뀌지 않습니다. 안내를 종료한 뒤 선택해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        binding.cardPoiResults.visibility = View.GONE
        pendingTap = TapCandidate(lat, lon, null)
        evalMapJs("window.setTempPin($lat, $lon);")
        renderBottomCard()

        val seq = ++tapSeq
        val kakaoKey = HudConfig.getKakaoRestKey(this)
        if (kakaoKey.isBlank()) {
            resolveTap(
                seq,
                KakaoAddressParser.unresolved().copy(address = "설정에서 카카오 REST API Key를 저장하면 주소가 표시됩니다")
            )
            return
        }
        try {
            ioExecutor.execute {
                val place = try {
                    KakaoApiClient.reverseGeocode(kakaoKey, lat, lon)
                } catch (e: Exception) {
                    InspectorLogStore.appendSimple("주소 조회 실패: ${e.message}")
                    KakaoAddressParser.unresolved()
                }
                runOnUiThread { resolveTap(seq, place) }
            }
        } catch (_: RejectedExecutionException) {
        }
    }

    private fun resolveTap(seq: Int, place: TappedPlace) {
        if (isDestroyed || isFinishing || seq != tapSeq) return
        val tap = pendingTap ?: return
        pendingTap = tap.copy(place = place)
        renderBottomCard()
    }

    private fun clearPendingTap() {
        tapSeq++
        if (pendingTap != null) {
            pendingTap = null
            evalMapJs("window.clearTempPin();")
        }
    }

    /** '여기로 길찾기': 후보 지점을 목적지로 확정하고 현재 이동수단으로 경로·ETA를 계산한다. */
    private fun confirmTapDestination() {
        val tap = pendingTap ?: return
        val place = tap.place ?: return
        if (TmapNavSession.navigating) {
            clearPendingTap()
            renderBottomCard()
            return
        }
        clearPendingTap()
        onPoiSelected(TmapPoi(place.name, place.address, tap.lat, tap.lon))
    }

    private fun onPoiSelected(poi: TmapPoi) {
        clearPendingTap()
        selectedPoi = poi
        previewRoute = null
        binding.cardPoiResults.visibility = View.GONE
        binding.layoutPoiResults.removeAllViews()
        binding.tvNavState.text = "선택됨: ${poi.name} (${poi.address})"
        evalMapJs("window.clearRouteOverlay();")
        evalMapJs("window.setDestinationPin(${poi.lat}, ${poi.lon}, ${JSONObject.quote(poi.name)});")
        renderBottomCard()
        requestRoute(poi, startNav = false)
    }

    private fun startNavigation() {
        val dest = selectedPoi
        if (dest == null) {
            Toast.makeText(this, "먼저 목적지를 검색해서 선택해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (TmapNavSession.navigating) return
        val mode = HudConfig.getRouteMode(this)
        val cached = previewRoute
        val fresh = cached != null &&
            cached.mode == mode &&
            cached.destinationName == dest.name &&
            System.currentTimeMillis() - previewAtMs < PREVIEW_MAX_AGE_MS
        if (fresh && cached != null) {
            beginNavigation(cached)
        } else {
            requestRoute(dest, startNav = true)
        }
    }

    /**
     * 현재 위치 → 목적지 경로를 계산한다.
     * startNav=false: 미리보기(요약만, 필수 조건이 없으면 조용히 안내 문구만), true: 계산 후 HUD 안내 시작.
     */
    private fun requestRoute(dest: TmapPoi, startNav: Boolean) {
        val mode = HudConfig.getRouteMode(this)
        val tmapKey = HudConfig.getTmapAppKey(this)
        val kakaoKey = HudConfig.getKakaoRestKey(this)

        fun problem(msg: String) {
            if (startNav) {
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            } else {
                binding.tvNavState.text = "선택됨: ${dest.name} — $msg"
            }
        }

        if (!hasLocationPermission()) {
            problem("설정에서 위치 권한을 먼저 허용해 주세요.")
            return
        }
        val currentLoc = getBestLastKnownLocation()
        if (currentLoc == null) {
            problem("현재 GPS 위치를 가져올 수 없습니다. 야외나 창가에서 GPS를 확인해 주세요.")
            return
        }
        if (mode.usesKakao && kakaoKey.isBlank()) {
            problem("설정에서 카카오 REST API Key를 먼저 저장해 주세요.")
            return
        }
        if (!mode.usesKakao && tmapKey.isBlank()) {
            problem("설정에서 TMAP App Key를 먼저 저장해 주세요.")
            return
        }

        val seq = ++routeRequestSeq
        binding.tvNavState.text = "'${dest.name}'까지 ${mode.label} 경로 계산 중..."
        try {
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
                    runOnUiThread {
                        if (isDestroyed || isFinishing || seq != routeRequestSeq) return@runOnUiThread
                        previewRoute = route
                        previewAtMs = System.currentTimeMillis()
                        renderRouteOnMap(route)
                        renderBottomCard()
                        binding.tvNavState.text = "${dest.name} · ${mode.label}"
                        if (startNav) beginNavigation(route)
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (!isDestroyed && !isFinishing && seq == routeRequestSeq) {
                            binding.tvNavState.text = "경로 계산 실패: ${e.message}"
                            InspectorLogStore.appendSimple("경로 요청 실패: ${e.message}")
                        }
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
        }
    }

    private fun beginNavigation(route: TmapPedestrianRoute) {
        clearPendingTap()
        TmapNavSession.activeRoute = route
        renderRouteOnMap(route)
        val intent = Intent(this, TmapNavigationService::class.java).apply {
            action = TmapNavigationService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
        // 안내 중에는 현재 위치를 따라가도록 지도 추적 재개
        evalMapJs("window.recenterOnUser();")
        if (HudConfig.isAutoOpenMapAppEnabled(this)) {
            openKakaoMapRoute(manual = false)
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

    companion object {
        private const val PREVIEW_MAX_AGE_MS = 120_000L
    }
}
