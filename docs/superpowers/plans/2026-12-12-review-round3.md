# 2026-12-12 리뷰 3차 16건 수정 체크리스트

브랜치: `fix/review-round3` (worktree `../project-template-round3` - 다른 세션이 원래 작업 트리를 쓰는 중).
항목마다 실패하는 테스트 먼저 → 수정 → 통과 확인 후 체크. stage 는 고친 파일 경로만.

## Backend
- [x] B1 공지 조회가 수정자·수정 시각을 바꾸고 동시 조회 시 조회수 유실 (원자적 증가)
- [x] B2 비밀번호 변경 성공 시 로그인 실패 횟수 초기화 안 됨
- [x] B3 `@PreAuthorize` 403 이 ACCESS_DENIED 감사 기록에 안 남음
- [x] B4 생성기가 직접 던진 `StreamCancelledException` → done/error 없이 스트림이 남음
- [x] B5 배치가 FAILED 로 끝나도 BATCH_RUN 감사가 SUCCESS
- [x] B6 사용자·공지 검색어의 `%`·`_` 가 와일드카드로 동작 (LIKE escape)
- [x] B7 `MaskingUtils` 가 값 안의 `\"` 에서 멈춰 비밀번호 뒷부분 노출
- [x] B8 엑셀 조회가 시작부터 실패하면 xlsx 헤더로 오류 JSON 이 내려감

## Frontend
- [x] F1 로그아웃 요청 실패가 정상 로그아웃처럼 보이고 새로고침 시 세션 복구됨
- [x] F2 폴링 재조회 실패마다 토스트가 쌓임
- [x] F3 기본값 있는 필터를 "전체"로 비울 수 없음 (parse 의 빈 값 vs 없음)
- [x] F4 공지 상세 재조회 실패가 받은 내용을 오류로 덮음
- [x] F5 무결성 확인 31일 검사가 빈 날짜를 백엔드와 다르게 판단 · 기간이 바뀌어도 이전 결과가 남음
- [x] F6 다이얼로그 오버레이 색 하드코딩 (`bg-black/50`) → token
- [x] F7 "다시 실행"이 배치를 못 찾으면 아무 반응 없음
- [x] F8 URL `size` 를 아무 양수나 받음 → 허용 값으로 제한

## 검증
- [x] `cd backend && ./gradlew build`
- [x] `cd frontend && npm run typecheck && npm run lint && npm test && npm run build`
