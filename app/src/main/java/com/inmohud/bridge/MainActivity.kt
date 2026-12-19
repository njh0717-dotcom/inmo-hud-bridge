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
            binding.tvInspectorLog.text = InspectorLogStore.dumpText()
        }
    }

    private val navStatusListener: (String) -> Unit = { status ->
        runOnUiThread {
            binding.tvNavState.text = status
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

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

    private fun setupControls() {
        binding.etTmapKey.setText(HudConfig.getTmapAppKey(this))

        binding.btnSaveKey.setOnClickListener {
            HudConfig.setTmapAppKey(this, binding.etTmapKey.text.toString())
            Toast.makeText(this, "TMAP App Key를 기기에 저장했습니다.", Toast.LENGTH_SHORT).show()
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

        binding.btnSearchPoi.setOnClickListener {
            performPoiSearch()
        }

        binding.btnStartTmapNav.setOnClickListener {
            startTmapWalkNavigation()
        }

        binding.btnStopTmapNav.setOnClickListener {
            val stopIntent = Intent(this, TmapNavigationService::class.java).apply {
                action = TmapNavigationService.ACTION_STOP
            }
            startService(stopIntent)
        }

        binding.btnTestHud.setOnClickListener {
            val sample = HudMessage(
                title = "↱ 50m 우회전",
                body = "수송로 방면 (테스트)"
            )
            val sent = HudNotificationPublisher.publish(this, sample)
            val msg = if (sent) "테스트 HUD 알림을 전송했습니다." else "알림 권한을 먼저 허용해 주세요."
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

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

        binding.btnClearLog.setOnClickListener {
            InspectorLogStore.clear()
        }
    }

    private fun performPoiSearch() {
        val appKey = HudConfig.getTmapAppKey(this)
        val keyword = binding.etSearchQuery.text.toString().trim()
        if (appKey.isBlank()) {
            Toast.makeText(this, "먼저 TMAP App Key를 입력하고 저장해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (keyword.isBlank()) {
            Toast.makeText(this, "목적지 검색어를 입력해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }

        binding.tvNavState.text = "'$keyword' 검색 중..."
        val lastLoc = getBestLastKnownLocation()

        ioExecutor.execute {
            try {
                val pois = TmapApiClient.searchPois(appKey, keyword, lastLoc?.latitude, lastLoc?.longitude)
                runOnUiThread { renderPoiResults(pois) }
            } catch (e: Exception) {
                runOnUiThread {
                    binding.tvNavState.text = "검색 오류: ${e.message}"
                    InspectorLogStore.appendSimple("POI 검색 실패: ${e.message}")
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
                    binding.tvNavState.text = "선택됨: ${poi.name} (${poi.address})\n'도보 HUD 시작'을 누르세요."
                    binding.layoutPoiResults.removeAllViews()
                }
            }
            binding.layoutPoiResults.addView(btn)
        }
    }

    private fun startTmapWalkNavigation() {
        val appKey = HudConfig.getTmapAppKey(this)
        val dest = selectedPoi
        if (appKey.isBlank()) {
            Toast.makeText(this, "TMAP App Key를 먼저 저장해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (dest == null) {
            Toast.makeText(this, "먼저 목적지를 검색해서 선택해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(this, "위치 권한을 먼저 허용해 주세요.", Toast.LENGTH_LONG).show()
            return
        }

        val currentLoc = getBestLastKnownLocation()
        if (currentLoc == null) {
            Toast.makeText(this, "현재 GPS 위치를 가져올 수 없습니다. 위치 권한과 GPS를 확인해 주세요.", Toast.LENGTH_LONG).show()
            return
        }

        binding.tvNavState.text = "'${dest.name}'까지 보행자 경로 계산 중..."
        ioExecutor.execute {
            try {
                val route = TmapApiClient.requestPedestrianRoute(
                    appKey = appKey,
                    startLat = currentLoc.latitude,
                    startLon = currentLoc.longitude,
                    endLat = dest.lat,
                    endLon = dest.lon,
                    destinationName = dest.name
                )
                TmapNavSession.activeRoute = route
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val intent = Intent(this, TmapNavigationService::class.java).apply {
                        action = TmapNavigationService.ACTION_START
                    }
                    ContextCompat.startForegroundService(this, intent)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    binding.tvNavState.text = "경로 계산 실패: ${e.message}"
                    InspectorLogStore.appendSimple("경로 요청 실패: ${e.message}")
                }
            }
        }
    }

    private fun getBestLastKnownLocation(): Location? {
        val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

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

    override fun onDestroy() {
        ioExecutor.shutdown()
        super.onDestroy()
    }

    private fun refreshStatus() {
        val hasLoc = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasPost = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val listenerEnabled = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

        binding.tvStatus.text = buildString {
            append("• 위치 권한(TMAP 필수): ${if (hasLoc) "허용됨" else "미허용"}\n")
            append("• 알림 게시(HUD 필수): ${if (hasPost) "허용됨" else "미허용"}\n")
            append("• 알림 접근(OsmAnd 보조): ${if (listenerEnabled) "허용됨" else "미허용"}\n")
            append("• INMO Global에서 'INMO HUD Bridge' 알림만 ON으로 켜 주세요.")
        }
    }
}
