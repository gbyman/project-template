# CLAUDE.md — 프로젝트 규칙 (AI 코딩 도구용)

이 파일은 Claude Code 등 AI 도구가 코드를 생성할 때 따라야 할 규칙이다. 사람도 동일하게 따른다.
상세 근거는 `docs/CONVENTIONS.md`.

## 스택
- Backend: Java 25, Spring Boot 4.2, Gradle(Kotlin DSL), JPA(Hibernate 7) + MyBatis, PostgreSQL, Flyway, Spring Batch 6
- Frontend: React 19 + TypeScript, Vite, Tailwind v4, shadcn 방식 컴포넌트(Radix), TanStack Query/Table, react-hook-form + zod
- 공식 문서 참고: 최신 라이브러리 API(Spring Boot 4.2, Spring Security 7, React 19, React Router v7, Tailwind v4 등) 구현·업그레이드 시 `context7` MCP 가 연결돼 있으면 최신 공식 문서를 먼저 조회한다 (`.mcp.json` · `.codex/config.toml`).

## 새 도메인 추가 절차 (기존 도메인 구조를 따른다)
1. 백엔드는 기존 도메인 패키지 구조를 복사: `domain/`(Entity, Repository, ErrorCode) · `mapper/` · `dto/` · `service/` · `web/`
2. 테이블은 `db/migration/V{n}__설명.sql` **새 파일**로 추가 (기존 V 파일 수정 금지). MySQL 도 지원하면 `db/mysql/migration` 에도 같은 번호로 - `./gradlew mysqlTest` 가 두 스키마의 테이블·컬럼을 비교
3. 프론트는 기존 feature 폴더 구조를 복사: `types.ts` · `api.ts`(query key factory) · `*Page.tsx` · `*Dialog.tsx`
4. 라우트는 `src/app/router.tsx`, 메뉴는 `src/layouts/AppLayout.tsx` 의 `MENUS`

<!-- >>> sample -->
처음에는 샘플 `backend/.../sample/notice`, `frontend/src/features/sample/notice` 가 그 구조다.
첫 도메인을 만든 뒤 `make remove-samples` 로 샘플을 지운다 (공통 코드는 샘플에 의존하지 않는다).
<!-- <<< sample -->

## Backend 규칙
- 응답은 항상 `ApiResponse<T>`. 목록은 `PageResponse<T>`. 엔티티를 응답으로 직접 반환 금지 → DTO(record)
- 컨트롤러 응답 작성: `import static com.project.template.common.api.ApiResponse.ok;` → `return ok(data);` / `return ok();` (주입·상속 방식 쓰지 않음). 위반 시 `ControllerResponseConventionTest` 실패
- 예외는 `throw new BusinessException(XxxErrorCode.YYY)`. try-catch 로 삼키지 않는다. 직접 `ResponseEntity` 에러 생성 금지
- 스트림 응답(SSE): `import static com.project.template.common.api.SseStream.stream;` → `return stream(out -> ... out.delta(text));` (`produces = TEXT_EVENT_STREAM_VALUE`, 반환 `SseEmitter`). `StreamCancelledException` 은 잡지 않는다. 스트림 작업 안에서 긴 트랜잭션 금지
- **JPA vs MyBatis**: 단건 조회/등록/수정/삭제 = JPA, 목록 검색·통계·엑셀·복잡한 조인 = MyBatis
- 같은 트랜잭션에서 JPA 변경 후 MyBatis 조회 시 `saveAndFlush()` 또는 `em.flush()` 먼저
- MyBatis: 값은 `#{}` 만. `${}` 는 정렬 컬럼 whitelist(`PageQuery.safeSort`) 통과 값에만. record 파라미터의 `<if test>` 는 `cond.field()` 형태
- 서비스 클래스는 `@Transactional(readOnly = true)` 기본, 쓰기 메서드만 `@Transactional`
- 엔티티 변경은 setter 대신 의미 있는 메서드(`update()`, `archive()`)
- 비동기는 `@Async` 또는 `ParallelUtils` (MDC 전파됨). `new Thread()` / `Executors` 직접 생성 금지
- 정기 작업은 `@Scheduled` + `@SchedulerLock` 필수. 대량 처리는 Spring Batch Job + `BatchJobRunner` (관리자 수동 실행이 필요하면 `ManualBatchJob` 빈)
- 로그: `@Slf4j`, 파라미터는 `{}` placeholder. 개인정보는 로그에 남기지 않는다(마스킹은 최후 방어선)
- 개인정보 컬럼은 `@Convert(converter = EncryptedStringConverter.class)`, 응답 노출 시 `MaskingSerializers`
- 시간은 `LocalDateTime`(KST). 기간 검색은 `[from, toExclusive)` - 검색 record 가 `DateRangeCondition` 구현 (`#{cond.fromDateTime}`, `#{cond.toExclusiveDateTime}`)
- MyBatis 목록은 `PageResponse.of(rows, page, () -> mapper.count(cond))` (마지막 페이지면 count 생략)
- 설정값은 `AppProperties`(`app.*`) 에 추가하고 환경변수로 주입. 코드에 하드코딩 금지
- Spring Security 7.1+: `@AuthenticationPrincipal Jwt` 동작 안 함 → `SecurityUtils.currentUserId()`
- 권한은 백엔드에서 강제(프론트 가드·버튼 숨김은 UX 용). 수정/삭제는 서비스에서 작성자 또는 ADMIN 확인. 비공개 데이터는 404, 공개 데이터는 403. 권한 테스트는 `ApiIntegrationTestBase` 로
- 첨부 다운로드 허용 규칙은 `AttachmentAccessPolicy` bean 으로 추가 (FileController 의 권한 검사 제거 금지)
- 개인정보를 보여주거나 내려주는 API·관리자 변경 API 는 컨트롤러에 `@AuditLog(action = AuditActions.XXX, targetType, target)`. 목록 대상은 `AuditContext.targets(...)`. 개인정보 다운로드는 `requireReason = true` (`docs/CONVENTIONS.md` 감사 로그)
<!-- >>> sample -->
- 권한 예: 샘플 `NoticeService#update`, `NoticeAccessIntegrationTest`
<!-- <<< sample -->

## Frontend 규칙
- API 호출은 `@/shared/api/client` 의 `api.get/post/...` 만 사용 (axios 직접 생성 금지)
- 서버 상태는 TanStack Query, 클라이언트 전역 상태만 zustand. `useEffect` 로 fetch 금지
- 스트림 응답은 `useSseStream`(내부 `streamSse`, fetch) 사용 — TanStack Query 예외. 테스트는 `@/test/sse` 헬퍼
- query key 는 feature 의 `xxxKeys` factory 로. mutation 성공 시 해당 key invalidate
- 에러: mutation 에러 토스트는 전역 처리됨. 폼은 `catch (e) { applyFieldErrors(e, setError) }`(`@/shared/lib/form`)로 `fieldErrors` 를 칸에 매핑. 폼에 없는 칸의 오류가 올 수 있으면 3번째 인자로 화면의 칸 이름 목록 (그 밖은 토스트). 첫 조회 실패는 토스트가 없으므로 화면이 `error` 를 보인다 (`DataTable error={error}`, 그 외 `QueryError`)
- UI 는 `@/shared/ui` 컴포넌트 사용. 색상은 token class(`bg-primary`, `text-muted-foreground`)만, hex/임의 색 금지
- 목록 화면은 `DataTable`(서버 페이징) + `useListSearch`(검색폼·페이지 상태, `{...tableProps}`). 검색폼은 `FormField` · `FilterSelect`("전체" 포함 선택) · `SearchActions`. URL 복원 `parse` 의 enum·boolean·날짜는 `enumParam`·`booleanParam`·`dateParam`(빈 값 = 전체, `?? 기본값` 금지), 목록 쿼리 key 는 `listKey: xxxKeys.lists()`. 쿼리 파라미터는 `cleanParams`, 기간이 있으면 `rangeParams`(to → toExclusive), 변경 mutation 은 `useInvalidatingMutation(xxxKeys.all, fn)`. 전체 데이터 스크롤만 `VirtualTable`
- 폼은 react-hook-form + zod. 검증 규칙은 백엔드 Bean Validation 과 맞춘다
- 엑셀은 서버 다운로드(`downloadFile`). 프론트에서 엑셀 생성 금지. 개인정보 다운로드는 `AccessReasonDialog` 로 사유를 받아 `downloadFile(..., { reason })`
- 타입: 가능하면 `npm run gen:api` 생성 타입(`schema.d.ts`) 사용. `any` 금지
- 테스트: API 는 MSW(`@/test/server` 의 `ok`/`fail`)로 응답, axios mock 금지. 렌더는 `renderWithProviders`. 새 도메인은 api 훅 + 폼 Dialog 테스트 추가
<!-- >>> sample -->
- 테스트 예: 샘플 `features/sample/notice/*.test.tsx`
<!-- <<< sample -->

## 검증 명령
- Backend: `cd backend && ./gradlew build` (Docker 없으면 `-PexcludeIntegration`)
- Frontend: `cd frontend && npm run typecheck && npm run lint && npm test && npm run build`
