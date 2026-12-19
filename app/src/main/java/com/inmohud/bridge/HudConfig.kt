package com.inmohud.bridge

import android.content.Context
import android.content.SharedPreferences

object HudConfig {
    private const val PREF_NAME = "inmo_hud_bridge_prefs"

    const val PKG_NAVER_MAP = "com.nhn.android.nmap"
    const val PKG_KAKAO_MAP = "net.daum.android.map"
    const val PKG_TMAP = "com.skt.tmap.ku"
    const val PKG_OSMAND = "net.osmand"
    const val PKG_OSMAND_PLUS = "net.osmand.plus"

    private const val KEY_ENABLED = "bridge_enabled"
    private const val KEY_NAVER = "watch_naver"
    private const val KEY_KAKAO = "watch_kakao"
    private const val KEY_TMAP = "watch_tmap"
    private const val KEY_OSMAND = "watch_osmand"
    private const val KEY_DEBOUNCE_MS = "debounce_ms"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isBridgeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, true)

    fun setBridgeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun isNaverEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_NAVER, true)
    fun setNaverEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAVER, enabled).apply()
    }

    fun isKakaoEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_KAKAO, true)
    fun setKakaoEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_KAKAO, enabled).apply()
    }

    fun isTmapEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_TMAP, false)
    fun setTmapEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TMAP, enabled).apply()
    }

    fun isOsmAndEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_OSMAND, true)
    fun setOsmAndEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_OSMAND, enabled).apply()
    }

    fun getDebounceMs(context: Context): Long =
        prefs(context).getLong(KEY_DEBOUNCE_MS, 2500L)

    fun isPackageWatched(context: Context, packageName: String): Boolean = when (packageName) {
        PKG_NAVER_MAP -> isNaverEnabled(context)
        PKG_KAKAO_MAP -> isKakaoEnabled(context)
        PKG_TMAP -> isTmapEnabled(context)
        PKG_OSMAND, PKG_OSMAND_PLUS -> isOsmAndEnabled(context)
        else -> false
    }
}
