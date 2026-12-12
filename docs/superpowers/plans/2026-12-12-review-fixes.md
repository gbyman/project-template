# 2026-12-12 리뷰 important 9건 수정 체크리스트

브랜치: `fix/review-important`. 항목마다 실패하는 테스트 먼저 → 수정 → 통과 확인 후 체크.

## Backend
- [x] B1 감사 기록 NUL 문자로 insert 실패 → 기록 유실 (`AuditLogWriter.sanitize`)
- [x] B2 `User` 전체 컬럼 UPDATE 로 관리자 비활성화/권한 변경이 덮어써짐 (`@DynamicUpdate`)
- [x] B3 목록 감사 대상 100개/2000자 절단 → 대상자 누락 (`AuditLogInterceptor.joinTargets`, `target_ids` 컬럼)
- [x] B4 감사 쓰기 advisory lock 대기 중 커넥션 점유 → 풀 고갈 (`AuditLogWriter.write`)

## Frontend
- [ ] F1 조회 실패가 "데이터 없음"으로 보임 (목록·대시보드·배치 실행 다이얼로그)
- [ ] F2 폼에 없는 필드의 서버 오류가 어디에도 안 보임 (`applyFieldErrors` / 전역 토스트)
- [ ] F3 refresh 실패면 무조건 로그아웃 (401/403 만 세션 삭제)
- [ ] F4 `crypto.randomUUID` 없는 HTTP 환경에서 모든 API 실패 (`newTraceId` fallback)
- [ ] F5 마지막 페이지가 비면 빈 화면에 멈춤 (pageIndex clamp)

## 검증
- [ ] `cd backend && ./gradlew build`
- [ ] `cd frontend && npm run typecheck && npm run lint && npm test && npm run build`
