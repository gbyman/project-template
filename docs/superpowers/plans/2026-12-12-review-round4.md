# 2026-12-12 리뷰 4차 16건 수정 체크리스트

브랜치: `fix/review-round4` (worktree `../project-template-round4` - 다른 세션이 원래 작업 트리를 쓰는 중).
important 먼저. 항목마다 실패하는 테스트 먼저 → 수정 → 통과 확인 → 체크 → 커밋 (사용량 제한으로 멈춰도 이어가기 위해).
stage 는 고친 파일 경로만.

## Important
- [x] I1 검증 오류가 `rejectedValue` 를 로그·응답에 남김 → 아이디 칸에 친 비밀번호 노출 (`GlobalExceptionHandler`)
- [x] I2 강등·사용 중지된 관리자가 남은 토큰으로 개인정보 조회·엑셀 (`ActiveAdminGuard` 를 관리자 조회에도)
- [x] I3 로그아웃 뒤 늦게 도착한 refresh 응답이 세션을 되살림 (`refreshAccessToken` 세션 세대)

## Backend nit
- [ ] B1 응답이 이미 나간 뒤 실패해도 감사 SUCCESS (`ERROR_CODE_ATTRIBUTE` 도 실패로)
- [ ] B2 로그인 실패·403 감사 기록 폭주 (속도 제한)
- [ ] B3 `[REQ]` 로그에 userId 없음 (필터 순서)
- [ ] B4 텍스트 로그 스택트레이스 마스킹 안 됨
- [ ] B5 타입 불일치 값·없는 경로를 제어문자 그대로 로그 (로그 위조)
- [ ] B6 `AuditArchiveProperties`·`NoticeArchiveProperties` 가 `AppProperties` 밖
- [ ] B7 `AesGcmCipher.decrypt` 짧은 암호문 → `BufferUnderflowException`

## Frontend nit
- [ ] F1 조건 그대로 "조회"를 누르면 다시 읽지 않음
- [ ] F2 비활성 버튼 `title` 설명이 안 보임
- [ ] F3 모바일 메뉴를 연 채 화면을 넓히면 오버레이가 남음
- [ ] F4 API 오류가 아닌 JS 예외 메시지가 사용자에게 보임
- [ ] F5 공지 목록 작성일 입력칸에 접근 가능한 이름 없음
- [ ] F6 현재 페이지가 스크린리더에 안 알려지고, 클릭 행을 키보드로 못 엶

## 검증
- [ ] `cd backend && ./gradlew build`
- [ ] `cd frontend && npm run typecheck && npm run lint && npm test && npm run build`
