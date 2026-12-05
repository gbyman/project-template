# 관리자 화면 (권한 변경 · 배치 실행 · 실행 이력) 설계 (로드맵 P1 "관리자 화면")

## 의도
`project-template-feature-roadmap.md` P1 "관리자 화면 (사용자 · 배치)" 의 남은 부분. 사용자 등록·초기화·사용 중지는
`2026-12-05-user-admin-design.md` 로 끝났다. 남은 것은 **권한 변경**, **배치 수동 실행 화면**, **배치 실행 이력 조회**다.
지금 운영자는 배치를 curl 로 `POST /api/admin/batch/{name}?retentionDays=...` 해야 하고, 결과는 로그나 DB 를 직접 봐야 한다.
고객사 운영 중 "지금 한 번 돌려주세요", "어젯밤 배치 왜 실패했나요" 에 관리자 메뉴만으로 답할 수 있게 한다.

## 목표
- 사용자 관리 화면에서 USER ↔ ADMIN 권한 변경 (백엔드가 자기 강등·마지막 관리자 강등을 막는다)
- 배치 관리 화면: 실행 가능한 배치 목록, 배치가 선언한 입력값으로 만든 실행 폼, 비동기 실행
- 실행 이력: 정기·수동 실행 모두, 배치·상태·기간 검색(서버 페이징), 상세(단계별 건수·실패 메시지), "같은 값으로 다시 실행"
- 누가 수동 실행했는지 기록
- 같은 배치 중복 실행 방지 (409)

## 비목표
- 실행 중인 배치 중지(정상 실행을 멈추는 것 — 멈춘 실행 정리와 다름), 실패 지점부터 이어서 재시작 (Spring Batch restart)
- 사용자 이름·이메일 수정, 삭제
- 배치 스케줄(cron) 화면 편집, 이력 보관 기간 정리 작업
- 새 테이블 (Spring Batch 메타 테이블과 `users` 로 충분)

## 반(反)목표
- 강등·사용 중지된 관리자가 남은 access token 으로 배치를 실행하는 것
- 화면 검사와 백엔드 검사가 서로 다른 규칙을 갖는 것 (입력값 규칙은 배치 선언 한 곳)
- 화면에서 실행한 배치가 브라우저·nginx 시간 초과로 실패처럼 보이는 것
- 기존 배치(`parameters(query)` 를 직접 구현한 `ManualBatchJob`)와 기존 API 호출(curl, 동기 실행)이 깨지는 것
- 샘플 제거(`make remove-samples`) 후 배치 화면이 깨지는 것 (배치 0개면 빈 상태 안내)

## 현재 상태 (확인한 사실)
- `BatchAdminController`: `POST /api/admin/batch/{name}` (동기, `BatchResult`) · `/{name}/async` (202). `ManualBatchJob` 빈만 실행, 이름 중복은 기동 실패
- `ManualBatchJob { name(); job(); JobParameters parameters(Map<String,String> query); }` — 입력값 정보 없음.
  샘플 `NoticeArchiveManualJob` (`notice-archive`, `retentionDays` 1~3650 기본 365), 테스트 `TestBatchJobConfig` (`test-echo`, `count` ≥1 기본 1)
- `BatchJobRunner.run(job, params)` 가 `requestedAt`(식별) 을 붙여 매번 새 JobInstance. 스케줄러(`NoticeArchiveScheduler`)도 같은 진입점
- 메타 테이블 `V2__spring_batch_schema.sql` (대문자 `BATCH_*`). 실행 파라미터는 `BATCH_JOB_EXECUTION_PARAMS(PARAMETER_NAME, PARAMETER_TYPE, PARAMETER_VALUE, IDENTIFYING)`
- Spring Batch 6.1: `JobRepository.findRunningJobExecutions(jobName)`, `JobParametersBuilder.addString(key, value, identifying)`, `JobOperator.recover(JobExecution)`
- 권한: `/api/admin/** = ADMIN` (토큰의 역할). `UserAdminService` 의 변경 메서드는 `requireActiveAdmin()` 으로 DB 를 다시 확인(private).
  `disable` 은 `findEnabledAdminsForUpdate()` 로 사용 가능 관리자 행을 잠근 뒤 자기·마지막 관리자를 거부 (`U002`)
- 프론트: `features/user-admin/` (DataTable, ConfirmDialog, `userAdminKeys`), `MenuItem.roles`, 라우트 `ProtectedRoute requireAdmin`.
  `shared/ui` 에 Tabs·Textarea·DatePicker 없음 (Input, Select, Dialog, Badge, Card, Table 등)

## 접근 방식
배치 입력값을 화면에서 받는 방법 (사용자 선택: **A**)
- **A. 배치가 입력값을 선언** — 이름·라벨·설명·형식·필수·기본값·정수 범위. 화면이 폼을 만들고 백엔드가 같은 선언으로 검사·변환. 선택
- B. 키·값 자유 입력 — 인터페이스 변경 없음, 운영자가 키 이름을 외워야 해 실수가 쉽다
- C. 기본값으로만 실행 — "기준일 지정 재처리" 같은 흔한 요청에 대응 못함

이력 조회는 Spring Batch `JobRepository` 탐색 API 대신 MyBatis 로 메타 테이블을 직접 조회한다 — 검색·페이징·건수 집계는
프로젝트 규칙상 MyBatis 이고, 탐색 API 는 상태·기간 필터와 페이지 건수를 주지 않는다.

## 설계

### 1. 배치 입력값 선언 (`batch` 패키지)
```java
public record BatchParam(String name, String label, String description, Type type,
                         boolean required, String defaultValue, Long min, Long max) {
    public enum Type { STRING, LONG, DATE }   // DATE = yyyy-MM-dd → LocalDate
    // 편의 팩토리: BatchParam.longParam(name, label, description, defaultValue, min, max) 등
}
public interface ManualBatchJob {
    String name();
    Job job();
    /** 화면 표시명 (기본 name()) */
    default String label() { return name(); }
    default String description() { return ""; }
    /** 선언한 입력값 (기본 없음) */
    default List<BatchParam> parameterSpecs() { return List.of(); }
    /** 기본 구현: parameterSpecs() 로 검사·변환. 직접 구현한 기존 배치는 그대로 동작 */
    default JobParameters parameters(Map<String, String> query) { return BatchParams.convert(parameterSpecs(), query); }
}
```
- `BatchParams.convert` 규칙: 빈 문자열은 값 없음. 값 없음 + 기본값 → 기본값, 값 없음 + 필수 → 400, 형식·범위 위반 → 400,
  **선언하지 않은 키 → 400** (오타 방지). 오류는 `BusinessException(INVALID_INPUT, field=<이름>, reason=<문구>)` 로 필드 오류에 담는다.
  STRING 은 앞뒤 공백 제거 후 최대 200자. 변환된 값은 식별 파라미터 (기존과 같음)
- 샘플 `notice-archive` 와 테스트 `test-echo` 는 선언 방식으로 옮긴다 (동작·문구 같게). 직접 구현 경로는 별도 테스트 배치로 회귀 확인
- 기동 검증: 선언 이름 중복, `requestedAt`·`requestedBy` 예약 이름 사용, 기본값이 자기 규칙 위반이면 기동 실패

### 2. 실행 (`BatchAdminController`, `BatchJobRunner`)
- 실행 전 공통 단계 (동기·비동기 둘 다, 요청 스레드에서):
  1) 요청자가 DB 기준 사용 가능한 ADMIN 인지 확인 — `requireActiveAdmin` 을 공용 빈 `ActiveAdminGuard`(user 패키지)로 꺼내 사용자·배치가 같이 쓴다
  2) 배치 찾기 (404) → 입력값 변환 (400)
  3) 같은 Spring Job 이름의 실행 중 execution 이 있으면 **409 새 코드 `B001` "이미 실행 중인 배치입니다."**
- `requestedBy`(요청자 loginId)를 **비식별** 문자열 파라미터로 붙인다. 스케줄러 실행에는 없음 → 화면에 "정기"
- 비동기 응답은 기존대로 202 + 본문 없음 (실행은 다른 스레드에서 시작되어 id 를 아직 모른다). 화면은 실행 후 목록·이력을 새로 고친다
- 409 검사와 시작 사이의 경합(두 요청이 동시에 통과)은 받아들인다 — 관리자 수동 실행 빈도에서 드물고, 막으려면 분산 락이 필요하다
- 동기 API 는 curl·스크립트용으로 남긴다 (같은 단계 적용)

### 3. 멈춘 실행 정리
서버가 배치 도중 죽거나 재배포되면 그 실행은 영원히 STARTED 로 남아 2번의 409 때문에 그 배치를 다시 실행할 수 없다.
사용자 선택: **a. 관리자가 확인하고 정리** (b 기동 시 자동 정리는 다중 서버·순차 재배포에서 정상 실행까지 실패로 만들어 제외,
c 문서의 SQL 절차만은 DB 접속이 필요해 이 작업의 의도와 맞지 않아 제외)
- `POST /api/admin/batch/executions/{id}/recover` → 200. `ActiveAdminGuard` 확인. 없는 id 404
- 상태가 STARTING·STARTED·STOPPING 이 아니면 **409 새 코드 `B002` "실행 중 상태가 아니라 정리할 수 없습니다."**
- `JobOperator.recover(execution)` 로 FAILED 처리 (끝 시각·단계 상태 포함, 동작은 통합 테스트로 확인). 로그 `[Batch] recovered executionId={} job={} by={}`
- 실제로 다른 서버에서 돌고 있는 실행을 정리하면 같은 배치가 겹칠 수 있다 — 판단은 관리자에게 맡기고, 화면이 판단 근거
  (마지막 갱신 시각 = 실행과 단계의 LAST_UPDATED 중 최신)를 보여준다. 이 서버 안에서 도는지 추적하는 장치는 두지 않는다

### 4. 조회 API (ADMIN, 읽기라 토큰 역할만 확인)
- `GET /api/admin/batch/jobs` → `List<BatchJobInfo(name, label, description, jobName, parameters: List<BatchParam>, running: boolean)>`
- `GET /api/admin/batch/job-names` → `List<String>` (`BATCH_JOB_INSTANCE` 의 JOB_NAME distinct, 정기 전용 배치 포함) — 이력 배치 필터 선택지
- `GET /api/admin/batch/executions?jobName=&status=&from=&toExclusive=&page=&size=` → `PageResponse<BatchExecutionRow>`
  - `BatchExecutionRow(id, jobName, manualName|null, status, exitCode, createTime, startTime, endTime, elapsedMs|null, requestedBy|null, parameters: Map<String,String>)`
  - `parameters` 는 `requestedAt`·`requestedBy` 를 뺀 실행 값 (문자열). `manualName` 은 등록된 `ManualBatchJob` 과 jobName 이 같으면 그 이름 (다시 실행 버튼 표시 기준)
  - `status` 는 Spring `BatchStatus` 이름 (그 외 값 400)
  - 기간은 `CREATE_TIME` 기준 `[from, toExclusive)` (날짜), 정렬은 최신순 고정 (`JOB_EXECUTION_ID desc`)
- `GET /api/admin/batch/executions/{id}` → `BatchExecutionDetail(row, exitMessage, lastUpdated, steps: List<StepRow(name, status, read, write, filter, skip, commit, rollback, startTime, endTime, exitMessage)>)` — 없으면 404
- MyBatis `BatchQueryMapper` + `resources/mapper/batch/BatchQueryMapper.xml`. EXIT_MESSAGE 는 스택트레이스가 들어갈 수 있으나 ADMIN 전용이라 그대로 (화면은 접힌 영역)

### 5. 권한 변경 (`UserAdminService`)
- `PATCH /api/admin/users/{loginId}/role` `{ role: "ADMIN"|"USER" }` → 200
- 같은 역할이면 아무것도 하지 않고 200. 강등(ADMIN→USER)은 `disable` 과 같이 사용 가능 관리자 행을 잠그고
  **자기 자신 강등 · 마지막 사용 가능 관리자 강등 → 409 새 코드 `U003` "자기 자신이나 마지막 관리자의 권한은 낮출 수 없습니다."**
- 변경하면 그 사용자의 refresh token 폐기 (승격·강등 모두 — 다음 로그인에서 새 역할의 토큰). 남은 access token(최대 TTL)으로는
  목록 조회만 가능하고, 사용자 변경·배치 실행은 `ActiveAdminGuard` 가 막는다
- `User.changeRole(UserRole)` 의미 메서드, 로그 `[User] role changed loginId={} {}->{} by={}`

### 6. 프론트
- **사용자 관리 (`features/user-admin`)**: 행 메뉴에 "권한 변경" → 확인 대화상자("홍길동(hong)을 관리자로 변경합니다. 다시 로그인해야 반영됩니다.")
  → `useChangeRole` mutation, 성공 시 `userAdminKeys` invalidate. 409 는 전역 토스트
- **배치 관리 (`features/batch-admin`, 라우트 `/admin/batch`, 메뉴 '배치 관리' `roles: ['ADMIN']`)**
  - `types.ts` · `api.ts`(`batchAdminKeys`, `useBatchJobs`, `useBatchExecutions`, `useBatchExecution`, `useRunBatch`)
  - 위: 배치 카드 목록 (라벨·설명·실행 중 배지·[실행]). 배치 0개면 "등록된 배치가 없습니다. `ManualBatchJob` 빈을 추가하세요."
  - `BatchRunDialog`: `parameters` 로 zod 스키마를 만들어 react-hook-form 폼 생성 (LONG = 숫자 입력+범위, DATE = `<Input type="date">`,
    STRING = 텍스트). 백엔드 필드 오류(`ApiError.fieldErrors`)는 `setError`. 초기값 = 기본값, "다시 실행" 이면 그 실행의 값
  - 아래: 실행 이력 `DataTable` (서버 페이징) — 배치·상태 Select, 기간 from/to date 입력. 실행 중 행이 있으면 5초마다 다시 조회
  - 상세: `BatchExecutionDialog` (단계 표, 실패 메시지 `<pre>` 접힘), "같은 값으로 다시 실행" (manualName 있을 때만)
  - 실행 중 상태의 상세에는 "마지막 갱신 n분 전" 과 [멈춘 실행 정리] → 확인 대화상자
    ("서버가 멈춰 끝나지 못한 실행만 정리하세요. 실제로 실행 중이면 같은 배치가 겹쳐 실행될 수 있습니다.") → `useRecoverExecution`
  - 상태 Badge 색은 token class 만 (COMPLETED 기본, FAILED destructive, 실행 중 secondary)
```
[배치 관리]  ── 실행 가능한 배치 ─────────────────────
 공지 보관 (notice-archive)  보관 기간이 지난 공지를 보관 처리   [실행 중] [실행]
── 실행 이력 ─  배치[전체▾] 상태[전체▾] 기간[____-__-__ ~ ____-__-__] ──
 #42 noticeArchiveJob  COMPLETED  12-05 10:02  3.1s  admin  retentionDays=365  [상세][다시 실행]
 #41 noticeArchiveJob  FAILED     12-05 02:00  0.4s  정기   retentionDays=365  [상세][다시 실행]
```

### 7. 문서
- `CONVENTIONS.md` 배치 절: `ManualBatchJob` 에 `label`·`description`·`parameterSpecs` 선언 예, 중복 실행 409, `requestedBy`
- `FDE-CHECKLIST.md` / README 관리자 기능 한 줄

## 테스트
- 백엔드 단위: `BatchParams.convert` — 기본값, 필수 누락, 형식·범위 위반, 미선언 키, 빈 문자열, DATE 형식. 선언 기동 검증
- 백엔드 통합 (`ApiIntegrationTestBase`):
  - 배치: 목록(입력값 선언 포함) · 선언 변환 400 필드 오류 · 직접 구현 배치 회귀 · 실행 중이면 409 · `requestedBy` 비식별 저장 ·
    이력 검색(배치·상태·기간 경계 `toExclusive`)·페이징 · 상세 단계 건수 · 없는 id 404 · USER 403 ·
    **DB 에서 강등·사용 중지된 관리자의 토큰으로 실행 → 403** ·
    멈춘 실행 정리(STARTED 로 남긴 실행 → FAILED, 그 뒤 같은 배치 실행 가능) · 끝난 실행 정리 409 `B002`
  - 권한 변경: 승격·강등 · 같은 역할 무변경 · 자기 강등·마지막 관리자 강등 409 `U003` · refresh token 폐기 · USER 403 · 없는 사용자 404
- 프론트: `batch-admin` api 훅(MSW) · 정리 확인 흐름 · `BatchRunDialog`(선언으로 만든 폼, 범위 검증, 필드 오류 매핑, 다시 실행 초기값) ·
  권한 변경 확인 흐름 · 메뉴가 ADMIN 에게만
- 스크립트: `test-remove-samples.sh` — 샘플 제거 후에도 빌드·테스트 통과 (배치 0개 빈 상태)

## 빌더에게 남긴 것
- `BatchParam` 편의 팩토리 모양, DTO 파일 구성, 컴포넌트 분할, 문구 세부
- 5초 재조회 구현 방식 (TanStack Query `refetchInterval`)
