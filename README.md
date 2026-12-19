# INMO HUD Bridge (Android)

네이버 지도, 카카오맵, 티맵, OsmAnd의 Android 길안내 알림을 가로채 **INMO GO3** 단색 HUD에 읽기 좋은 짧은 문구로 변환해 재발송하는 경량 브리지 앱입니다.

## 1. GitHub Actions + GitHub Pages 자동 빌드 (안드로이드 스튜디오 불필요)

1. 이 저장소를 GitHub **Public** 저장소로 생성하고 푸시합니다. (민감 정보 없음)
2. GitHub 저장소 `Settings > Pages > Source`를 **GitHub Actions**로 설정합니다.
3. `.github/workflows/build.yml`이 자동으로 단위 테스트 + Debug APK를 빌드하고, `https://<계정명>.github.io/<저장소명>/` 페이지에 모바일 다운로드 버튼을 배포합니다.
   - Gradle 캐시 비활성화 및 Pages 아티팩트 `retention-days: 1` 적용으로 GitHub 무료 Actions 스토리지(500MB) 부담을 최소화했습니다.

## 2. Galaxy S25 Ultra 설치 및 INMO Global 설정

1. 배포된 GitHub Pages 주소에서 **APK 다운로드** 후 설치합니다.
2. **INMO HUD Bridge** 실행 후 상단 버튼 2개로 권한을 허용합니다.
   - `알림 접근 허용` → 알림 접근 권한 목록에서 **INMO HUD Bridge** 활성화
   - `알림 게시 허용` → Android 알림 권한 허용
3. **INMO Global** 앱 → 알림 설정에서 **INMO HUD Bridge**만 ON, 원본 지도 앱은 OFF로 둡니다.
4. **테스트 HUD** 버튼을 눌러 INMO GO3 화면 표시를 확인합니다.
