# 샘플 제거 (`make remove-samples`) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `make remove-samples` 한 번으로 샘플(공지·AI 어시스턴트·대용량 그리드·샘플 대시보드)을 폴더 삭제 + 표시 블록 삭제만으로 지우고, 지운 뒤에도 백엔드 빌드·테스트와 프론트 검사가 통과하며 공통 기능 테스트는 그대로 남는다.

**Architecture:** 먼저 공통 코드·테스트를 샘플에서 떼어낸다 (테스트 전용 `/api/test/**` 컨트롤러, `ManualBatchJob` 으로 일반화한 배치 API, 샘플 패키지 안으로 옮긴 샘플 설정). 그다음 샘플을 `<base>/sample/`, `mapper/sample/`, `features/sample/` 폴더로 모으고 공통 파일의 샘플 줄에 표시를 붙인다. 마지막으로 `scripts/remove-samples.sh` 가 폴더와 표시 블록을 지우고 `notice` DROP 마이그레이션을 새 V 파일로 만들며, CI 가 실제로 지운 뒤 전체 빌드를 돌린다.

**Tech Stack:** Spring Boot 4.2 / Spring Batch 6 / MyBatis / Flyway, React 19 + React Router + Vitest/MSW, bash 3.2 + perl, GitHub Actions

**Spec:** `docs/superpowers/specs/2026-12-03-remove-samples-design.md`

## Global Constraints

- 제거는 **폴더 삭제 + 표시 블록 삭제** 만. 공통 파일의 임의 텍스트 치환 금지
- 표시 문자열 (스크립트·테스트·문서가 같은 값):
  - 블록: 한 줄에 `>>> sample` 이 있는 줄부터 `<<< sample` 이 있는 줄까지 (양 끝 포함). 주석 문법은 파일 종류대로
    `# >>> sample` / `# <<< sample` (yml), `-- >>> sample` / `-- <<< sample` (sql), `<!-- >>> sample -->` / `<!-- <<< sample -->` (md)
  - 한 줄: ts/tsx 에서 줄 끝이 `// sample` (뒤 공백 허용)인 줄
  - 표시 검색 범위: git 이 관리하는 `backend/src`, `frontend/src`, `CLAUDE.md`, `README.md`, `docs/` (단 `docs/superpowers/` 제외)
- 삭제 폴더: `<base>/sample/` (main·test java, `<base>` = `@SpringBootApplication` 클래스가 있는 패키지 폴더), `backend/src/main/resources/mapper/sample/`, `frontend/src/features/sample/`
- 새 마이그레이션: `backend/src/main/resources/db/migration/V{현재 최대 V 번호 + 1}__drop_sample_tables.sql`, 내용 `DROP TABLE IF EXISTS notice;`. 기존 V 파일 수정 금지
- 샘플 폴더 밖 `backend/src/main` (V1 제외, 표시 블록 제외)에 `notice` 테이블 참조가 있으면 V 파일을 만들지 않고 이유 출력
- 샘플 URL 유지: `/notices`, `/assistant`, `/examples/virtual-table`, `POST /api/admin/batch/notice-archive?retentionDays=` (1~3650, 기본 365). 샘플 대시보드는 `/sample/dashboard`
- 배치 수동 실행: `POST /api/admin/batch/{name}` (200, `BatchResult`), `POST /api/admin/batch/{name}/async` (202). 없는 이름 404 (`C404`), 잘못된 파라미터 400 (`C001`)
- `remove-samples.sh`·`test-remove-samples.sh` 에 템플릿 고유 이름(`project-template`, `com.project.template`, `com/project/template`) 을 쓰지 않는다 (`make init` 후에도 동작해야 하므로 패키지는 탐색)
- 셸 스크립트는 macOS 기본 bash 3.2 호환 (`mapfile`·연관 배열 금지), 파일 편집은 perl
- 문서: "샘플 있음/없음" 두 문장을 동시에 두지 않는다. 샘플 파일·클래스를 직접 가리키는 줄만 표시 블록으로 감싼다. 표시 주석은 표·목록·코드 블록 **밖** 독립 줄에 둔다 (렌더링 깨짐 방지)
- 커밋은 로컬 `feature/remove-samples` 브랜치에 task 별로. push/merge 는 사용자 요청 시

## Review Focus

- 짝이 맞지 않는 표시(`>>> sample` 만 있고 닫힘 없음, 닫힘이 먼저, 중첩) → **아무 파일도 바꾸기 전에** 파일:줄과 함께 거부 → Task 7 `refuses unbalanced markers without changing files`
- 사용자가 만든 첫 도메인이 아직 샘플을 import (예: `features/sample/notice/types`, `sample.notice.domain.NoticeCategory`) → "완료" 를 출력하지 않고 남은 참조 + 되돌리기 명령, 종료 코드 1 → Task 7 `fails with revert hint when user code still imports a sample`
- 비동기 배치 실행에 잘못된 파라미터 → 202 를 주고 백그라운드에서 실패하는 대신 요청 시점에 400 → Task 3 `asyncRunWithInvalidParams_is400NotAccepted`
- 같은 이름의 `ManualBatchJob` 두 개 → 기동 시 이름을 담은 오류로 실패 (나중에 엉뚱한 Job 실행 방지) → Task 3 `duplicateNames_failAtStartup`
- 사용자 코드의 평범한 주석(`// sample data`, `# sample rate`)과 `docs/superpowers/` 의 표시 문자열은 지우지 않음 → Task 7 `keeps user lines and docs/superpowers untouched`

---

### Task 1: 테스트 전용 API 로 보안·응답 형식 테스트 분리

**Files:**
- Create: `backend/src/test/java/com/project/template/support/TestApiController.java`
- Modify: `backend/src/test/java/com/project/template/security/SecurityIntegrationTest.java` (`/api/notices` 사용 테스트)
- Modify: `backend/src/test/java/com/project/template/common/api/ApiResponseContractIntegrationTest.java`
- Modify: `backend/src/test/java/com/project/template/common/logging/RequestLoggingFilterTest.java:47,55` (경로 문자열만)
- Modify: `backend/src/test/java/com/project/template/ApiIntegrationTestBase.java:18` (주석 예시 경로)

**Interfaces:**
- Produces: `TestApiController` (`@RestController @RequestMapping("/api/test")`, test 소스에만 존재, 기본 스캔으로 모든 `@SpringBootTest` 에 등록):
  - `GET /api/test/items/{id}` → `id == 404` 이면 `throw new BusinessException(CommonErrorCode.NOT_FOUND)`, 아니면 `ok(new TestItem(id, "item-" + id))`
  - `GET /api/test/items` (`page`, `size`) → `ok(PageResponse.of(List.of(...), query, total))` (기존 `PageQuery` 바인딩 방식 그대로)
  - `POST /api/test/items` `@ResponseStatus(CREATED)`, `@Valid @RequestBody TestItemRequest(@NotBlank @Size(max = 50) String name)` → `ok(1L)`
  - `PUT /api/test/items/{id}` → `ok()` (data 없음)
  - `DELETE /api/test/items/{id}` `@PreAuthorize("hasRole('ADMIN')")` → `ok()`
  - 응답 작성은 `import static ...ApiResponse.ok;` 규칙 그대로 (`ControllerResponseConventionTest` 가 이 컨트롤러도 검사)

- [ ] **Step 1: 테스트를 `/api/test/**` 로 바꾼다 (RED)**
  - `SecurityIntegrationTest` Authentication 묶음: `get("/api/notices")` → `get("/api/test/items")`. `userCannotDeleteNotice_methodSecurity` → `userCannotCallAdminOnlyMethod_methodSecurity`: USER 로 `delete("/api/test/items/{id}", 1)` → 403, 그리고 ADMIN 으로 같은 요청 → 200 (대조군)
  - `ApiResponseContractIntegrationTest`: `createNotice()` 제거. `successWithData` = `GET /api/test/items/1` 200, `successWithoutData_omitsDataField` = `PUT /api/test/items/1` 200, `pageResponseShape` = `GET /api/test/items?page=0&size=5`, `businessError_hasErrorWithoutData` = `GET /api/test/items/404` 404, `validationError_hasFieldErrors` = `POST /api/test/items` `{"name":""}` 400 + `fieldErrors[0].field == "name"`, 새 `create_is201WithData` = `POST /api/test/items` `{"name":"a"}` 201. 기존 단언(키 집합·traceId·timestamp 형식)은 그대로
  - `RequestLoggingFilterTest` 경로 `"/api/notices"` → `"/api/items"`, `"/api/assistant/chat"` → `"/api/stream"` (동작 변화 없음)
  - `ApiIntegrationTestBase` 주석 예시 → `/api/test/items`

- [ ] **Step 2: 실패 확인**

Run: `cd backend && ./gradlew test --tests '*SecurityIntegrationTest' --tests '*ApiResponseContractIntegrationTest'`
Expected: FAIL — `/api/test/**` 가 없어 404 (보안 401 테스트 일부는 통과할 수 있음)

- [ ] **Step 3: `TestApiController` 작성** (위 Interfaces 대로, record `TestItem(long id, String name)`·`TestItemRequest` 는 같은 파일의 중첩 record)

- [ ] **Step 4: 통과 확인**

Run: `cd backend && ./gradlew test --tests '*SecurityIntegrationTest' --tests '*ApiResponseContractIntegrationTest' --tests '*RequestLoggingFilterTest' --tests '*ControllerResponseConventionTest'`
Expected: PASS

- [ ] **Step 5: Commit** — `git commit -m "Test security and response contract against a test-only API"`

---

### Task 2: SSE 공통 동작 테스트를 테스트 전용 스트림으로 이동

**Files:**
- Create: `backend/src/test/java/com/project/template/support/TestStreamScript.java`
- Modify: `backend/src/test/java/com/project/template/support/TestApiController.java` (스트림 엔드포인트)
- Create: `backend/src/test/java/com/project/template/common/api/SseStreamIntegrationTest.java` (기존 `sample/assistant/AssistantStreamIntegrationTest` 의 공통 테스트 이동)
- Create: `backend/src/test/java/com/project/template/common/api/SseStreamExecutorIntegrationTest.java` (기존 `AssistantStreamExecutorIntegrationTest` 이동)
- Modify: `backend/src/test/java/com/project/template/sample/assistant/AssistantStreamIntegrationTest.java` (샘플 고유 동작만)
- Delete: `backend/src/test/java/com/project/template/sample/assistant/AssistantStreamExecutorIntegrationTest.java`

**Interfaces:**
- Consumes: Task 1 `TestApiController`
- Produces:
  - `TestStreamScript` (`@Component`, test 소스): `void set(BiConsumer<String, Consumer<String>> script)`, `void reset()` (기본: 받은 prompt 를 그대로 delta 1번), `void run(String prompt, Consumer<String> onDelta)`. 기존 `ScriptedGenerator` 가 하던 일(traceId·userId 기록, latch)은 테스트가 script 람다 안에서 한다
  - `POST /api/test/stream` (`produces = TEXT_EVENT_STREAM_VALUE`, 반환 `SseEmitter`): `@Valid @RequestBody TestStreamRequest(@NotBlank String prompt)` → `return stream(out -> script.run(request.prompt(), out::delta));`

- [ ] **Step 1: 공통 SSE 테스트 이동 (RED)** — `SseStreamIntegrationTest extends ApiIntegrationTestBase` 로 기존 테스트를 옮기고 요청 경로를 `/api/test/stream`, 생성기를 `TestStreamScript` 로 바꾼다. 옮기는 테스트 (이름·단언 유지):
  `streamsDeltasThenDone_withStreamingHeaders`, `asyncDispatchIsNotBlockedBySecurity`, `generatorSeesTraceIdAndLoggedInUser` (→ `scriptSeesTraceIdAndLoggedInUser`), `businessErrorMidStream_endsWithErrorEventOfThatCode`, `unexpectedErrorMidStream_isC999WithoutInternalMessage`, `accessDeniedInsideStream_isForbiddenErrorEvent`, `blankPrompt_returns400ApiResponseWithoutStreaming` (→ `validationError_returns400ApiResponseWithoutStreaming`), `withoutToken_returns401ApiResponse`, `clientDisconnect_stopsGenerationWithoutErrorLog`, `containerTimeoutAfterStreamStarted_stopsGenerationWithoutErrorLog`, `containerTimeoutLogs_carryTraceIdAndUserId`.
  `@BeforeEach` 에서 `script.reset()`. `SseStreamExecutorIntegrationTest` 는 `@TestPropertySource(properties = "app.async.concurrency-limit=1")` 유지, 경로만 변경
- [ ] **Step 2: 실패 확인**

Run: `cd backend && ./gradlew test --tests '*SseStream*IntegrationTest'`
Expected: FAIL — `/api/test/stream` 없음 (404) / `TestStreamScript` 컴파일 오류

- [ ] **Step 3: `TestStreamScript` + 스트림 엔드포인트 작성**
- [ ] **Step 4: 샘플 테스트 정리** — `sample/assistant/AssistantStreamIntegrationTest` 에는 샘플 고유 동작만: `blankPrompt_returns400ApiResponseWithoutStreaming`, `tooLongPrompt_returns400ApiResponseWithoutStreaming`, 새 `fakeGenerator_streamsDeltasThenDone` (실제 `FakeAssistantTextGenerator` 로 `/api/assistant/chat` → delta 1개 이상 + done). `ScriptedGenerator`·`@TestConfiguration` 제거. `AssistantStreamExecutorIntegrationTest` 삭제
- [ ] **Step 5: 통과 확인**

Run: `cd backend && ./gradlew test --tests '*SseStream*' --tests '*Assistant*'`
Expected: PASS (SseStreamSessionTest·SseStreamWatchTest 포함)

- [ ] **Step 6: Commit** — `git commit -m "Test SSE streaming behavior against a test-only stream endpoint"`

---

### Task 3: 배치 수동 실행 API 일반화 (`ManualBatchJob`)

**Files:**
- Create: `backend/src/main/java/com/project/template/batch/ManualBatchJob.java`
- Modify: `backend/src/main/java/com/project/template/batch/BatchAdminController.java`
- Create: `backend/src/main/java/com/project/template/batch/notice/NoticeArchiveManualJob.java` (Task 4 에서 폴더째 이동)
- Create: `backend/src/test/java/com/project/template/support/TestBatchJobConfig.java`
- Create: `backend/src/test/java/com/project/template/batch/BatchAdminIntegrationTest.java`
- Create: `backend/src/test/java/com/project/template/batch/BatchAdminControllerTest.java` (단위)
- Create: `backend/src/test/java/com/project/template/sample/notice/NoticeArchiveBatchIntegrationTest.java`
- Modify: `backend/src/test/java/com/project/template/security/SecurityIntegrationTest.java:130` (`/api/admin/batch/test-echo`)
- Modify: `docs/ARCHITECTURE.md:63`

**Interfaces:**
- Produces:
  ```java
  public interface ManualBatchJob {
      String name();                                      // URL 경로 이름 (예: "notice-archive")
      Job job();
      JobParameters parameters(Map<String, String> query); // 잘못된 값은 BusinessException(CommonErrorCode.INVALID_INPUT)
  }
  ```
  - `BatchAdminController(BatchJobRunner, List<ManualBatchJob>, @Qualifier("applicationTaskExecutor") AsyncTaskExecutor)`: 생성자에서 이름별 맵, 중복 이름이면 `IllegalStateException("ManualBatchJob 이름 중복: " + name)`
  - `POST /api/admin/batch/{name}` `@RequestParam Map<String, String> query` → `ok(runner.run(job.job(), new JobParametersBuilder(job.parameters(query))))`
  - `POST /api/admin/batch/{name}/async` `@ResponseStatus(ACCEPTED)` → 이름 조회와 `parameters(query)` 는 **요청 스레드에서** 먼저, 실행만 `taskExecutor.execute(...)` → `ok()`
  - 없는 이름: `BusinessException(CommonErrorCode.NOT_FOUND)`
  - `NoticeArchiveManualJob` (`@Component`): `name() = "notice-archive"`, `job()` = `@Qualifier("noticeArchiveJob") Job`, `parameters`: `retentionDays` 없으면 365, 정수가 아니거나 1~3650 밖이면 `INVALID_INPUT`, 결과는 `addLong("retentionDays", …)`
  - `TestBatchJobConfig` (test 소스의 `@Configuration`, 기본 스캔으로 등록): Tasklet 1 step 의 `testEchoJob` + `ManualBatchJob` 빈 `name() = "test-echo"`, `parameters`: `count` 없으면 1, 양의 정수가 아니면 `INVALID_INPUT`

- [ ] **Step 1: 테스트 작성 (RED)**
  - `BatchAdminIntegrationTest` (ADMIN 토큰):
    - `runsRegisteredJob` — `POST /api/admin/batch/test-echo` → 200, `data.jobName == "testEchoJob"`, `data.status == "COMPLETED"`
    - `unknownJob_is404` — `POST /api/admin/batch/no-such-job` → 404, `error.code == "C404"`
    - `invalidParams_is400` — `POST /api/admin/batch/test-echo?count=abc` → 400, `C001`
    - `asyncRun_is202` — `POST /api/admin/batch/test-echo/async` → 202
    - `asyncRunWithInvalidParams_is400NotAccepted` — `POST /api/admin/batch/test-echo/async?count=0` → 400, `C001`
    - `asyncUnknownJob_is404`
  - `BatchAdminControllerTest.duplicateNames_failAtStartup` — 같은 `name()` 의 스텁 두 개로 생성자 호출 → `IllegalStateException`, 메시지에 이름 포함
  - `NoticeArchiveBatchIntegrationTest` (ADMIN): `defaultRetention_completes` (`/notice-archive` → 200 COMPLETED), `retentionOutOfRange_is400` (`retentionDays=0`, `3651` → 400 C001), `retentionNotNumber_is400`
  - `SecurityIntegrationTest.userCannotCallAdminApi` 경로 → `/api/admin/batch/test-echo`
- [ ] **Step 2: 실패 확인**

Run: `cd backend && ./gradlew test --tests '*BatchAdmin*' --tests '*NoticeArchiveBatchIntegrationTest'`
Expected: FAIL — `ManualBatchJob` 없음 (컴파일 오류)

- [ ] **Step 3: `ManualBatchJob`, 컨트롤러, `NoticeArchiveManualJob`, `TestBatchJobConfig` 작성** (Swagger `@Operation` 요약: "등록된 배치 동기 실행 (결과 반환)" / "등록된 배치 비동기 실행 (202)")
- [ ] **Step 4: 통과 확인**

Run: `cd backend && ./gradlew test --tests '*BatchAdmin*' --tests '*NoticeArchiveBatchIntegrationTest' --tests '*SecurityIntegrationTest'`
Expected: PASS

- [ ] **Step 5: ARCHITECTURE.md:63** → `관리자 API: POST /api/admin/batch/{name}[/async] (ManualBatchJob 빈으로 등록한 Job 만, 없는 이름 404)`
- [ ] **Step 6: Commit** — `git commit -m "Generalize manual batch API to registered ManualBatchJob beans"`

---

### Task 4: 백엔드 샘플을 샘플 폴더로 모으고 표시 붙이기

**Files:**
- Move: `backend/src/main/java/com/project/template/batch/notice/` → `backend/src/main/java/com/project/template/sample/notice/batch/` (package 선언 수정)
- Create: `.../sample/notice/batch/NoticeArchiveProperties.java`, `.../sample/assistant/AssistantProperties.java`
- Delete: `backend/src/main/java/com/project/template/batch/AppBatchProperties.java`; `AppProperties.Assistant` record 와 그 컴포넌트
- Modify: `.../sample/assistant/generator/FakeAssistantTextGenerator.java` (설정 주입 변경)
- Move: `backend/src/main/resources/mapper/notice/` → `backend/src/main/resources/mapper/sample/notice/`
- Modify: `backend/src/main/resources/application.yml` (`app.assistant`, `app.batch.notice-archive` 블록 표시), `application-local.yml:29` (표시)
- Modify: `backend/src/main/resources/db/seed/R__seed_local_data.sql` (공지 INSERT 블록 14~39행 표시)
- Create: `backend/src/test/java/com/project/template/SampleBoundaryTest.java`

**Interfaces:**
- Consumes: Task 3 `NoticeArchiveManualJob` (같이 이동)
- Produces:
  - `@ConfigurationProperties("app.batch.notice-archive") record NoticeArchiveProperties(@DefaultValue("0 0 3 * * *") String cron, @DefaultValue("365") int retentionDays, @DefaultValue("100") int chunkSize, @DefaultValue("4") int concurrency)` — `@ConfigurationPropertiesScan` 이 자동 등록
  - `@ConfigurationProperties("app.assistant") record AssistantProperties(@DefaultValue("50ms") Duration fakeDelay)`
  - 공통 코드에서 샘플 패키지를 import 하지 않는 상태 (Task 7 스크립트의 전제)

- [ ] **Step 1: `SampleBoundaryTest` 작성 (RED)** — 작업 디렉터리(`backend`) 기준으로:
  - `commonJavaDoesNotReferenceSamples`: `src/main/java`, `src/test/java` 에서 경로에 `/sample/` 이 없는 `.java` 파일 중 내용에 정규식 `\.sample\.` 이 있는 파일 목록이 비어 있음
  - `commonMappersDoNotReferenceSamples`: `src/main/resources/mapper` 에서 `mapper/sample/` 밖 XML 이 `.sample.` 을 포함하지 않음
  - `sampleConfigIsInsideMarkers`: `application.yml`·`application-local.yml` 에서 `assistant:`, `notice-archive:`, `.sample.` 이 있는 줄은 모두 `# >>> sample` ~ `# <<< sample` 사이
  - 소스 안 정규식 리터럴은 `"\\.sample\\."` 로 써서 이 파일 자체가 걸리지 않게
- [ ] **Step 2: 실패 확인**

Run: `cd backend && ./gradlew test --tests '*SampleBoundaryTest'`
Expected: FAIL — `batch/notice/*` 가 `sample.notice` import, yml 표시 없음

- [ ] **Step 3: 이동·설정 분리·표시** (위 Files 대로. 스케줄러의 `@Scheduled(cron = "${app.batch.notice-archive.cron}")` 와 문서 주석의 환경변수 이름은 그대로)
- [ ] **Step 4: 통과 확인 + 전체 빌드**

Run: `cd backend && ./gradlew build` (긴 출력은 plan workspace 파일로 보내고 끝부분만 읽는다)
Expected: BUILD SUCCESSFUL (통합 테스트 포함, Notice*·Assistant*·SampleBoundaryTest PASS)

- [ ] **Step 5: Commit** — `git commit -m "Move backend samples and their config under sample packages"`

---

### Task 5: 프론트 샘플을 `features/sample` 로 모으고 홈 화면 추가

**Files:**
- Move: `frontend/src/features/{notice,assistant,examples,dashboard}` → `frontend/src/features/sample/{notice,assistant,examples,dashboard}` (내부 `@/features/notice/...` 등 import 경로 수정)
- Create: `frontend/src/features/sample/index.tsx`, `frontend/src/features/sample/index.test.tsx`
- Create: `frontend/src/features/home/HomePage.tsx`, `frontend/src/features/home/HomePage.test.tsx`
- Create: `frontend/src/app/page.tsx` (router 의 `page()` 헬퍼 이동), `frontend/src/layouts/menu.ts`
- Modify: `frontend/src/app/router.tsx`, `frontend/src/layouts/AppLayout.tsx`
- Modify (경로 문자열·주석만): `src/shared/api/client.test.ts:189-201`, `src/features/auth/LoginPage.test.tsx`, `src/features/auth/ProtectedRoute.test.tsx`, `src/shared/lib/download.test.ts:46-47`, `src/shared/api/stream.ts:10`, `src/shared/hooks/useSseStream.ts:12`, `src/test/server.ts:10`, `src/test/sse.ts:5`

**Interfaces:**
- Produces:
  - `src/layouts/menu.ts`: `export type MenuItem = { to: string; label: string; icon: LucideIcon; end?: boolean }`
  - `src/app/page.tsx`: `export const page = (node: ReactNode) => <Suspense fallback={…Spinner…}>{node}</Suspense>` (router.tsx 에서 그대로 이동)
  - `src/features/sample/index.tsx`: `export const sampleRoutes: RouteObject[]` (lazy 페이지, 순서 `sample/dashboard`, `notices`, `assistant`, `examples/virtual-table`), `export const sampleMenus: MenuItem[]` (`/sample/dashboard` '샘플 대시보드', `/notices` '공지사항', `/assistant` 'AI 어시스턴트 (샘플)', `/examples/virtual-table` '대용량 그리드')
  - `router.tsx`: index → `HomePage`, 샘플은 `import { sampleRoutes } from '@/features/sample' // sample` + `...sampleRoutes, // sample`
  - `AppLayout.tsx`: `MENUS: MenuItem[] = [{ to: '/', label: '홈', icon: House, end: true }, ...sampleMenus, // sample]`, import 줄도 `// sample`. 샘플 전용 lucide 아이콘 import 는 `sample/index.tsx` 로

- [ ] **Step 1: 테스트 작성 (RED)**
  - `features/sample/index.test.tsx`: `sampleRoutes.map((r) => r.path)` 가 `['sample/dashboard', 'notices', 'assistant', 'examples/virtual-table']`; `sampleMenus.map((m) => m.to)` 가 각 경로 앞에 `/` 붙인 값과 같음
  - `features/home/HomePage.test.tsx`: auth store 에 `{ name: '홍길동', … }` 사용자 → `renderWithProviders(<HomePage />)` 에 '홍길동' 이 보이고, API 요청이 없음 (MSW 미처리 요청 오류가 나지 않음)
  - 이동한 기존 테스트(`notice/*.test.tsx`, `assistant/AssistantPage.test.tsx`)는 import 경로만 수정
- [ ] **Step 2: 실패 확인**

Run: `cd frontend && npx vitest run src/features/sample src/features/home`
Expected: FAIL — `@/features/sample`, `HomePage` 모듈 없음

- [ ] **Step 3: 이동·작성** — `git mv` 로 폴더 이동, 위 Interfaces 대로 작성. HomePage: `{user.name}님, 환영합니다` + "왼쪽 메뉴에서 업무를 선택하세요" (shadcn `Card`, token 색상만). 경로 문자열은 `/api/notices` → `/api/items`, `/notices` → `/items`, `/api/assistant/chat` → `/api/stream`, `'notices.xlsx'` → `'report.xlsx'`
- [ ] **Step 4: 통과 확인**

Run: `cd frontend && npm run typecheck && npm run lint && npm test && npm run build`
Expected: 모두 성공. `grep -rn "features/notice\|features/assistant\|features/dashboard\|features/examples" src` 결과 없음

- [ ] **Step 5: Commit** — `git commit -m "Move frontend samples under features/sample and add a home page"`

---

### Task 6: 스모크 테스트를 샘플과 분리하고 문서를 중립화

**Files:**
- Modify: `scripts/smoke-test.sh:63-64`, `Makefile:51` (smoke 설명)
- Modify: `CLAUDE.md:10-13,33,47`, `docs/CONVENTIONS.md:14,24,36,38,81,102-103,134`, `docs/ARCHITECTURE.md:78`, `docs/DEPLOY.md:84`, `README.md:31,54-55,60`

**Interfaces:**
- Consumes: Task 4·5 의 새 경로 (`sample/notice`, `features/sample/notice`)
- Produces: 문서 표시 블록 (`<!-- >>> sample -->` … `<!-- <<< sample -->`) — Task 7 스크립트가 지우는 대상

- [ ] **Step 1: smoke 변경** — 공지 목록 대신 `request GET /api/auth/me -H "Authorization: Bearer $TOKEN"` → 200 이고 본문에 `"loginId":"admin"` 이면 `pass "로그인 사용자 (GET /api/auth/me)"`. Makefile smoke 설명 "… 로그인 · 사용자 조회"
- [ ] **Step 2: 확인 (Docker)**

Run: `make up && make smoke; make down`
Expected: smoke 의 모든 항목 PASS, `로그인 사용자 (GET /api/auth/me)` 포함

- [ ] **Step 3: 문서 중립화** — 규칙: 샘플 유무와 상관없이 맞는 문장으로 고치고, 샘플 파일·클래스를 가리키는 줄만 독립 줄의 표시 블록으로. 표·목록·코드 블록 안의 샘플 줄은 그 밖으로 빼서 감싼다. 예:
  - CLAUDE.md 제목 "새 도메인 추가 절차 (기존 도메인 구조를 따른다)", 1·3번은 구조만(`domain/`… · `types.ts`…), 목록 뒤에 블록: "처음에는 샘플 `backend/.../sample/notice`, `frontend/src/features/sample/notice` 가 그 구조다. 첫 도메인을 만든 뒤 `make remove-samples` 로 샘플을 지운다"
  - CLAUDE.md:33 → "…작성자 또는 ADMIN 확인." (참고 클래스 삭제) + 블록 "예: 샘플 `NoticeService#update`, `NoticeAccessIntegrationTest`"; :47 → "새 도메인은 api 훅 + 폼 Dialog 테스트 추가" + 블록 "예: 샘플 `features/sample/notice/*.test.tsx`"
  - CONVENTIONS: `N001 = Notice` → `O001 = Order` 같은 일반 예, SSE 예시 코드는 `service.answer(...)`, curl 경로는 `/api/{리소스}/stream`, AI 연동 행·`NoticeArchiveJobConfig`·`NoticeService#update`·`features/notice` 언급은 표 밖 블록으로
  - README 디렉터리 트리(코드 블록)는 공통 폴더만 남기고, 샘플 설명은 코드 블록 뒤 블록 단락으로 (`sample/` 위치와 `make remove-samples`). DEPLOY.md:84 "local 시드(계정·샘플 데이터)"
- [ ] **Step 4: 문서 검사**

Run: `awk '/>>> sample/{o=1} /<<< sample/{o=0;next} !o' CLAUDE.md README.md docs/*.md | grep -nE "sample/notice|sample/assistant|features/sample|features/notice|NoticeService|remove-samples|N001"`
Expected: 출력 없음 (블록 밖에는 샘플 참조가 없다). 그리고 `grep -c ">>> sample" …` 와 `grep -c "<<< sample" …` 가 파일마다 같다

- [ ] **Step 5: Commit** — `git commit -m "Make smoke test and docs independent of the samples"`

---

### Task 7: `make remove-samples` 스크립트, 테스트, CI

**Files:**
- Create: `scripts/remove-samples.sh` (실행 권한), `scripts/test-remove-samples.sh` (실행 권한)
- Modify: `Makefile` (`remove-samples` 타깃, `.PHONY`)
- Modify: `.github/workflows/ci.yml` (init-script job 에 테스트 step, 새 job `remove-samples`)
- Modify: `scripts/init-project.sh:222-224` (완료 안내 3번), `docs/FDE-CHECKLIST.md:19,27-30`

**Interfaces:**
- Consumes: Global Constraints 의 표시·폴더 규칙, Task 4·5·6 의 표시 위치
- Produces:
  - `scripts/remove-samples.sh [--dry-run]` — 종료 코드 0 = 완료(또는 dry-run), 1 = 거부/실패. 다른 인자는 사용법 출력 후 1
  - `Makefile`: `remove-samples: ## 샘플(공지·AI 어시스턴트·예제) 삭제 - 첫 도메인을 만든 뒤 (미리보기: DRY_RUN=1)` → `./scripts/remove-samples.sh $(if $(DRY_RUN),--dry-run)`

**스크립트 순서** (파일 변경은 4단계부터):
1. 저장소 루트로 이동, `git rev-parse --show-toplevel` 과 같지 않으면 거부
2. `<base>` 탐색 (`@SpringBootApplication` 이 있는 `backend/src/main/java` 하위 폴더), 샘플 폴더 목록 — 하나도 없으면 "샘플이 이미 없습니다" 거부
3. dry-run 이 아니면 `git status --porcelain --untracked-files=normal` 이 비어 있어야 함. 표시 대상 파일 전체에서 짝 검사(열림 없이 닫힘, 닫힘 없이 끝, 중첩) → 실패 시 `파일:줄` 출력 후 거부
4. notice 참조 검사: 샘플 폴더 밖 `backend/src/main` (V1 제외)의 내용을 **표시 블록을 뺀 상태로** 검사 — `.java` 는 `@Table\(\s*name\s*=\s*"notice"` 또는 `\bclass\s+Notice\b`, `.sql`·`.xml` 은 대소문자 무시 단어 `notice`. 있으면 V 파일 생략 + 이유와 파일 목록
5. dry-run: 지울 폴더, 표시 블록이 있는 파일(블록 수), 만들 V 파일 이름 또는 생략 이유를 출력하고 0
6. `trap` 으로 예기치 않은 실패 시 되돌리기 명령 출력 (`git checkout -- . && git clean -fd`, init 스크립트와 같은 문구), 폴더 `rm -rf`, 표시 블록·줄 삭제 (perl -i), V 파일 생성
7. 실행 후 검사: `backend/src`·`frontend/src` 에 `\.sample\.`, `features/sample`, `mapper/sample`, `>>> sample`, `<<< sample`, 줄 끝 `// sample`; 문서(CLAUDE.md, README.md, `docs/*.md`, `docs/superpowers` 제외)에 `sample/notice`, `sample/assistant`, `features/sample`, `remove-samples`, 표시 — 남으면 파일:줄 + 되돌리기 명령, 1
8. "✔ 샘플 삭제 완료" + 다음 단계 (백엔드 `./gradlew build`, 프론트 검사 명령, V 파일 적용 안내 또는 생략 이유, `git status` 확인 후 커밋)

- [ ] **Step 1: `test-remove-samples.sh` 작성 (RED)** — `test-init-project.sh` 와 같은 방식 (작업 트리를 경로에 공백이 있는 임시 폴더로 복사 → 새 git 저장소·커밋 → 사본 밖 디렉터리에서 실행, 샘플이 없는 프로젝트면 "건너뜀" 0). 테스트:
  - `refuses outside a git repository` (`.git` 없는 사본)
  - `refuses with uncommitted changes and changes nothing`
  - `dry-run lists folders, blocks and V4 file without changes` (dirty 상태에서도 동작, `git status` 무변화)
  - `removes sample folders, markers and adds drop migration` — 샘플 폴더 없음, 대상 파일에 표시 없음, `V4__drop_sample_tables.sql` 내용 `DROP TABLE IF EXISTS notice;`, 출력에 "완료"
  - `keeps user lines and docs/superpowers untouched` — 실행 전 커밋: router.tsx 에 사용자 라우트 줄, AppLayout MENUS 에 사용자 메뉴 줄, application.yml 에 사용자 설정 키, 아무 ts 파일에 `// sample data` 로 끝나는 줄, `V5__board.sql` → 실행 후 사용자 줄 모두 남음, 샘플 줄 사라짐, 새 파일은 `V6__drop_sample_tables.sql`, `docs/superpowers` 는 `git diff` 없음
  - `skips drop migration when user code maps the notice table` — 샘플 밖에 `@Table(name = "notice")` 엔티티 커밋 → V 파일 없음, 출력에 이유, 샘플 폴더는 삭제됨
  - `refuses unbalanced markers without changing files` — 공통 yml 에 닫힘 없는 `# >>> sample` 커밋 → 1, 파일:줄 출력, `git status` 무변화
  - `fails with revert hint when user code still imports a sample` — `frontend/src/features/board/x.ts` 에 `import type { Notice } from '@/features/sample/notice/types'` 커밋 → 1, "완료" 없음, 되돌리기 명령 출력, 그 명령 실행 후 작업 트리 원복
  - `works after make init` — 사본에서 `./scripts/init-project.sh com.acme portal "ACME"` 후 커밋 → 성공, `com/acme/portal/sample` 없음
  - `refuses when samples are already removed` (성공 후 커밋하고 재실행)
  - `rejects unknown option`
- [ ] **Step 2: 실패 확인**

Run: `./scripts/test-remove-samples.sh`
Expected: FAIL — `scripts/remove-samples.sh` 없음

- [ ] **Step 3: `remove-samples.sh` 작성** (위 순서), Makefile 타깃
- [ ] **Step 4: 통과 확인**

Run: `./scripts/test-remove-samples.sh && ./scripts/test-init-project.sh`
Expected: `failed: 0` 둘 다

- [ ] **Step 5: 실제로 지운 결과 빌드 확인 (임시 worktree)**

Run: `WT="$(mktemp -d)/wt" && git worktree add "$WT" HEAD && (cd "$WT" && make remove-samples && (cd backend && ./gradlew build) && (cd frontend && npm ci && npm run typecheck && npm run lint && npm test && npm run build)); git worktree remove --force "$WT"`
Expected: 모두 성공 (`ControllerResponseConventionTest.scannerFindsHandlerMethods` 포함). 실패하면 원인을 Task 1~6 범위에서 고친다

- [ ] **Step 6: CI** — init-script job 에 `./scripts/test-remove-samples.sh` step. 새 job `remove-samples` (backend·frontend job 의 Java 25·Node 설정 복사): 샘플 존재 확인 step(`frontend/src/features/sample` 또는 `backend/src/main/java/**/sample` 이 없으면 output `skip=true`, 이후 step 은 `if: steps.<id>.outputs.skip != 'true'`) → `make remove-samples` → `git status --short` → `cd backend && ./gradlew build` → `cd frontend && npm ci && npm run typecheck && npm run lint && npm test && npm run build`
- [ ] **Step 7: 안내 문구** — `init-project.sh` 완료 안내 3번 → `"  3) 첫 도메인을 만든 뒤 샘플 삭제: make remove-samples (미리보기 DRY_RUN=1)"`. FDE-CHECKLIST: 19행 첫 도메인 항목과 "샘플 도메인 삭제 시 함께 지울 것" 절을 표시 블록 하나로 바꾸고 내용은 "`sample/notice` 를 복사해 첫 도메인 → 빌드·테스트 통과 후 `make remove-samples` → `git diff` 확인 → 커밋 (local DB 의 notice 테이블은 다음 기동 때 새 V 파일로 삭제)"
- [ ] **Step 8: 확인**

Run: `./scripts/test-init-project.sh && ./scripts/test-remove-samples.sh && ruby -ryaml -e 'YAML.load_file(".github/workflows/ci.yml")'`
Expected: 두 테스트 `failed: 0`, YAML 파싱 오류 없음

- [ ] **Step 9: Commit** — `git commit -m "Add make remove-samples with sandbox tests and CI job"`
