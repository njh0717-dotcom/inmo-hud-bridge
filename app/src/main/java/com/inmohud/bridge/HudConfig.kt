package com.inmohud.bridge

import android.content.Context
import android.content.SharedPreferences

data class ModeNavProfile(
    val preAlertMeters: Double,
    val nowAlertMeters: Double,
    val passMeters: Double,
    val intersectionCooldownMs: Long
)

enum class RouteMode(val id: String, val label: String, val navProfile: ModeNavProfile) {
    TMAP_WALK(
        id = "tmap_walk",
        label = "TMAP 도보",
        navProfile = ModeNavProfile(
            preAlertMeters = 60.0,
            nowAlertMeters = 22.0,
            passMeters = 16.0,
            intersectionCooldownMs = 6_000L
        )
    ),
    KAKAO_WALK(
        id = "kakao_walk",
        label = "카카오맵 도보",
        navProfile = ModeNavProfile(
            preAlertMeters = 60.0,
            nowAlertMeters = 22.0,
            passMeters = 16.0,
            intersectionCooldownMs = 6_000L
        )
    ),
    KAKAO_BIKE(
        id = "kakao_bike",
        label = "카카오맵 자전거",
        navProfile = ModeNavProfile(
            preAlertMeters = 140.0,
            nowAlertMeters = 45.0,
            passMeters = 28.0,
            intersectionCooldownMs = 9_000L
        )
    ),
    KAKAO_TRANSIT(
        id = "kakao_transit",
        label = "카카오맵 대중교통",
        navProfile = ModeNavProfile(
            preAlertMeters = 350.0,
            nowAlertMeters = 130.0,
            passMeters = 48.0,
            intersectionCooldownMs = 15_000L
        )
    );

    val usesKakao: Boolean
        get() = this != TMAP_WALK

    companion object {
        fun fromId(id: String?): RouteMode = entries.firstOrNull { it.id == id } ?: TMAP_WALK
    }
}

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

    private const val KEY_TMAP_APP_KEY = "tmap_app_key"
    private const val KEY_KAKAO_REST_KEY = "kakao_rest_api_key"
    private const val KEY_KAKAO_JS_KEY = "kakao_js_key"
    private const val KEY_ROUTE_MODE = "route_mode"
    private const val KEY_REFRESH_MODE = "hud_refresh_mode"
    private const val KEY_TTS_ENABLED = "tts_enabled"

    private const val KEY_HUD_ONE_LINE = "hud_one_line_summary"
    private const val KEY_HUD_DETAIL_TEXT = "hud_detail_text"
    private const val KEY_HUD_BIG_PICTURE = "hud_big_picture_map"
    private const val KEY_AUTO_OPEN_MAP_APP = "auto_open_map_app"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isBridgeEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)
    fun setBridgeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun isNaverEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_NAVER, false)
    fun setNaverEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NAVER, enabled).apply()
    }

    fun isKakaoEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_KAKAO, false)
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

    fun getTmapAppKey(context: Context): String =
        prefs(context).getString(KEY_TMAP_APP_KEY, "").orEmpty().trim()

    fun setTmapAppKey(context: Context, key: String) {
        prefs(context).edit().putString(KEY_TMAP_APP_KEY, key.trim()).apply()
    }

    fun getKakaoRestKey(context: Context): String =
        prefs(context).getString(KEY_KAKAO_REST_KEY, "").orEmpty().trim()

    fun setKakaoRestKey(context: Context, key: String) {
        prefs(context).edit().putString(KEY_KAKAO_REST_KEY, key.trim()).apply()
    }

    /** 카카오맵 Web(JS) SDK용 JavaScript 키 — 기기 SharedPreferences에만 저장(로그/커밋 금지) */
    fun getKakaoJsKey(context: Context): String =
        prefs(context).getString(KEY_KAKAO_JS_KEY, "").orEmpty().trim()

    fun setKakaoJsKey(context: Context, key: String) {
        prefs(context).edit().putString(KEY_KAKAO_JS_KEY, key.trim()).apply()
    }

    fun getRefreshMode(context: Context): HudRefreshMode =
        HudRefreshMode.fromId(prefs(context).getString(KEY_REFRESH_MODE, HudRefreshMode.ADAPTIVE.id))

    fun setRefreshMode(context: Context, mode: HudRefreshMode) {
        prefs(context).edit().putString(KEY_REFRESH_MODE, mode.id).apply()
    }

    fun isTtsEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_TTS_ENABLED, true)
    fun setTtsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TTS_ENABLED, enabled).apply()
    }

    fun getRouteMode(context: Context): RouteMode =
        RouteMode.fromId(prefs(context).getString(KEY_ROUTE_MODE, RouteMode.TMAP_WALK.id))

    fun setRouteMode(context: Context, mode: RouteMode) {
        prefs(context).edit().putString(KEY_ROUTE_MODE, mode.id).apply()
    }

    fun isOneLineSummaryEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_HUD_ONE_LINE, true)
    fun setOneLineSummaryEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HUD_ONE_LINE, enabled).apply()
    }

    fun isDetailTextEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_HUD_DETAIL_TEXT, true)
    fun setDetailTextEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HUD_DETAIL_TEXT, enabled).apply()
    }

    fun isBigPictureMapEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_HUD_BIG_PICTURE, false)
    fun setBigPictureMapEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HUD_BIG_PICTURE, enabled).apply()
    }

    fun isAutoOpenMapAppEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_AUTO_OPEN_MAP_APP, false)
    fun setAutoOpenMapAppEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_OPEN_MAP_APP, enabled).apply()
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
