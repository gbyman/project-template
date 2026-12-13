# /simplify 7차 (전체 소스) 체크리스트

기준: `main` `e9d5652`. 리뷰 4관점(재사용·단순화·효율·근본 수정 위치) 결과 중 적용할 것.
동작을 바꾸지 않는 정리만 한다. 항목마다 테스트 → 수정 → 커밋.

## 적용
- [x] S1 감사 로그 외부 보관: 실행마다 마지막 보관 파일을 한 번만 검증 (파일마다 디렉터리 목록·HMAC 재계산 제거)
- [x] S2 검색어 공백 정리를 한 곳에서: backend 요청 파라미터 trim(빈 값 → null), frontend `useListSearch` 가 문자열 조건 trim → 화면별 `normalize` 3곳 제거
- [x] ~~S3 LIKE `ESCAPE '!'` 컨벤션 테스트~~ - 건너뜀: `MyBatisSqlConventionTest` 가 이미 모든 LIKE 의 `ESCAPE '!'` 를 강제한다 (오탐)
- [x] S4 코드 포인트 길이·자르기 helper (`Texts.length`·`Texts.truncate`) 로 중복 제거, 감사 로그 컬럼 자르기도 코드 포인트 기준
- [x] ~~S5 mutation 의 빈 `catch` 3곳 → `mutate(vars, { onSuccess })`~~ - 되돌림: 호출별 `onSuccess` 는 화면이 닫히거나 같은 mutation 을 다시 부르면 실행되지 않아 성공 토스트·닫기가 사라질 수 있다 (코드 리뷰 지적)
- [x] S6 `AccessReasonDialog` 필드 오류 매핑을 `applyFieldErrors` 로
- [x] S7 숫자 포맷터 `formatNumber` 를 `format.ts` 로 옮기고 `formatCurrency` 가 재사용
- [x] ~~S8 배치 실행 후 작업 이름 목록 invalidate 제외~~ - 건너뜀: 처음 실행한 작업은 이름 목록에 새로 생기므로 지금 동작이 맞다 (오탐)
- [x] S9 샘플 공지 상세 조회: UPDATE 먼저(0건이면 404) → SELECT 한 번
- [x] S10 죽은 코드: `Attachment.isTemporary`, `parseEnumParam`·`parseBooleanParam` export 제거(실수하기 쉬운 API)

## 건너뜀 (이유)
- README 에 소개된 템플릿 부품(`useCopyToClipboard`, `useDebounce`, `EmptyState`, Tabs·Tooltip, `hasRole`) 과 범용 유틸(`DateTimeUtils`, `PageQuery.of/toPageable`, `ExcelImporter.Row.longVal`) - 아직 쓰는 곳이 없어도 템플릿이 제공하는 API
- `NoticeService.createAndCount` - CLAUDE.md flush 규칙 시연용 샘플
- `BatchRunDialog` 구조 변경, `useIdleTimeout` 반환값·타이머 - 동작이 바뀔 위험 대비 이득이 작다
- 배치 화면 폴링 통합, `ActiveAdminGuard` 조회 합치기, `JobOperator` 재사용, 더미 bcrypt 지연 생성 - 영향이 미미
- `LoginPage` 오류 문구 → `errorMessage` (traceId 가 붙어 문구가 바뀜), `fieldError` helper (화면마다 고르는 규칙이 다름), `stream.ts` URL 결합 - 이득이 작음
- 로그아웃 실패 `catch` - mutation 이 아니고 실패 시 안내 문구가 의도된 동작

## 검증
- [x] backend `./gradlew build` (416 통과, MySQL 전용 2 건너뜀)
- [x] frontend typecheck · lint · test(324) · build

## /code-review 후속
- [x] 검색 조건 trim 을 객체 바인딩(@ModelAttribute)으로 한정 - 경로 변수 공백이 null 이 되어 404 대신 400 이 나던 회귀 (important)
- [x] `Texts.length` null 안전, 샘플 자르기 한 번만 세기, 외부 보관 체크포인트 검증 범위 주석
- [x] S5 되돌림, 테스트 파일 빈 줄 정리
