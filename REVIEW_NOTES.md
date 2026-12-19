# 사전 코드 검수 기록
- NavNotificationListenerService: onNotificationPosted 예외 차단(try/catch), deduplicator @Volatile
- HudFormatter.truncate: 서로게이트 쌍 분할 방지
- build.yml: timeout-minutes 30 추가 (Gradle 캐시 비활성/retention-days 1/pages·id-token 권한은 이미 적정)
- 검증: HudFormatterTest 3건 수동 추적 통과, AGP 8.7.3/Gradle 8.9/Kotlin 2.0.21/API 35 호환
