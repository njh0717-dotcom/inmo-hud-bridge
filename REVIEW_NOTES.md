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

## v0.4 (Leaflet 지도 메인 UI + 설정 화면 분리 + 모드별 알림) 검수 — 2026-12-19
정적 검수만 수행(컨테이너에 JDK/Gradle 없음, 컴파일·단위 테스트는 GitHub Actions에서 검증). 이전 REVIEW_NOTES.md는 백업(`REVIEW_NOTES.pre_v04.bak`) 후 이어서 기록.

### 수정 사항
- **MainActivity WebView 수명주기**: `onResume/onPause`에서 `WebView.onResume()/onPause()` 호출, `onDestroy`에서 `stopLoading()` → 부모에서 제거 → `destroy()` 순서로 정리하고 `mapLoaded=false` 처리.
- **WebView 이탈 방지**: Leaflet 저작권 링크 등을 누르면 WebView가 지도 페이지를 벗어나 지도가 사라질 수 있어 `shouldOverrideUrlLoading`에서 http(s) 링크를 외부 브라우저로 위임.
- **LocationListener (API 26~29)**: `onProviderEnabled/Disabled`가 추상 메서드라 미구현 시 AbstractMethodError 위험 → MainActivity·TmapNavigationService 모두 빈 구현 추가.

### 확인 OK
- (1) 인셋: Main/Settings 모두 systemBars|displayCutout 인셋을 기본 패딩에 가산(top bar/bottom panel). WebView는 `evalMapJs`에서 mapLoaded·isDestroyed 가드, 내비 리스너는 onResume 등록/onPause 해제. Leaflet CDN 실패 시 map.html이 no-op 함수와 배너로 폴백.
- (2) Settings: 위치/알림 권한은 `registerForActivityResult` 후 `refreshStatus()`, 알림 접근은 시스템 설정 인텐트, manifest `exported=false` + parentActivity. Main은 권한 없으면 안내 토스트 후 서비스 미기동. 알림 권한 영구 거부 시 앱 설정으로 보내는 폴백은 없음(알려진 한계).
- (3) 모드별 프로필: 도보 60/22/16m·6초, 자전거 140/45/28m·9초, 대중교통 350/130/48m·15초(설정 문구와 일치). 도착 알림은 쿨다운 무시. Tmap/Kakao 경로 폴리라인 파서는 `[lon,lat]`→(lat,lon) 변환, NaN/길이 부족 점 제외, 2점 미만이면 waypoint로 폴백. JSONArray에는 NaN이 들어가지 않음.
- (4) 단위 테스트 수동 추적: TmapNavEngineTest 3건(도보 44m 사전→17.8m 지금→통과→도착 4.5m / 자전거 111m 사전→통과 후 55m 쿨다운 4초 억제→44.5m·10초 후 알림 / 대중교통 333m ≤350m), KakaoRouteParserTest 2건(waypoint 2, path 2, 라벨·summary) 기대값 일치. 레이아웃 ID·viewBinding 참조·enum `entries`(Kotlin 2.0.21) 교차 확인, 컴파일 오류 징후 없음.
- 민감 정보: 소스에 하드코딩된 키/토큰 없음, `.gitignore`에 `*.p12 *.pem *.pw secrets/ app/fixed-signing.*` 포함, 서명 설정은 `storeType = "pkcs12"` + 환경변수 방식.

### 알려진 한계
- 경로 진행 중 다음 교차로가 쿨다운 안에서 통과 반경에 들어가면 그 교차로 알림은 건너뜀(의도된 억제).
- 앱 재진입(onResume) 시 진행 중 경로를 지도에 다시 그리며 fitBounds가 실행됨.
- 서비스가 권한 없이 시작되면 startForeground 없이 종료(Activity 사전 권한 검사에 의존, v0.3과 동일).
- 지도 타일(CARTO)·Leaflet은 CDN 의존: 오프라인이면 안내 배너만 표시. 카카오 REST 라우팅/정적지도 엔드포인트는 여전히 미검증.

## v0.4.1 (지도 타일 긴급 패치) 검수 — 2026-12-19
정적 검수만 수행(컴파일·테스트는 GitHub Actions).

### 변경
- map.html: CARTO 타일 → OSM 표준 타일 `https://tile.openstreetmap.org/{z}/{x}/{y}.png`(maxZoom 19, attribution "&copy; OpenStreetMap contributors", subdomains/{r} 제거).
- MainActivity: `loadUrl(file:///android_asset/...)` → `assets.open("map.html")`로 읽어 `loadDataWithBaseURL("https://njh0717-dotcom.github.io/inmo-hud-bridge/", ...)`. 읽기 실패 시 로그 + 안내 문구. User-Agent 0.4.1.
- activity_main.xml: 라디오 라벨 단축(TMAP 도보/카·도보/카·자전거/카·대중교통), btnSearchPoi·btnStartTmapNav textColor #FFFFFF.
- build.gradle.kts: versionCode 5, versionName 0.4.1. Pages/README 표기도 v0.4.1.

### 확인 OK
- https baseURL이라 Referer가 https로 전송되며 mixed content 없음(Leaflet·타일 모두 https). 초기 loadData는 shouldOverrideUrlLoading을 타지 않고, 이후 http(s) 링크 클릭만 외부 브라우저로 위임됨(v0.4 수정 유지). file 접근 불필요.
- onPageFinished/mapLoaded 흐름·JS 브리지 함수 호출 경로는 변경 없음. 레이아웃 ID 변경 없음(텍스트·색상만), versionCode 단조 증가.
- 서명키/Secrets 변경 없음, 민감 정보 없음.

### 알려진 한계
- OSM 공용 타일 서버는 사용 정책상 대량·상업 이용이 제한됨(개인 사용 수준은 가능, UA/Referer 필수). 트래픽이 늘면 타일 제공업체 전환 필요.
- 실기기에서 타일 표시는 CI로 검증 불가 → 설치 후 확인 필요.

## v0.4.2 (INMO GO3 실착 테스트 반영: 기호 교체 + BigPicture 기본 OFF) 검수 — 2026-12-19
정적 검수만 수행(컴파일·단위 테스트는 GitHub Actions).

### 변경
- **기호 매핑**(→, ◎ 유지): 직진/이동 ▲ · 우회전 ▶ · 좌회전 ◀ · 유턴 ▼ · 목적지 ◎도착 · [횡단] · [육교]/[지하]/[계단]/[승강기] · [버스]/[지하철] · [하차]/[탑승]/[환승]. 제거 대상 ↱ ↰ ↶ ↑ ↓ ⇄ ∥ ↕ ↗ ↘ ↖ ↙ 🚌 🚇.
- 대상: HudFormatter(DIRECTION_RULES, extractSymbol → ▲▶◀▼◎), TmapRouteParser.turnLabel(시계방향 회전 16·17→◀, 18·19→▶, 출발 ▲), KakaoRouteParser(BUS/SUBWAY/WALKING 라벨, 도착 ◎도착), TmapNavEngine(한 줄 요약 끝 ◎도착, 도착 알림 제목 ◎도착, shortArrow ◀▶▼[횡단]◎도착), MainActivity 테스트 HUD(`▲ 50m → ▶ 우회전 → ◎도착`), 설정 화면 예시 문구.
- 단위 테스트 갱신: HudFormatterTest, TmapNavEngineTest, KakaoRouteParserTest. 이모지 서로게이트 절단 테스트(😀)는 truncateSafe 검증용이라 유지.
- **BigPicture 기본 OFF**: HudConfig 기본값·HudDisplayOptions 기본값 false, 설정 토글 문구에 "(폰 알림창용 · INMO 미표시)" 추가.
- versionCode 6 / versionName 0.4.2, UA·Pages·README 표기 0.4.2.

### 확인 OK
- 소스·레이아웃·assets에서 제거 대상 기호/이모지 grep 결과 0건(테스트의 😀 제외).
- 도착 테스트(`contains("도착")`)·좌/우회전 `contains` 단정은 새 라벨과 일치. Tmap 시작 메시지(oneLine=false)는 `◎ 목적지명`으로 "군산시청" 포함 단정 유지. Kakao 대중교통 요약("버스")은 summaryTokens의 prefix라 영향 없음.
- extractSymbol에 ▲가 포함되어 한 줄 요약(▲ 시작) 알림도 2.5초 내 연속 발송은 디바운스되나, 엔진 쿨다운(최소 6초)이 더 길어 실사용 영향 없음. 서명키/Secrets 변경 없음, 민감 정보 없음.

### 알려진 한계
- 이미 설정을 저장한 기기(BigPicture를 켜 둔 경우)는 기본값 변경이 적용되지 않음 → 설정에서 직접 끄기 필요(덮어쓰기 설치 시 SharedPreferences 유지).
- 외부 내비 알림(HudFormatter) 원문에 포함된 미지원 기호는 변환하지 않음(규칙에 매칭되는 방향어만 치환).
- 실기기(INMO GO3) 표시는 CI로 검증 불가.

## v0.5.0 (카카오맵 앱 길찾기 딥링크 연동) 검수 — 2026-12-20
정적 검수만 수행(컴파일·단위 테스트는 GitHub Actions).

### 변경
- **AndroidManifest**: `<queries>`에 `<package net.daum.android.map>` + `VIEW / scheme=kakaomap` intent 추가(Android 11~15 패키지 가시성).
- **ExternalMapLauncher.kt(신규)**: 모드→by 매핑(TMAP_WALK·KAKAO_WALK=foot, KAKAO_BIKE=bicycle, KAKAO_TRANSIT=publictransit). 순수 함수 `buildKakaoRouteUri`(`kakaomap://route?sp&ep&by`, 출발 좌표 없으면 sp 생략)·`buildKakaoWebFallbackUri`(`https://m.map.kakao.com/scheme/route?...`). `launchKakaoRoute`는 ACTION_VIEW로 앱 실행, `ActivityNotFoundException` 시 웹 폴백, 그 외 예외는 로그 후 false. 좌표는 `Locale.US` `%.6f`.
- **설정 토글**: `HudConfig.isAutoOpenMapAppEnabled/setAutoOpenMapAppEnabled`(기본 true), 설정 화면 스위치 "HUD 시작 시 카카오맵 길찾기 자동 열기".
- **MainActivity**: `startNavigation()`에서 `startForegroundService` 직후 자동 열기 ON이면 `openKakaoMapRoute(manual=false)`. 하단 버튼 4개(HUD 시작/지도앱/종료/테스트), 패딩 4dp·maxLines=1·minWidth 0으로 잘림 방지. `지도앱` 버튼은 선택 POI 우선, 없으면 안내 중 경로 마지막 지점을 목적지로 사용(둘 다 없으면 안내 토스트). 출발은 마지막 위치(없으면 sp 생략). OSM(Leaflet) 지도는 변경 없음.
- **테스트**: ExternalMapLauncherTest(4개 모드 by, sp 생략, 웹 폴백).
- versionCode 7 / versionName 0.5.0, UA·Pages·README 표기 0.5.0.

### 확인 OK
- FGS를 먼저 시작한 뒤 외부 앱을 띄우므로 5초 내 startForeground 규칙·위치 서비스 유지에 영향 없음. 순수 함수가 Android 클래스(Uri)에 의존하지 않아 JVM 단위 테스트 가능.
- 레이아웃 ID 신규(btnOpenMapApp, switchAutoOpenMapApp)와 바인딩 사용처 일치. 서명키(.p12)·Secrets 변경 없음.

### 알려진 한계
- 카카오맵 `kakaomap://route` 스킴·웹 폴백 파라미터는 카카오맵 URL Scheme 문서 기준이며 실기기 동작은 CI로 검증 불가.
- 자동 열기 시 INMO HUD 앱이 백그라운드로 가지만 FGS 위치 안내는 계속 동작. 카카오맵 자체 안내와 TMAP/카카오 REST 경로는 서로 독립(경로가 다를 수 있음).
- 출발 위치는 마지막 알려진 위치라 오래됐을 수 있음.

## v0.6.0 (카카오맵 Web 지도 + OpenFreeMap 폴백 · 카카오맵 스타일 UI · 적응형 HUD · TTS · 알림 종료 버튼) 검수 — 2026-12-21
정적 검수(Claude Sonnet) + 컨테이너 로컬 검증(JDK17/Kotlin 2.0.21/Gradle 8.9/Android SDK 35로 `testDebugUnitTest assembleDebug` 실행: 49 테스트 통과, APK versionCode 8 / versionName 0.6.0). 최종 검증은 GitHub Actions.

### 변경
- **지도(assets/map.html 전면 교체)**: 카카오맵 Web SDK(`dapi.kakao.com/v2/maps/sdk.js?appkey=…&autoload=false`) 어댑터 — 출발/도착 핀, 굵은 블루 경로선(#2563EB, 7px) + 진한 테두리(#1E3A8A, 11px), 현재 위치 파란 점. 키가 비었거나 SDK 로드 실패/8초 초과/타일 10초 내 미로드 시 **MapLibre GL JS 4.7.1 + OpenFreeMap bright 벡터 스타일**로 자동 폴백(내 위치·목적지·경로·강조 지점 상태를 그대로 재적용). OSM 래스터(Leaflet)는 제거. 엔진 상태는 `InmoBridge.onMapEngine(engine, reason)`(화이트리스트 검증, 키 미포함)로 로그/토스트.
- **MapHtmlBuilder**: `/*INMO_CFG*/{}` 자리에 `JSONObject`로 직렬화한 키 주입(`</script>` 탈출 방지 테스트). MainActivity는 `loadDataWithBaseURL("https://njh0717-dotcom.github.io/", …)`. **리로드 방지**: 키 해시가 바뀐 경우에만 재로드, `configChanges`(회전 등)로 액티비티 재생성 자체를 차단, `launchMode=singleTop`, 안내 종료·복귀 시 오래된 경로 오버레이만 정리.
- **UI 리디자인**: 풀스크린 WebView + 플로팅 검색바 카드(16dp, 그림자; 입력·검색·톱니바퀴), 알약 칩 4종(선택 #2563EB / 미선택 반투명 흰색), 검색 결과 플로팅 카드(장소명 굵게+주소 회색, 선택 시 접힘), 원형 내 위치 FAB, 상단 24dp 라운드 바텀 카드(예상 소요시간 26sp Bold #2563EB · 거리 · 도착 예정 / 대기: `HUD 안내 시작`+`지도앱` / 안내 중: 다음 회전 배너 + 코랄 `안내 종료`). POI 선택 시 경로를 미리 계산해 ETA를 보여 주고(2분 이내 재사용) 시작 버튼은 그 경로로 안내를 시작. SettingsActivity는 권한/API 키/지도·연동/HUD 갱신 모드/음성 안내/HUD 테스트/로그 카드로 재구성, `테스트` 버튼은 메인에서 설정으로 이동. 테마는 Material3 Light(카카오 블루 primary).
- **설정 추가**: 카카오 JavaScript 키(기기 SharedPreferences, `allowBackup=false` 유지), HUD 갱신 모드(절전 적응형 기본 / 초행길 적극), 음성 안내 토글(기본 ON) + 음성 테스트.
- **자동 열기 기본 OFF**: `isAutoOpenMapAppEnabled` 기본값 false. `지도앱` 수동 버튼·설정 토글 유지.
- **ETA**: TMAP `totalTime`, 카카오 `totalTime`(+`duration`/`time` 대체 키) 파싱. 응답에 값이 없으면 경로선 길이·도보 4.5km/h·자전거 15km/h로 보정(대중교통은 추정하지 않고 거리만 표시). `EtaFormatter`: `18분`/`1시간 5분`, `1.3km`, `오후 2:45 도착`.
- **GuidancePolicy/GuidanceTracker(신규 순수 로직)**: 접근 카운트다운(도보 80→50→30→15 / 자전거 200→120→60→30 / 대중교통 500→300→150→50), 적극 모드(25m·25초 / 60m·20초 / 150m·25초), 이탈 임계(30/40/100m, 연속 2 fix 확인, 정확도 > 임계치 fix 제외, 60초 쿨다운), 정지 억제(직전 알림 위치 대비 10m 미만이면 주기 알림 생략). `TmapNavEngine`은 `emitStepAlerts=false`로 통과·도착 진행만 맡고 알림 타이밍은 트래커가 담당(기존 알림 로직은 기본값 true로 보존·기존 테스트 통과). 웨이포인트 통과 거리를 모드별 10/18/30m로 낮춰 마지막 임계치(15/30/50m)가 통과 판정보다 먼저 발화.
- **TTS**: `VoiceGuide`(Android `TextToSpeech`, `Locale.KOREAN`, `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`, `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`; 발화 종료 시 포커스 반환, 한국어 데이터 없으면 로그 후 비활성). 화면 카운트다운과 분리해 도보 50/15m·자전거 120/30m·대중교통 300/50m·회전 직후·이탈·도착만 발화. `TtsDeduper`(동일 문구 10초, 일반 발화 2초 간격). 안내 종료 시 TTS 중지·해제·포커스 반환(도착 시에만 마지막 발화를 위해 4.5초 뒤 해제). 매니페스트 `<queries>`에 `TTS_SERVICE` 추가(Android 11+ 가시성).
- **알림창 '안내 종료'**: 포그라운드 알림에 `NotificationCompat.Action`(PendingIntent.getService, `ACTION_STOP_NAVIGATION`, FLAG_IMMUTABLE) + 본문 탭 시 앱 열기. 서비스는 이 액션을 `startForeground` 이전에 처리해 GPS·TTS·FGS를 즉시 종료하고 `TmapNavSession.setNavigating(false)`로 MainActivity를 동기화(알림/메인/도착 모두 같은 경로).
- 버전: versionCode 8 / versionName 0.6.0, WebView User-Agent·Pages 제목/본문·README 0.6.0.
- **테스트(신규 36개, 총 49개)**: GuidancePolicyTest, GuidanceTrackerTest(카운트다운 1회 발화, 진입 시점 보정, 적응형 주기 없음, 적극 거리/시간 갱신, 정지 억제, 이탈 확인·쿨다운·복귀·저정확도, 회전 직후 음성, 자전거/대중교통 임계), RouteGeometryTest, EtaFormatterTest(ETA/파서 보정 포함), GuidancePhrasesTest(TTS 필터), MapHtmlBuilderTest.

### 확인 OK
- 서명키(.p12)·GitHub Secrets·build.yml 서명 단계 무변경. 키/토큰 하드코딩 없음(`appkey=`는 런타임 조립 코드만). 키는 로그·커밋에 없음; JS 키는 HTML 문자열 메모리에만 존재.
- 기존 INMO GO3 호환 기호(▲ ▶ ◀ ▼ → ◎도착 [횡단] [버스] [지하철])와 BigPictureStyle 기본 OFF 유지(`buildStepMessage` 재사용).
- map.html 스크립트 `node --check` 통과 + 스텁 하네스로 (키 없음 → MapLibre / 카카오 성공 / SDK 실패 → 폴백 및 상태 재적용) 3경로 확인.
- 정지 억제는 반복 갱신(주기 알림)에만 적용. 접근 임계치 알림·이탈·도착은 1회성/안전 알림이라 억제하지 않음.

### 알려진 한계
- 카카오 JS SDK는 카카오 개발자 콘솔 > 플랫폼 > Web에 `https://njh0717-dotcom.github.io`를 등록해야 동작(미등록 시 타일 10초 미로드 → OpenFreeMap 폴백). MapLibre는 WebGL 필요.
- 카카오 REST 길찾기(도보/자전거/대중교통) 응답 스키마는 공식 문서화가 불완전해 기존대로 미검증(대체 키·보정 로직으로 완화).
- 이미 자동 열기 토글을 저장한 기기는 이전 값 유지(기본값은 미설정 기기에만 적용). 권한·TTS 음성 데이터·INMO GO3 표시·알림 액션 노출(IMPORTANCE_MIN 채널은 확장 시에만 표시)은 실기기 확인 필요.
- 터널·지하철 구간 GPS 불량 시 이탈 경고가 늦거나 누락될 수 있음(저정확도 fix 제외 정책).

## v0.6.1 (알림 단일화 · 지도 탭 1탭 길찾기 · 자연어 TTS) 검수 — 2026-12-21
정적 검수(Claude Sonnet) + 컨테이너 로컬 검증(`gradle testDebugUnitTest assembleDebug` 실행: 75 테스트 통과, APK versionCode 9 / versionName 0.6.1) + map.html 스텁 하네스(탭·더블탭·임시 핀, MapLibre/카카오 양쪽). 최종 검증은 GitHub Actions.

### 변경
- **알림 단일화**: `HudNotificationPublisher`를 `NavNotificationPlan`(순수 스펙) 기반으로 재작성. 서비스 `startForeground()`와 모든 HUD 갱신(카운트다운·이탈·도착)이 같은 ID 1001·같은 채널(`inmo_hud_nav_channel`)을 사용. 첫 알림부터 `buildStartMessage()`의 실제 길안내 문구를 표시하고 'GPS 길안내 추적 중' 문구·`tmap_service_status_channel`(IMPORTANCE_MIN)은 제거(채널 삭제). `안내 종료` Action은 이 알림에 항상 부착(+본문 탭 시 앱 열기). 안경 깨움 정책: 채널 IMPORTANCE_DEFAULT(사운드/진동 off, 기존 HUD 정책 유지, 기존 채널 중요도가 낮으면 삭제 후 재생성), `setOnlyAlertOnce(false)`, 갱신마다 `setWhen(now)`+`setShowWhen(true)`, `FOREGROUND_SERVICE_IMMEDIATE`.
- **알림 수명주기**: 사용자 종료는 `STOP_FOREGROUND_REMOVE`+`cancel(1001)`. 도착은 `STOP_FOREGROUND_DETACH` 후 같은 ID로 '종료 버튼 없는·스와이프 가능한' 마지막 알림으로 교체(도착 알림이 서비스 종료와 함께 사라지지 않음). 종료 후 늦게 완료된 지도 비트맵 갱신이 알림을 되살리지 않도록 `publishNav`는 `navigating` 가드. 외부 지도 알림 브리지·HUD 테스트는 별도 ID 1003으로 분리해 길안내 알림(및 종료 버튼)을 덮어쓰지 않음.
- **지도 탭 길찾기**: map.html에 카카오/MapLibre 양쪽 `click` 핸들러(280ms 디바운스로 더블탭 줌과 구분, `dblclick`이면 취소) → `InmoBridge.onMapTap(lat, lon)`(숫자·범위 검증) → 임시 핀('선택') + `KakaoApiClient.reverseGeocode`(coord2address, 키는 Authorization 헤더) → 하단 카드에 장소명(건물명 → 도로명 → 지번 → '선택한 위치')·주소·`여기로 길찾기`/`취소`. 확인 전에는 진행 중 경로·목적지·미리보기 경로를 건드리지 않음. 확인 시 `onPoiSelected` 경로로 현재 이동수단의 소요시간·거리·ETA 즉시 계산. 안내 중 탭은 안내 보호를 위해 무시(토스트), 안내 시작 시 대기 중 후보 자동 해제, 레이스 방지용 `tapSeq`, REST 키 없으면 주소 없이도 좌표로 길찾기 가능(안내 문구 표시), 지도 폴백/리로드 시 임시 핀 재적용.
- **자연어 TTS**: `NaturalSpeech.kt`(`buildNaturalKoreanSpeech`, `buildApproachSpeech`, `buildAfterTurnSpeech`) — 기호(▲▶◀▼→◎·대괄호 태그) 제거, m/km → 미터/킬로미터, 괄호 속 도로명은 "X에서"로 앞배치(도로명 아닌 괄호는 버림), 회전("N미터 앞에서 좌회전하세요"), 횡단/육교/계단/지하/승강기("N미터 앞 횡단보도를 건너세요"), 버스·지하철 승하차, 이탈, 도착("목적지에 도착했습니다"), "▲ 40m → …" 직진 후 문장 결합. `GuidancePhrases.approach/afterTurn`이 이를 사용.
- 버전: versionCode 9 / versionName 0.6.1, WebView User-Agent·Pages 제목/본문·README 0.6.1.
- **테스트(신규 27개, 총 75개)**: NaturalSpeechTest(12), KakaoAddressParserTest(6: 건물명 우선/빈 건물명/null 도로명주소/JSON null≠"null"/빈·깨진 응답/URL), NavNotificationPlanTest(8: 첫 알림 실텍스트·단일 ID·외부 ID 분리·종료 버튼·도착 최종 알림·깨움 정책·빈 메시지·bigText), 기존 GuidanceTracker/GuidancePhrases 기대 문구를 새 문장으로 갱신.

### 검수 중 발견·수정
- 로컬 테스트에서 버스 승차가 "300미터 직진 후 버스 100번 승차하세요"로 읽히는 문장 오류 발견 → 대중교통 구간은 "N미터 앞 …" 형식으로 수정.
- 단일 알림 전환 시 도착 알림이 `stopForeground(REMOVE)`로 즉시 사라질 위험(기존에는 별도 HUD 알림이 남음) → DETACH + 최종 알림 교체로 해결.
- 지도 비트맵 비동기 갱신이 종료 뒤 알림을 되살릴 수 있는 레이스 → navigating 가드.

### 확인 OK
- 서명키(.p12)·GitHub Secrets·build.yml 서명 단계 무변경. 키 하드코딩/로그 없음(REST 키는 헤더, JS 키는 HTML 메모리). `allowBackup=false` 유지.
- INMO GO3 호환 기호·BigPictureStyle 기본 OFF 유지(알림 본문 문자열은 기존 `buildStepMessage` 그대로, 음성만 자연어화).

### 알려진 한계
- 카카오 coord2address는 도로명 주소가 있는 건물에서만 `building_name`을 반환(공원·상점 등 POI 이름은 아님). 건물명이 없으면 도로명/지번 주소를 장소명으로 표시.
- 자유 문장(카카오 guidance)은 규칙 기반 변환이라 예상 밖 문구는 단위·기호만 정리해 그대로 읽음. 지하철 하차는 "지하철 OO역 하차하세요" 수준.
- 안내 중 지도 탭은 무시(목적지 변경은 안내 종료 후). 알림 채널 중요도는 사용자가 시스템 설정에서 낮춘 경우 앱이 재생성하지만 사용자가 직접 설정한 알림 동작은 OS가 유지.
- 알림 확장 시 종료 버튼 노출·INMO GO3 깨움 동작·TTS 음성은 실기기 확인 필요.
