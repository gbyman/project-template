# 관리자 화면 (권한 변경 · 배치 실행 · 실행 이력) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 관리자가 화면에서 사용자 권한(USER↔ADMIN)을 바꾸고, 배치가 선언한 입력값으로 만든 폼으로 배치를 실행하며, 정기·수동 실행 이력과 단계별 결과를 보고, 멈춘 실행을 정리한다.

**Architecture:** 배치 입력값은 `ManualBatchJob.parameterSpecs()` (`BatchParam` 목록) 한 곳에 선언하고, 백엔드 `BatchParams.convert` 와 프론트 `buildParamSchema` 가 같은 규칙·문구로 검사한다. `ManualBatchJobRegistry` 가 배치 이름·Job 이름으로 찾기와 기동 검증을 맡는다. 실행·정리·권한 변경은 공용 `ActiveAdminGuard` 로 요청자를 DB 에서 다시 확인한다. 이력은 MyBatis 로 Spring Batch 메타 테이블을 직접 조회한다.

**Tech Stack:** Spring Boot 4.2 / Spring Batch 6.1 (`JobRepository`, `JobOperator.recover`) / JPA + MyBatis / PostgreSQL(Testcontainers), React 19 + TanStack Query/Table + react-hook-form/zod v4 + Vitest/MSW

**Spec:** `docs/superpowers/specs/2026-12-05-admin-console-design.md`

## Global Constraints

- 새 에러 코드 (한 번 정하면 바꾸지 않음):
  - `U003` 409 `자기 자신이나 마지막 관리자의 권한은 낮출 수 없습니다.` (`UserErrorCode.CANNOT_DEMOTE_ADMIN`)
  - `B001` 409 `이미 실행 중인 배치입니다.` (`BatchErrorCode.ALREADY_RUNNING`)
  - `B002` 409 `실행 중 상태가 아니라 정리할 수 없습니다.` (`BatchErrorCode.NOT_RUNNING`)
- 입력값 검사 문구 (백엔드 `BatchParams` ·프론트 `paramSchema.ts` 동일). 응답은 400 `C001` + `fieldErrors[0].field` = 입력값 이름:
  - `필수 값입니다.` / `정수를 입력하세요.` / `날짜 형식(yyyy-MM-dd)이 아닙니다.` / `200자 이하여야 합니다.` / `알 수 없는 입력값입니다.`
  - 범위: min·max 둘 다 `{min}~{max} 사이여야 합니다.`, min 만 `{min} 이상이어야 합니다.`, max 만 `{max} 이하여야 합니다.`
- 입력값 변환: 빈 문자열·공백만 = 값 없음. STRING 은 앞뒤 공백 제거, 최대 200자. LONG = `Long.parseLong`(앞뒤 공백 제거). DATE = `LocalDate.parse` (ISO `yyyy-MM-dd`). 변환 값은 **식별** 파라미터
- 예약 파라미터 이름: `requestedAt` (BatchJobRunner, 식별), `requestedBy` (요청자 loginId, **비식별** 문자열). 이력의 `parameters` 에서는 둘 다 뺀다
- "실행 중" 상태 = `STARTING`·`STARTED`·`STOPPING` (409 B001 판정은 `JobRepository.findRunningJobExecutions(jobName)`, 정리 가능 판정은 이 세 상태)
- 기간 검색 `[from, toExclusive)` (`CREATE_TIME`, 날짜). 프론트는 사용자가 고른 끝 날짜 + 1일을 `toExclusive` 로 보낸다
- 실행·정리·권한 변경 API 는 요청자가 DB 에서 사용 가능한 ADMIN 이 아니면 403 `A100`. 조회 API 는 토큰 역할(`/api/admin/** = ADMIN`)만
- 권한 변경 시 대상의 refresh token 전부 폐기. 로그 `[User] role changed loginId={} {}->{} by={}`, `[Batch] recovered executionId={} job={} by={}`
- 기존 API 호환: `POST /api/admin/batch/{name}` (동기, `BatchResult`)·`/{name}/async` (202, 본문 없음) 유지. `parameters(query)` 를 직접 구현한 `ManualBatchJob` 은 그대로 동작
- 공통 코드는 샘플(`sample/**`, `features/sample/**`)에 의존하지 않는다 (`make remove-samples` 후 배치 0개 → 빈 상태)
- 프론트: 색상 token class 만, API 는 `@/shared/api/client` `api` 만, 테스트는 MSW `ok`/`fail` + `renderWithProviders`
- 커밋은 로컬 `feature/admin-console` 에 task 별로. push/merge 는 사용자 요청 시

## Review Focus

- 서버가 배치 도중 죽어 STARTED 로 남은 실행 → 그 배치 실행은 409, 정리하면 FAILED 가 되고 같은 배치를 다시 실행할 수 있다 → Task 3 `recoverStuckExecutionAllowsRunAgain`
- 강등된 관리자의 남은 access token 으로 배치 실행·정리 → 403 `A100` (목록 조회는 허용) → Task 3 `demotedAdminTokenCannotRunBatch`
- 관리자 둘이 서로를 강등 (A 가 B 를 강등한 뒤 B 의 토큰으로 A 강등) → 두 번째는 403, 관리자가 남는다 → Task 2 `demotedAdminCannotDemoteOthers`
- 기간 검색 끝 날짜 경계 (`toExclusive` 자정 정확히) → 그 날짜의 실행은 빠진다 → Task 4 `periodIsFromInclusiveToExclusive`
- 이력의 "다시 실행" 이 그때의 값을 폼에 채우되 `requestedAt`·`requestedBy` 는 넣지 않는다 → Task 6 `prefills values from the execution being re-run`

---

### Task 1: 배치 입력값 선언과 레지스트리

**Files:**
- Create: `backend/src/main/java/com/project/template/batch/BatchParam.java`, `BatchParams.java`, `ManualBatchJobRegistry.java`
- Modify: `backend/src/main/java/com/project/template/batch/ManualBatchJob.java`, `BatchAdminController.java` (레지스트리 사용)
- Modify: `backend/src/main/java/com/project/template/sample/notice/batch/NoticeArchiveManualJob.java`, `backend/src/test/java/com/project/template/support/TestBatchJobConfig.java` (선언 방식으로)
- Modify: `docs/CONVENTIONS.md` (배치 절: 선언 예)
- Test: `backend/src/test/java/com/project/template/batch/BatchParamsTest.java`, `ManualBatchJobRegistryTest.java` (기존 `BatchAdminControllerTest` 의 중복 이름 테스트를 옮기고 그 파일은 삭제)

**Interfaces:**
- Produces:
  - `record BatchParam(String name, String label, String description, Type type, boolean required, String defaultValue, Long min, Long max)`, `enum Type { STRING, LONG, DATE }`
  - 팩토리: `static BatchParam longParam(String name, String label, String description, Long defaultValue, Long min, Long max)` (required = defaultValue == null, 기본값은 `String.valueOf` 로 저장 — JSON `"defaultValue":"1"`), `dateParam(name, label, description, boolean required)`, `stringParam(name, label, description, boolean required, String defaultValue)`
  - `final class BatchParams { static JobParameters convert(List<BatchParam> specs, Map<String,String> query); static void validateSpecs(String jobName, List<BatchParam> specs); }` — 위반은 `BusinessException(CommonErrorCode.INVALID_INPUT, <field>, <문구>)`, 첫 위반 하나만
  - `ManualBatchJob`: `default String label()` (= name()), `default String description()` (= ""), `default List<BatchParam> parameterSpecs()` (= List.of()), `default JobParameters parameters(Map<String,String> query)` (= `BatchParams.convert(parameterSpecs(), query)`)
  - `@Component ManualBatchJobRegistry(List<ManualBatchJob>)`: `ManualBatchJob get(String name)` (없으면 `BusinessException(NOT_FOUND)`), `Optional<ManualBatchJob> findByJobName(String springJobName)`, `List<ManualBatchJob> all()` (이름순). 생성 시 이름 중복 → `IllegalStateException("ManualBatchJob 이름 중복: <name>")`, 각 배치에 `BatchParams.validateSpecs`
  - `validateSpecs` 기동 실패(`IllegalStateException`, 메시지에 배치 이름과 입력값 이름): 입력값 이름 중복, `requestedAt`/`requestedBy` 사용, 기본값이 자기 규칙 위반, LONG 이 아닌데 min/max 지정

- [ ] **Step 1: 실패하는 테스트 작성**

`BatchParamsTest` (순수 단위):
```java
static final List<BatchParam> SPECS = List.of(
    BatchParam.longParam("days", "보관 기간", "", 365L, 1L, 3650L),
    BatchParam.dateParam("baseDate", "기준일", "", false),
    BatchParam.stringParam("memo", "메모", "", false, null));

@Test void appliesDefaultWhenMissingOrBlank() {
  assertThat(BatchParams.convert(SPECS, Map.of()).getLong("days")).isEqualTo(365L);
  assertThat(BatchParams.convert(SPECS, Map.of("days", "  ")).getLong("days")).isEqualTo(365L);
}
@Test void convertsTypesAsIdentifying() {
  JobParameters p = BatchParams.convert(SPECS, Map.of("days", " 30 ", "baseDate", "2026-12-01", "memo", " a "));
  assertThat(p.getLong("days")).isEqualTo(30L);
  assertThat(p.getLocalDate("baseDate")).isEqualTo(LocalDate.of(2026, 12, 1));
  assertThat(p.getString("memo")).isEqualTo("a");
  assertThat(p.getParameter("days").identifying()).isTrue();
}
@ParameterizedTest @CsvSource({
  "days,abc,정수를 입력하세요.", "days,0,1~3650 사이여야 합니다.", "days,3651,1~3650 사이여야 합니다.",
  "baseDate,2026-13-01,날짜 형식(yyyy-MM-dd)이 아닙니다.", "unknownKey,1,알 수 없는 입력값입니다."})
void rejectsWithFieldError(String field, String value, String reason) { /* assert BusinessException C001, getFieldErrors().get(0).field()==field, reason()==reason */ }
@Test void requiredMissing() { /* longParam(.., null default, ..) 누락 → "필수 값입니다." */ }
@Test void stringOver200() { /* "x".repeat(201) → "200자 이하여야 합니다." */ }
@Test void onlyMinOrMaxMessages() { /* min 만 → "5 이상이어야 합니다.", max 만 → "9 이하여야 합니다." */ }
@Test void validateSpecsRejectsReservedDuplicateAndBadDefault() { /* requestedBy, 중복 이름, longParam 기본 0 (min 1) → IllegalStateException */ }
```
`ManualBatchJobRegistryTest`: 이름 중복 기동 실패(기존 테스트 이전), `get("nope")` → NOT_FOUND, `findByJobName("testEchoJob")`, `all()` 이름순, 직접 `parameters()` 를 구현한 배치는 `parameterSpecs()` 가 비어도 그대로 호출된다.

- [ ] **Step 2: 실패 확인** — Run: `cd backend && ./gradlew test --tests '*BatchParamsTest' --tests '*ManualBatchJobRegistryTest'` / Expected: 컴파일 실패 (`BatchParam` 없음)

- [ ] **Step 3: 구현** — 위 Interfaces 대로. `BatchAdminController` 는 `List<ManualBatchJob>` 대신 `ManualBatchJobRegistry` 를 주입받는다. `NoticeArchiveManualJob` 은 `label()="공지 보관"`, `description()="보관 기간이 지난 공지를 보관 처리합니다."`, `parameterSpecs()=[longParam("retentionDays","보관 기간(일)","이 기간보다 오래된 공지를 보관합니다.",365L,1L,3650L)]` 으로 바꾸고 `parameters()` 구현은 지운다. `TestBatchJobConfig` 의 `test-echo` 도 `longParam("count","횟수","",1L,1L,null)` 로 바꾸고, 직접 구현 회귀용 `test-legacy` (`parameters()` 직접 구현, 빈 파라미터) 를 추가한다. `CONVENTIONS.md` 배치 절에 선언 예와 문구 규칙 한 단락.

- [ ] **Step 4: 통과 확인** — Run: `cd backend && ./gradlew test --tests '*Batch*' --tests '*NoticeArchive*'` / Expected: PASS (기존 `BatchAdminIntegrationTest`·`NoticeArchiveBatchIntegrationTest` 포함 — 400 `C001` 유지)

- [ ] **Step 5: 커밋** — `git commit -m "feat(batch): declare manual batch parameters and add job registry"`

### Task 2: 공용 관리자 확인과 권한 변경 API

**Files:**
- Create: `backend/src/main/java/com/project/template/user/ActiveAdminGuard.java`
- Modify: `user/UserAdminService.java` (`requireActiveAdmin` → guard, `changeRole`), `user/UserAdminController.java`, `user/UserErrorCode.java` (`U003`), `user/User.java` (`changeRole`), `user/dto/UserAdminDtos.java` (`RoleChangeRequest`)
- Test: `backend/src/test/java/com/project/template/user/UserRoleChangeIntegrationTest.java`

**Interfaces:**
- Produces:
  - `@Component ActiveAdminGuard { User require(); }` — `SecurityUtils.currentUserId()` 없으면 401 `UNAUTHORIZED`, DB 에서 사용 가능한 ADMIN 이 아니면 403 `FORBIDDEN(A100)`
  - `PATCH /api/admin/users/{loginId}/role` body `RoleChangeRequest(@NotNull UserRole role)` → `ApiResponse<Void>` 200
  - `UserAdminService.changeRole(String loginId, UserRole role)`, `User.changeRole(UserRole)`
- 규칙: 강등(대상이 ADMIN → USER)은 `findEnabledAdminsForUpdate()` 로 잠근 뒤 요청자가 목록에 없으면 403 `A100`, 대상이 요청자 자신이면 409 `U003`. 승격·같은 역할은 `ActiveAdminGuard.require()`. 같은 역할이면 아무것도 바꾸지 않고(토큰 폐기도 안 함) 200. 바뀌면 `refreshTokenRepository.deleteAllByUserId`

- [ ] **Step 1: 실패하는 테스트 작성** (`ApiIntegrationTestBase`)
  - `promotesUserToAdmin` — 200, DB role ADMIN
  - `demotesOtherAdmin` — 200, DB role USER
  - `cannotDemoteSelf` — 409 `U003`
  - `demotedAdminCannotDemoteOthers` — A 가 B 강등 후 B 의 기존 토큰으로 A 강등 → 403 `A100`, A 는 ADMIN 유지
  - `sameRoleIsNoOpAndKeepsSessions` — 같은 역할 200, 로그인해 받은 refresh 쿠키로 `/api/auth/refresh` 200
  - `roleChangeRevokesRefreshTokens` — 변경 후 그 refresh 쿠키로 refresh → 401
  - `userCannotChangeRole` — USER 토큰 403
  - `unknownUserIs404` — 404 `C404`
  - `missingRoleIs400` — `{}` → 400 `C001`

- [ ] **Step 2: 실패 확인** — Run: `cd backend && ./gradlew test --tests '*UserRoleChangeIntegrationTest'` / Expected: FAIL (405/404 — 엔드포인트 없음)

- [ ] **Step 3: 구현** — 기존 `UserAdminService` 의 `requireActiveAdmin()` 호출을 `activeAdminGuard.require()` 로 바꾼다 (동작 같음). `disable` 의 잠금 경로는 그대로.

- [ ] **Step 4: 통과 확인** — Run: `cd backend && ./gradlew test --tests '*UserRoleChangeIntegrationTest' --tests '*UserAdminIntegrationTest'` / Expected: PASS

- [ ] **Step 5: 커밋** — `git commit -m "feat(user): add admin role change with self-demotion guard"`

### Task 3: 배치 실행 보강 · 배치 목록 · 멈춘 실행 정리

**Files:**
- Create: `backend/src/main/java/com/project/template/batch/BatchErrorCode.java`, `batch/BatchAdminService.java`, `batch/dto/BatchDtos.java`
- Modify: `batch/BatchAdminController.java`
- Modify: `backend/src/test/java/com/project/template/support/TestBatchJobConfig.java` (`test-block`: `TestBatchGate` 가 열릴 때까지 기다리는 tasklet, `test-recover`: 즉시 끝나는 Spring Job `testRecoverJob` — 멈춘 실행 테스트 전용. `test-block` 의 Job 이름은 `testBlockJob`)
- Create (test): `backend/src/test/java/com/project/template/support/TestBatchGate.java` (static `CountDownLatch` reset/open/await(10s))
- Test: `backend/src/test/java/com/project/template/batch/BatchRunIntegrationTest.java`

**Interfaces:**
- Consumes: `ManualBatchJobRegistry`, `BatchParams`, `ActiveAdminGuard`, `BatchJobRunner.run(Job, JobParametersBuilder)`
- Produces:
  - `BatchDtos.BatchJobInfo(String name, String label, String description, String jobName, List<BatchParam> parameters, boolean running)`
  - `GET /api/admin/batch/jobs` → `ApiResponse<List<BatchJobInfo>>` (이름순)
  - `BatchAdminService.prepare(String name, Map<String,String> query) → Prepared(Job job, JobParametersBuilder params)` — 순서: guard → registry.get (404) → 변환 (400) → 실행 중이면 409 `B001` → `requestedBy` 비식별 추가. 동기·비동기 둘 다 요청 스레드에서 호출
  - `POST /api/admin/batch/executions/{id}/recover` → 200. guard → `jobRepository.getJobExecution(id)` 없으면 404 → 실행 중 상태가 아니면 409 `B002` → `jobOperator.recover(execution)` → 로그
- `BatchAdminController` 는 `BatchAdminService` 만 쓴다 (실행은 기존처럼 runner / `applicationTaskExecutor`)

- [ ] **Step 1: 실패하는 테스트 작성**
  - `listsJobsWithDeclaredParameters` — `test-echo` 의 `parameters[0]` = `{name:"count", type:"LONG", required:false, defaultValue:"1", min:1, max:null}`, `running:false`, `jobName:"testEchoJob"`
  - `declaredParamErrorHasField` — `count=0` → 400 `C001`, `fieldErrors[0].field=="count"`, reason `1 이상이어야 합니다.`
  - `legacyJobStillRuns` — `test-legacy` 동기 실행 COMPLETED
  - `runningJobIs409` — `TestBatchGate.reset()`, `test-block/async` 202, `/jobs` 의 `test-block.running` 이 true 가 될 때까지(최대 10초) 기다린 뒤 다시 실행 → 409 `B001`, `finally TestBatchGate.open()`
  - `recordsRequestedByAsNonIdentifying` — 동기 실행 응답의 `executionId` 로 `BATCH_JOB_EXECUTION_PARAMS` 조회: `requestedBy` 값 = 요청자 loginId, `IDENTIFYING='N'`
  - `recoverStuckExecutionAllowsRunAgain` — `jobRepository.createJobInstance("testRecoverJob", 고유 파라미터)` + `createJobExecution(...)` 를 STARTED·startTime 으로 `update` → `test-recover` 실행 409 `B001` → recover 200 → 그 실행 상태 FAILED·endTime 있음 → `test-recover` 실행 COMPLETED
  - `recoverFinishedExecutionIs409` — 끝난 실행 recover → 409 `B002`; 없는 id → 404
  - `demotedAdminTokenCannotRunBatch` — 관리자 토큰 발급 후 DB 에서 role USER 로 바꾸면 실행·recover 403 `A100`, `GET /jobs` 는 200
  - `userIs403` — USER 토큰으로 `/jobs`·실행 403

- [ ] **Step 2: 실패 확인** — Run: `cd backend && ./gradlew test --tests '*BatchRunIntegrationTest'` / Expected: FAIL (`/jobs` 404 등)

- [ ] **Step 3: 구현** — Interfaces 대로. `CONVENTIONS.md` 배치 절에 중복 실행 409·`requestedBy`·멈춘 실행 정리 한 줄씩.

- [ ] **Step 4: 통과 확인** — Run: `cd backend && ./gradlew test --tests '*Batch*' --tests '*NoticeArchive*'` / Expected: PASS

- [ ] **Step 5: 커밋** — `git commit -m "feat(batch): guard runs, block duplicates, list jobs and recover stuck executions"`

### Task 4: 실행 이력 조회 (MyBatis)

**Files:**
- Create: `backend/src/main/java/com/project/template/batch/mapper/BatchQueryMapper.java`, `backend/src/main/resources/mapper/batch/BatchQueryMapper.xml`
- Modify: `batch/dto/BatchDtos.java`, `batch/BatchAdminService.java`, `batch/BatchAdminController.java`
- Test: `backend/src/test/java/com/project/template/batch/BatchHistoryIntegrationTest.java`

**Interfaces:**
- Produces:
  - `BatchDtos.BatchExecutionSearch(String jobName, BatchStatus status, LocalDate from, LocalDate toExclusive)` (query string, `@ModelAttribute`)
  - `BatchDtos.BatchExecutionRow(long id, String jobName, String manualName, String status, String exitCode, LocalDateTime createTime, LocalDateTime startTime, LocalDateTime endTime, Long elapsedMs, String requestedBy, Map<String,String> parameters)` — `manualName` = `registry.findByJobName(jobName)` 의 이름 또는 null, `elapsedMs` = start·end 둘 다 있을 때만
  - `BatchDtos.BatchStepRow(String name, String status, long readCount, long writeCount, long filterCount, long skipCount, long commitCount, long rollbackCount, LocalDateTime startTime, LocalDateTime endTime, String exitMessage)` — skip = read+write+process skip 합
  - `BatchDtos.BatchExecutionDetail(BatchExecutionRow execution, String exitMessage, LocalDateTime lastUpdated, List<BatchStepRow> steps)` — `lastUpdated` = 실행·단계 `LAST_UPDATED` 중 최신
  - `GET /api/admin/batch/job-names` → `List<String>` (`BATCH_JOB_INSTANCE.JOB_NAME` distinct, 이름순)
  - `GET /api/admin/batch/executions` (`BatchExecutionSearch` + `PageQuery`, 정렬은 `JOB_EXECUTION_ID DESC` 고정) → `PageResponse<BatchExecutionRow>`
  - `GET /api/admin/batch/executions/{id}` → `BatchExecutionDetail`, 없으면 404 `C404`
- Mapper: `search(cond, offset, limit)`, `count(cond)`, `findParams(List<Long> executionIds)` → `(executionId, name, value)` 행 (예약 이름 제외는 서비스에서), `findExecution(id)`, `findSteps(id)`, `findJobNames()`. 값은 `#{}` 만

- [ ] **Step 1: 실패하는 테스트 작성**
  - `listsExecutionWithParamsAndRequester` — `test-echo?count=3` 동기 실행 → 그 id 행: `jobName testEchoJob`, `manualName test-echo`, `status COMPLETED`, `parameters == {count: "3"}` (requestedAt·requestedBy 없음), `requestedBy` = 요청자, `elapsedMs >= 0`
  - `filtersByJobNameAndStatus` — `status=FAILED&jobName=testEchoJob` 결과에 방금 실행 id 없음, `status=COMPLETED` 에는 있음
  - `periodIsFromInclusiveToExclusive` — 실행 하나의 `CREATE_TIME` 을 JdbcTemplate 로 `2001-02-03 00:00:00`, 다른 하나를 `2001-02-04 00:00:00` 로 → `from=2001-02-03&toExclusive=2001-02-04` 는 첫 번째만, `totalElements == 1`
  - `invalidStatusIs400` — `status=NOPE` → 400
  - `detailHasStepCounts` — 상세 `steps[0].name == "testEchoStep"`, `status COMPLETED`, `lastUpdated` 있음; 없는 id 404
  - `jobNamesIncludeExecutedJobs` — `job-names` 에 `testEchoJob` 포함
  - `scheduledRunHasNoRequester` — `BatchJobRunner.run` 을 직접 호출한 실행의 `requestedBy` null

- [ ] **Step 2: 실패 확인** — Run: `cd backend && ./gradlew test --tests '*BatchHistoryIntegrationTest'` / Expected: FAIL

- [ ] **Step 3: 구현** — 테이블·컬럼은 V2 대문자 이름 그대로 (`BATCH_JOB_EXECUTION e JOIN BATCH_JOB_INSTANCE i`). `requestedBy` 는 `BATCH_JOB_EXECUTION_PARAMS` 서브쿼리.

- [ ] **Step 4: 통과 확인** — Run: `cd backend && ./gradlew build` / Expected: BUILD SUCCESSFUL (전체 테스트 포함)

- [ ] **Step 5: 커밋** — `git commit -m "feat(batch): add execution history search and detail"`

### Task 5: 프론트 — 권한 변경

**Files:**
- Modify: `frontend/src/features/user-admin/api.ts` (`useChangeUserRole`), `UserAdminPage.tsx` (행 버튼 + 확인)
- Test: `frontend/src/features/user-admin/api.test.tsx` (훅), `frontend/src/features/user-admin/UserAdminPage.test.tsx` (새 파일)

**Interfaces:**
- Produces: `useChangeUserRole(): UseMutationResult<void, ApiError, { loginId: string; role: UserRole }>` → `PATCH /api/admin/users/{loginId}/role`, 성공 시 `userAdminKeys.all` invalidate
- 화면: 행 버튼 `관리자로 변경` (USER) / `사용자로 변경` (ADMIN), 자기 자신 행은 비활성 + title `자기 자신의 권한은 바꿀 수 없습니다.`. 확인 대화상자 제목 `권한 변경`, 설명 `{name}({loginId})의 역할을 {관리자|사용자}로 바꿉니다. 다시 로그인해야 반영됩니다.`, 완료 토스트 `권한을 변경했습니다.`

- [ ] **Step 1: 실패하는 테스트 작성**
  - api: `useChangeUserRole sends PATCH with role and invalidates list` (MSW 로 요청 본문 `{role:"ADMIN"}` 확인)
  - page: `promotes a user after confirming` — 목록 MSW 응답(USER 1명) → `관리자로 변경` → 대화상자 설명 문구 → 확인 → PATCH 호출
  - page: `disables role change for myself` — authStore 사용자와 같은 loginId 행의 버튼 disabled

- [ ] **Step 2: 실패 확인** — Run: `cd frontend && npx vitest run src/features/user-admin` / Expected: FAIL

- [ ] **Step 3: 구현** — 기존 `ConfirmAction` 에 `kind: 'role'` 과 `role` 추가.

- [ ] **Step 4: 통과 확인** — Run: `cd frontend && npm run typecheck && npx vitest run src/features/user-admin` / Expected: PASS

- [ ] **Step 5: 커밋** — `git commit -m "feat(frontend): change user role from the user admin page"`

### Task 6: 프론트 — 배치 관리 화면

**Files:**
- Create: `frontend/src/features/batch-admin/types.ts`, `api.ts`, `paramSchema.ts`, `BatchAdminPage.tsx`, `BatchRunDialog.tsx`, `BatchExecutionDialog.tsx`
- Modify: `frontend/src/app/router.tsx` (`admin/batch` 를 `ProtectedRoute requireAdmin` 아래), `frontend/src/layouts/AppLayout.tsx` (`{ to: '/admin/batch', label: '배치 관리', icon: <lucide 아이콘>, roles: ['ADMIN'] }`)
- Modify: `README.md` · `docs/FDE-CHECKLIST.md` (관리자 기능 한 줄)
- Test: `features/batch-admin/paramSchema.test.ts`, `api.test.tsx`, `BatchRunDialog.test.tsx`, `BatchExecutionDialog.test.tsx`, `layouts/AppLayout.test.tsx` (메뉴)

**Interfaces:**
- Consumes: Task 3·4 API 와 JSON 모양 (Java record 필드명 그대로)
- Produces (TS):
  - `types.ts`: `BatchParamType = 'STRING'|'LONG'|'DATE'`, `BatchParam`, `BatchJobInfo`, `BATCH_STATUSES` (`COMPLETED, STARTING, STARTED, STOPPING, STOPPED, FAILED, ABANDONED, UNKNOWN`), `BATCH_STATUS_LABEL` (`완료, 시작 중, 실행 중, 중지 중, 중지됨, 실패, 폐기, 알 수 없음`), `RUNNING_STATUSES = ['STARTING','STARTED','STOPPING']`, `BatchExecutionRow`, `BatchStepRow`, `BatchExecutionDetail`, `BatchExecutionSearch { jobName?: string; status?: BatchStatus; from?: string; to?: string }` (`to` 는 화면의 포함 끝 날짜)
  - `api.ts`: `batchAdminKeys` (`all`, `jobs()`, `jobNames()`, `executions(search, page)`, `execution(id)`), `useBatchJobs`, `useBatchJobNames`, `useBatchExecutions(search, page)` (`to` → `toExclusive` = 다음 날, 행에 실행 중 상태가 있으면 `refetchInterval: 5000`), `useBatchExecution(id: number|null)`, `useRunBatch()` (`POST /{name}/async`, 값은 query params, 성공 시 `batchAdminKeys.all` invalidate), `useRecoverExecution()`
  - `paramSchema.ts`: `buildParamSchema(params: BatchParam[]): z.ZodObject<Record<string, z.ZodString>>` (Global Constraints 문구 그대로, 빈 값 + 기본값 있음은 통과), `initialValues(params, from?: Record<string,string>): Record<string,string>` (from 이 있으면 그 값, 없으면 기본값, 예약 이름은 무시)
- 화면 (스펙 6절 스케치): 위는 배치 카드(라벨·이름·설명·`실행 중` Badge·[실행]), 0개면 `등록된 배치가 없습니다. ManualBatchJob 빈을 추가하세요.`. 아래는 이력 `DataTable` + 배치·상태 Select + 기간 `<Input type="date">` 두 개. 행 [상세] → `BatchExecutionDialog`, [다시 실행] (manualName 있을 때) → `BatchRunDialog` 초기값 = 그 실행 값
- `BatchRunDialog`: 타입별 입력 (LONG `type="number"`, DATE `type="date"`, STRING text), 라벨 옆 설명, 필수 표시. 제출 → `useRunBatch`, 성공 토스트 `배치를 실행했습니다. 결과는 실행 이력에서 확인하세요.`, 400 `fieldErrors` → `setError`
- `BatchExecutionDialog`: 요약·실행 값·단계 표·실패 메시지(`<details><pre>`). 실행 중 상태면 `마지막 갱신 {n}분 전` + [멈춘 실행 정리] → `ConfirmDialog` (destructive, 설명 `서버가 멈춰 끝나지 못한 실행만 정리하세요. 실제로 실행 중이면 같은 배치가 겹쳐 실행될 수 있습니다.`) → `useRecoverExecution`, 완료 토스트 `실행을 정리했습니다.`
- 상태 Badge: COMPLETED `success`, FAILED·ABANDONED `destructive`, 실행 중 `secondary`, 그 외 `outline`

- [ ] **Step 1: 실패하는 테스트 작성**
  - `paramSchema.test.ts`: 범위·정수·날짜·필수·200자 문구 (백엔드 `BatchParamsTest` 와 같은 표), 빈 값 + 기본값 통과, `initialValues` 가 `requestedAt`·`requestedBy` 를 넣지 않음
  - `api.test.tsx`: `useBatchExecutions sends toExclusive as the day after to`, `useRunBatch posts values as query params and invalidates`, `useRecoverExecution posts recover`
  - `BatchRunDialog.test.tsx`: `renders inputs from declared parameters`, `shows range error before sending`, `maps server field errors`, `prefills values from the execution being re-run`
  - `BatchExecutionDialog.test.tsx`: `shows step counts and failure message`, `offers recover only for running executions and confirms first`
  - `AppLayout.test.tsx`: 배치 관리 메뉴가 ADMIN 에게만

- [ ] **Step 2: 실패 확인** — Run: `cd frontend && npx vitest run src/features/batch-admin src/layouts` / Expected: FAIL (모듈 없음)

- [ ] **Step 3: 구현** — `features/user-admin` 의 구조·`clean` 패턴을 따른다.

- [ ] **Step 4: 통과 확인** — Run: `cd frontend && npm run typecheck && npm run lint && npm test && npm run build` / Expected: 모두 통과. 이어서 Run: `./scripts/test-remove-samples.sh` / Expected: `failed: 0`

- [ ] **Step 5: 커밋** — `git commit -m "feat(frontend): add batch admin page with run form, history and recover"`
