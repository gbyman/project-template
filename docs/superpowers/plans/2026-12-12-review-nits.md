# 2026-12-12 리뷰 nit 10건 수정 체크리스트

브랜치: `fix/review-nits`. 항목마다 실패하는 테스트 먼저 → 수정 → 통과 확인 후 체크 (문서만 바꾸는 N5 제외).

## Backend
- [x] N1 `ParallelUtils` 가 제출 순서로 기다려 먼저 끝난 실패를 늦게 알고 나머지를 취소하지 않음
- [x] N2 잠긴 계정의 로그인 응답(A102·bcrypt 생략)으로 계정 존재 여부가 드러남 → 같은 응답(A003)·같은 비용
- [x] N3 `LoginRequest.loginId` 형식 검사 없음 → 개행으로 로그 위조, 비밀번호 오입력이 감사 기록에 남음 (`LOGIN_ID_REGEX`)
- [x] N4 업로드 파일명(255)·Content-Type(100) 길이 초과 → 500, 저장 중 실패 시 쓰다 만 파일 남음
- [x] N5 `forward-headers-strategy: framework` 는 X-Forwarded-For 를 믿음 → 프록시가 덮어써야 한다는 계약 문서화
- [x] N6 서비스 `@Transactional(readOnly = true)` 기본 규칙 위반 (`AdminAccountService`, `AuthService`) → 컨벤션 테스트

## Frontend
- [x] N7 배치 "N분 전"이 브라우저 시간대 기준 · 갱신 시각 없으면 "- 분 전" / 감사 기본 기간 today()·daysAgo() 도 KST 로
- [x] N8 다운로드 직후 blob URL 해제(Safari 실패) · 잘못된 `filename*` 디코드 예외
- [x] N9 페이지·정렬 변경이 입력 중인 검색어를 지움 (`useListSearch`)
- [x] N10 공지 삭제·로그아웃 실패 시 처리되지 않은 rejection

## 검증
- [x] `cd backend && ./gradlew build`
- [x] `cd frontend && npm run typecheck && npm run lint && npm test && npm run build`
