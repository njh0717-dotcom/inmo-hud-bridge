package com.inmohud.bridge

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.inmohud.bridge.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyEdgeToEdgeInsets()
        setupControls()
        refreshStatus()
    }

    private fun applyEdgeToEdgeInsets() {
        val topBasePadding = binding.settingsHeader.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootSettings) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            binding.settingsHeader.setPadding(
                binding.settingsHeader.paddingLeft,
                topBasePadding + sysBars.top,
                binding.settingsHeader.paddingRight,
                binding.settingsHeader.paddingBottom
            )
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, sysBars.bottom)
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        InspectorLogStore.addListener(logListener)
        binding.tvInspectorLog.text = InspectorLogStore.dumpText()
    }

    override fun onPause() {
        InspectorLogStore.removeListener(logListener)
        super.onPause()
    }

    private fun setupControls() {
        binding.btnBackToMap.setOnClickListener { finish() }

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

        binding.switchAutoOpenMapApp.isChecked = HudConfig.isAutoOpenMapAppEnabled(this)
        binding.switchAutoOpenMapApp.setOnCheckedChangeListener { _, checked ->
            HudConfig.setAutoOpenMapAppEnabled(this, checked)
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

    private fun hasLocationPermission(): Boolean {
        val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return hasFine || hasCoarse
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
