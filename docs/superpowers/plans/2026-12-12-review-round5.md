# 2026-12-12 리뷰 5차 15건 수정 체크리스트

브랜치: `fix/review-round5` (worktree `../project-template-round5`).
important 먼저. 항목마다 실패하는 테스트 먼저 → 수정 → 통과 → 체크 → 커밋 (사용량 제한으로 멈춰도 이어가기 위해).
커밋 직전 `git diff --cached --stat` 확인. merge 전에 main 의 최신 V 번호를 다시 확인 (다른 세션이 마이그레이션을 추가할 수 있음).

## Important (앞 라운드에서 생긴 것 먼저)
- [x] I1 `SECRET_JSON_FIELD` 가 긴 값에서 StackOverflowError → 감사 기록 유실 (정규식 + writer 가 Error 도 잡기)
- [x] I2 바인딩 실패(typeMismatch) 기본 메시지에 입력값 포함 → 응답·로그 노출
- [x] I3 늦은 refresh 응답 처리(SESSION_ENDED)가 다시 `clear()` → loggedOut 해제·새 세션 삭제
- [x] I4 `EMAIL` 정규식 제곱 시간 (긴 입력으로 CPU 소모)

## Pre-existing
- [x] P1 첨부 다운로드·공지 수정/삭제의 관리자 허용이 토큰 역할만 봄 → P3 로 해결 (역할 변경 시 예전 토큰 401)
- [x] P2 refresh token 재사용 감지 없음 → `rotated_at`, grace 뒤 재사용이면 그 사용자 토큰 전부 폐기 (V9)
- [x] P3 비밀번호 초기화 등 뒤에도 기존 access token 유효 → `users.session_version` + 토큰 `sv` claim 비교 (V9, iat 는 초 단위라 버전 번호로)

## Nit
- [ ] N1 `AuditArchiveScheduler` 에 `lockAtLeastFor` 없음
- [ ] N2 관리자 사용자 목록·엑셀의 이름·이메일 비마스킹 → 의도한 예외로 문서화
- [ ] N3 이미 갱신된 토큰이 있는데 늦은 401 이 refresh 를 또 보냄
- [ ] N4 조건 그대로 "조회"가 활성 쿼리 전부를 다시 읽음 → 목록 쿼리만
- [ ] N5 URL 날짜 값 형식 검사 없음 ("Invalid Date" 전송)
- [ ] N6 분류·페이지 크기 Select 에 접근 가능한 이름 없음
- [ ] N7 스트림 중 error 이벤트 status 200 · 401 첫 응답 본문 미정리
- [ ] N8 감사 로그·배치 타입이 손으로 작성됨 → `schema.d.ts` 생성 타입

## 검증
- [ ] `cd backend && ./gradlew build`
- [ ] `cd frontend && npm run typecheck && npm run lint && npm test && npm run build`
