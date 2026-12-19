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

## v0.3 (Kakao + HUD 옵션 + 고정 서명키) 검수 — 2026-12-19
정적 검수만 수행(컨테이너에 JDK/Gradle 없음, 컴파일·테스트는 GitHub Actions에서 검증).

### 수정 사항
- **고정 서명키**: 컨테이너에 keytool이 없어 openssl로 PKCS12(`.p12`, alias `inmohud`, RSA2048, 10000일) 생성. Gradle `signingConfigs.fixedDebug`에 `storeType = "pkcs12"` 추가, 복원 파일명 `fixed-signing.jks`→`fixed-signing.p12`(build.gradle.kts/build.yml 동시 반영). `.gitignore`에 `*.p12 *.pfx *.pem secrets/ app/fixed-signing.*` 추가.
- **Android 15(targetSdk 35)**: edge-to-edge 강제 대응 — MainActivity에서 systemBars/displayCutout 인셋을 루트 패딩에 가산.
- **정적 지도 Bitmap**: `MapBitmapDecoder` 신설(응답 4MB 상한, 최대 1024px 다운샘플, RGB_565, OutOfMemoryError 방어). Kakao/Tmap 클라이언트가 공통 사용, OOM catch 추가.
- **예외 처리**: 서비스/Activity의 지도 fetch를 Throwable로 감싸 지도 실패 시에도 텍스트 HUD는 발송. executor 종료 후 RejectedExecutionException 및 종료 상태 publish 방지.

### 확인 OK
- FGS: 위치 권한 확인 후 `startForeground(..., TYPE_LOCATION)`, manifest `foregroundServiceType=location` + `FOREGROUND_SERVICE_LOCATION`, START_NOT_STICKY. MainActivity가 `startForegroundService` 전에 위치 권한을 검사함.
- 네트워크는 백그라운드 executor, UI는 runOnUiThread, onDestroy에서 executor 종료. API 키는 헤더 전달, allowBackup=false.
- KakaoRouteParserTest 2건 수동 추적: 자전거 2 waypoint(+EP)·"↱ 우회전", 대중교통 2 waypoint·"버스" 요약 일치.

### 알려진 한계
- 카카오 `dapi.kakao.com/v2/routing/{walk,bicycle,publictraffic}` 및 `/v2/maps/staticmap` REST 엔드포인트는 공식 문서로 확인하지 못함(미검증). 실패 시 오류 메시지/지도 없이 텍스트 HUD로 폴백하며, 실기기 키 테스트 필요.
- 서비스가 권한 없이 시작되면 startForeground 없이 종료하므로 Activity의 권한 사전검사에 의존.
