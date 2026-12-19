# INMO HUD Bridge v0.3 (TMAP + 카카오맵)

- **TMAP**: 도보 보행자 경로안내
- **카카오맵**: 도보 · 자전거 · 대중교통 REST API
- **HUD 표시 커스텀 (모두 개별 ON/OFF)**:
  1. 한 줄 텍스트 경로 요약 (`▲ 40m → ↱ 우회전 → ◎`)
  2. 상세 텍스트 안내 (도로명 · 거리 · 정류장)
  3. 주변 지도 이미지 (`BigPictureStyle`, TMAP / 카카오맵 Static Map)
- **고정 서명키 지원**: GitHub Secrets(`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) 등록 시 기존 앱을 삭제하지 않고 덮어쓰기 업데이트 가능.
