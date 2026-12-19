package com.inmohud.bridge

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.inmohud.bridge.databinding.ActivityMainBinding
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var selectedPoi: TmapPoi? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshStatus() }

    private val logListener: () -> Unit = {
        runOnUiThread {
            if (!isDestroyed && !isFinishing) {
                binding.tvInspectorLog.text = InspectorLogStore.dumpText()
            }
        }
    }

    private val navStatusListener: (String) -> Unit = { status ->
        runOnUiThread {
            if (!isDestroyed && !isFinishing) {
                binding.tvNavState.text = status
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Android 15(targetSdk 35): edge-to-edge 강제 → 시스템 바 인셋만큼 패딩 추가
        val basePad = binding.root.paddingLeft
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(basePad + bars.left, basePad + bars.top, basePad + bars.right, basePad + bars.bottom)
            insets
        }

        HudNotificationPublisher.ensureChannel(this)
        setupControls()
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        InspectorLogStore.addListener(logListener)
        TmapNavSession.addListener(navStatusListener)
        binding.tvInspectorLog.text = InspectorLogStore.dumpText()
        binding.tvNavState.text = TmapNavSession.latestStatus
    }

    override fun onPause() {
        InspectorLogStore.removeListener(logListener)
        TmapNavSession.removeListener(navStatusListener)
        super.onPause()
    }

    override fun onDestroy() {
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun setupControls() {
        binding.etTmapKey.setText(HudConfig.getTmapAppKey(this))
        binding.etKakaoKey.setText(HudConfig.getKakaoRestKey(this))

        binding.btnSaveTmapKey.setOnClickListener {
            HudConfig.setTmapAppKey(this, binding.etTmapKey.text.toString())
            Toast.makeText(this, "TMAP App Key를 저장했습니다.", Toast.LENGTH_SHORT).show()
        }

        binding.btnSaveKakaoKey.setOnClickListener {
            HudConfig.setKakaoRestKey(this, binding.etKakaoKey.text.toString())
            Toast.makeText(this, "카카오 REST API Key를 저장했습니다.", Toast.LENGTH_SHORT).show()
        }

        when (HudConfig.getRouteMode(this)) {
            RouteMode.TMAP_WALK -> binding.rbTmapWalk.isChecked = true
            RouteMode.KAKAO_WALK -> binding.rbKakaoWalk.isChecked = true
            RouteMode.KAKAO_BIKE -> binding.rbKakaoBike.isChecked = true
            RouteMode.KAKAO_TRANSIT -> binding.rbKakaoTransit.isChecked = true
        }
        binding.rgMode.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbKakaoWalk -> RouteMode.KAKAO_WALK
                R.id.rbKakaoBike -> RouteMode.KAKAO_BIKE
                R.id.rbKakaoTransit -> RouteMode.KAKAO_TRANSIT
                else -> RouteMode.TMAP_WALK
            }
            HudConfig.setRouteMode(this, mode)
        }

        binding.switchOneLineSummary.isChecked = HudConfig.isOneLineSummaryEnabled(this)
        binding.switchOneLineSummary.setOnCheckedChangeListener { _, checked ->
            HudConfig.setOneLineSummaryEnabled(this, checked)
        }

        binding.switchDetailText.isChecked = HudConfig.isDetailTextEnabled(this)
        binding.switchDetailText.setOnCheckedChangeListener { _, checked ->
            HudConfig.setDetailTextEnabled(this, checked)
        }

        binding.switchBigPictureMap.isChecked = HudConfig.isBigPictureMapEnabled(this)
        binding.switchBigPictureMap.setOnCheckedChangeListener { _, checked ->
            HudConfig.setBigPictureMapEnabled(this, checked)
        }

        binding.btnLocationPermission.setOnClickListener {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }

        binding.btnPostPermission.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            } else {
                Toast.makeText(this, "Android 12 이하에서는 별도 권한이 필요하지 않습니다.", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnNotificationAccess.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        binding.btnSearchPoi.setOnClickListener { performPoiSearch() }
        binding.btnStartTmapNav.setOnClickListener { startNavigation() }

        binding.btnStopTmapNav.setOnClickListener {
            val stopIntent = Intent(this, TmapNavigationService::class.java).apply {
                action = TmapNavigationService.ACTION_STOP
            }
            startService(stopIntent)
        }

        binding.btnTestHud.setOnClickListener { sendTestHud() }

        binding.switchBridgeEnabled.isChecked = HudConfig.isBridgeEnabled(this)
        binding.switchBridgeEnabled.setOnCheckedChangeListener { _, isChecked ->
            HudConfig.setBridgeEnabled(this, isChecked)
        }

        binding.cbOsmAnd.isChecked = HudConfig.isOsmAndEnabled(this)
        binding.cbOsmAnd.setOnCheckedChangeListener { _, checked -> HudConfig.setOsmAndEnabled(this, checked) }

        binding.cbNaverMap.isChecked = HudConfig.isNaverEnabled(this)
        binding.cbNaverMap.setOnCheckedChangeListener { _, checked -> HudConfig.setNaverEnabled(this, checked) }

        binding.cbKakaoMap.isChecked = HudConfig.isKakaoEnabled(this)
        binding.cbKakaoMap.setOnCheckedChangeListener { _, checked -> HudConfig.setKakaoEnabled(this, checked) }

        binding.cbTmap.isChecked = HudConfig.isTmapEnabled(this)
        binding.cbTmap.setOnCheckedChangeListener { _, checked -> HudConfig.setTmapEnabled(this, checked) }

        binding.btnCopyLog.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("InmoHudLogs", InspectorLogStore.dumpText()))
            Toast.makeText(this, "로그를 클립보드에 복사했습니다.", Toast.LENGTH_SHORT).show()
        }

        binding.btnClearLog.setOnClickListener { InspectorLogStore.clear() }
    }

    private fun sendTestHud() {
        val useOneLine = HudConfig.isOneLineSummaryEnabled(this)
        val useDetail = HudConfig.isDetailTextEnabled(this)
        val useMap = HudConfig.isBigPictureMapEnabled(this)
        val mode = HudConfig.getRouteMode(this)

        val title = if (useOneLine) "▲ 50m → ↱ 우회전 → ◎" else "↱ 50m 앞 우회전"
        val body = if (useDetail) "수송로 방면 (테스트 · ${mode.label})" else ""
        val sample = HudMessage(title = title, body = body)

        val loc = getBestLastKnownLocation()
        val lat = loc?.latitude ?: 35.9677
        val lon = loc?.longitude ?: 126.7366

        ioExecutor.execute {
            val bitmap = if (useMap) { try {
                val kakaoKey = HudConfig.getKakaoRestKey(this)
                val tmapKey = HudConfig.getTmapAppKey(this)
                when {
                    mode.usesKakao && kakaoKey.isNotBlank() -> KakaoApiClient.fetchStaticMapBitmap(kakaoKey, lat, lon)
                    tmapKey.isNotBlank() -> TmapApiClient.fetchStaticMapBitmap(tmapKey, lat, lon)
                    kakaoKey.isNotBlank() -> KakaoApiClient.fetchStaticMapBitmap(kakaoKey, lat, lon)
                    else -> null
                }
            } catch (_: Throwable) { null } } else {
                null
            }

            val sent = HudNotificationPublisher.publish(this, sample, bitmap)
            runOnUiThread {
                val mapTag = if (bitmap != null) " (지도 포함)" else ""
                val msg = if (sent) "테스트 HUD 알림을 전송했습니다$mapTag." else "알림 권한을 먼저 허용해 주세요."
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
            Toast.makeText(this, "카카오 REST API Key를 먼저 입력하고 저장해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!mode.usesKakao && tmapKey.isBlank()) {
            Toast.makeText(this, "TMAP App Key를 먼저 입력하고 저장해 주세요.", Toast.LENGTH_SHORT).show()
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
            binding.tvNavState.text = "검색 결과가 없습니다."
            return
        }
        binding.tvNavState.text = "검색 결과 ${pois.size}건 — 목적지를 선택하세요."
        pois.forEach { poi ->
            val btn = Button(this).apply {
                text = "${poi.name}\n${poi.address}"
                isAllCaps = false
                setOnClickListener {
                    selectedPoi = poi
                    binding.tvNavState.text = "선택됨: ${poi.name} (${poi.address})\n'HUD 안내 시작'을 누르세요."
                    binding.layoutPoiResults.removeAllViews()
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
            Toast.makeText(this, "위치 권한을 먼저 허용해 주세요.", Toast.LENGTH_LONG).show()
            return
        }
        val currentLoc = getBestLastKnownLocation()
        if (currentLoc == null) {
            Toast.makeText(this, "현재 GPS 위치를 가져올 수 없습니다. GPS를 확인해 주세요.", Toast.LENGTH_LONG).show()
            return
        }

        val tmapKey = HudConfig.getTmapAppKey(this)
        val kakaoKey = HudConfig.getKakaoRestKey(this)
        if (mode.usesKakao && kakaoKey.isBlank()) {
            Toast.makeText(this, "카카오 REST API Key를 먼저 저장해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!mode.usesKakao && tmapKey.isBlank()) {
            Toast.makeText(this, "TMAP App Key를 먼저 저장해 주세요.", Toast.LENGTH_SHORT).show()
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
                        val intent = Intent(this, TmapNavigationService::class.java).apply {
                            action = TmapNavigationService.ACTION_START
                        }
                        ContextCompat.startForegroundService(this, intent)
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

    private fun refreshStatus() {
        val hasLoc = hasLocationPermission()
        val hasPost = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val listenerEnabled = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

        binding.tvStatus.text = buildString {
            append("• 위치 권한(필수): ${if (hasLoc) "허용됨" else "미허용"}\n")
            append("• 알림 게시(HUD 필수): ${if (hasPost) "허용됨" else "미허용"}\n")
            append("• 알림 접근(OsmAnd 보조): ${if (listenerEnabled) "허용됨" else "미허용"}\n")
            append("• INMO Global에서 'INMO HUD Bridge'만 ON으로 켜 주세요.")
        }
    }
}
