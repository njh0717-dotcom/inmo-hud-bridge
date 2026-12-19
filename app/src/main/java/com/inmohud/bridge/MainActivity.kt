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
import com.inmohud.bridge.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val postNotifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshStatus() }

    private val logListener: () -> Unit = {
        runOnUiThread {
            binding.tvInspectorLog.text = InspectorLogStore.dumpText()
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
        binding.tvInspectorLog.text = InspectorLogStore.dumpText()
    }

    override fun onPause() {
        InspectorLogStore.removeListener(logListener)
        super.onPause()
    }

    private fun setupControls() {
        binding.switchBridgeEnabled.isChecked = HudConfig.isBridgeEnabled(this)
        binding.switchBridgeEnabled.setOnCheckedChangeListener { _, isChecked ->
            HudConfig.setBridgeEnabled(this, isChecked)
        }

        binding.cbNaverMap.isChecked = HudConfig.isNaverEnabled(this)
        binding.cbNaverMap.setOnCheckedChangeListener { _, checked ->
            HudConfig.setNaverEnabled(this, checked)
        }

        binding.cbKakaoMap.isChecked = HudConfig.isKakaoEnabled(this)
        binding.cbKakaoMap.setOnCheckedChangeListener { _, checked ->
            HudConfig.setKakaoEnabled(this, checked)
        }

        binding.cbTmap.isChecked = HudConfig.isTmapEnabled(this)
        binding.cbTmap.setOnCheckedChangeListener { _, checked ->
            HudConfig.setTmapEnabled(this, checked)
        }

        binding.cbOsmAnd.isChecked = HudConfig.isOsmAndEnabled(this)
        binding.cbOsmAnd.setOnCheckedChangeListener { _, checked ->
            HudConfig.setOsmAndEnabled(this, checked)
        }

        binding.btnNotificationAccess.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        binding.btnPostPermission.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                postNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                Toast.makeText(this, "Android 12 이하에서는 별도 권한이 필요하지 않습니다.", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnTestHud.setOnClickListener {
            val sample = HudMessage(
                title = "↱ 80m 우회전",
                body = "수송로 방면 (테스트)"
            )
            val sent = HudNotificationPublisher.publish(this, sample)
            val msg = if (sent) "테스트 HUD 알림을 전송했습니다." else "알림 게시 권한을 먼저 허용해 주세요."
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        binding.btnCopyLog.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("InmoHudLogs", InspectorLogStore.dumpText()))
            Toast.makeText(this, "인스펙터 로그를 클립보드에 복사했습니다.", Toast.LENGTH_SHORT).show()
        }

        binding.btnClearLog.setOnClickListener {
            InspectorLogStore.clear()
        }
    }

    private fun refreshStatus() {
        val listenerEnabled = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        val postGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        binding.tvStatus.text = buildString {
            append("• 알림 접근 권한: ${if (listenerEnabled) "허용됨" else "미허용 (설정 필요)"}\n")
            append("• 알림 게시 권한: ${if (postGranted) "허용됨" else "미허용 (설정 필요)"}\n")
            append("• INMO Global 앱에서 원본 지도 앱 알림은 OFF, 'INMO HUD Bridge'만 ON으로 설정하세요.")
        }
    }
}
