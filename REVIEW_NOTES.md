# 사전 코드 검수 기록
- NavNotificationListenerService: onNotificationPosted 예외 차단(try/catch), deduplicator @Volatile
- HudFormatter.truncate: 서로게이트 쌍 분할 방지
- build.yml: timeout-minutes 30 추가 (Gradle 캐시 비활성/retention-days 1/pages·id-token 권한은 이미 적정)
- 검증: HudFormatterTest 3건 수동 추적 통과, AGP 8.7.3/Gradle 8.9/Kotlin 2.0.21/API 35 호환

---
# v0.2 (TMAP 도보 HUD) Sonnet 코드 검수 기록
검수 대상: TmapApiClient / TmapRouteParser / TmapNavEngine / TmapNavigationService / MainActivity / AndroidManifest / TmapNavEngineTest
(컨테이너에서 Android 빌드는 수행하지 않음 — 정적 검수 + 테스트 수동 추적, 실제 컴파일/테스트는 GitHub Actions)

## 수정한 이슈
- [TmapNavigationService] Android 14/15: 위치 권한 없이 location FGS 시작 시 SecurityException -> startForeground 전에 권한 확인, 없으면 안전 종료
- [TmapNavigationService] startForegroundService 후 5초 내 startForeground 미호출 크래시 경로(route==null 조기 stopSelf) 제거: 항상 startForeground 먼저 호출
- [TmapNavigationService] startForeground를 ServiceCompat + FOREGROUND_SERVICE_TYPE_LOCATION으로 타입 명시 (매니페스트 foregroundServiceType=location과 일치)
- [TmapNavigationService] START_STICKY -> START_NOT_STICKY: Android 12+/14+ 백그라운드 재시작 시 FGS 시작 제한 및 null intent 재전달 크래시 방지
- [TmapNavigationService] requestLocationUpdates SecurityException 별도 처리, 불필요한 API 24 분기 제거(minSdk 26)
- [MainActivity] 경로 요청 전 위치 권한 명시 확인, 서비스 시작은 UI 스레드에서 foreground 상태일 때만(isFinishing/isDestroyed 가드), onDestroy에서 ioExecutor 종료
- [TmapNavEngine] String.format Locale.US 고정 (로케일별 소수점 쉼표 방지)
- [AndroidManifest] allowBackup=false: SharedPreferences에 저장되는 TMAP App Key가 클라우드 백업으로 유출되는 것 방지

## 확인 결과(이상 없음)
- 네트워크: HttpURLConnection 호출은 모두 ioExecutor 백그라운드 스레드, 타임아웃 10초, UI 갱신은 runOnUiThread
- 민감정보: 저장소 내 하드코딩된 App Key/토큰 없음, appKey는 URL이 아닌 HTTP 헤더로 전달, 로그에 키 미출력
- 매니페스트: INTERNET, ACCESS_FINE/COARSE_LOCATION, FOREGROUND_SERVICE, FOREGROUND_SERVICE_LOCATION, POST_NOTIFICATIONS 선언, 서비스 exported=false
- 컴파일: 참조 심볼(HudConfig.getTmapAppKey, InspectorLogStore.appendSimple, HudFormatter.truncateSafe, 레이아웃 ID 21종 등) 교차 확인, data class 같은 모듈 smart cast 가능
- TmapNavEngineTest 수동 추적: 44m 사전알림 -> 재수신 무발송 -> 18m 지금 알림 -> 통과 -> EP 4.5m 도착(arrived) 모두 기대값과 일치
- 알려진 한계: 시작 위치는 lastKnownLocation 기반(오래됐을 수 있음), 대략 위치(COARSE)만 허용 시 정확도 저하
