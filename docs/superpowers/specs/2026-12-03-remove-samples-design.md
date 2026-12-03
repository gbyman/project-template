# 샘플 제거 (`make remove-samples`) 설계 (리뷰 P1)

## 의도
FDE 는 보통 `notice` 샘플을 복사해 첫 업무 도메인을 만든 **뒤에** 샘플을 지운다. 지금은 그 정리를 손으로 한다
(백엔드 13개 파일 + 배치 + MyBatis XML + 설정 + 시드 + 테스트, 프론트 기능 폴더 + 대시보드 + 라우트 + 메뉴 + 테스트).
목록이 길고 공통 코드가 샘플에 묶여 있어 빠뜨리거나 공통 기능 테스트까지 잃기 쉽다.
언제 실행해도(첫 도메인을 만들며 공통 파일을 고친 뒤에도) 안전하게 샘플만 지우는 명령을 만든다.

## 목표
- `make remove-samples` 한 번으로 샘플(공지·AI 어시스턴트·대용량 그리드 예제·샘플 대시보드)을 지우고, 지운 뒤에도
  백엔드 빌드·테스트와 프론트 타입검사·린트·테스트·빌드가 통과한다
- 제거는 **폴더 삭제 + 표시된 블록 삭제** 로만 한다 (공통 파일의 임의 텍스트 치환 없음) → 사용자가 공통 파일을 고쳤어도 동작
- 공통 기능(보안, 응답 형식, SSE 스트림, 배치 실행기)의 테스트는 샘플이 아니라 테스트 전용 엔드포인트로 검증 → 샘플을 지워도 남는다
- `make init` 전/후 어느 때나 동작 (패키지 이름에 의존하지 않음)

## 비목표
- `make init` 에서 demo/minimal 선택 (사용 흐름상 제거는 첫 도메인 이후)
- 샘플을 되살리는 명령 (git 으로 되돌린다)
- 사용자가 샘플을 복사해 만든 도메인 코드 정리

## 반(反)목표
- 사용자가 만든 코드나 공통 파일의 사용자 변경을 지우는 것
- 지운 뒤 빌드는 되지만 공통 기능 테스트가 사라져 검증 범위가 줄어드는 것
- 이미 적용된 Flyway 마이그레이션 수정 (기존 V 파일은 건드리지 않고 새 V 파일로)
- 반쯤 지워진 상태로 "완료" 출력

## 현재 상태 (확인한 사실)
- 백엔드 샘플: `sample/notice`(domain, dto, mapper, service, web), `sample/assistant`(dto, generator, service, web),
  `batch/notice`(Job 설정·스케줄러), `resources/mapper/notice/NoticeQueryMapper.xml`
- 공통 코드가 샘플에 묶임: `BatchAdminController` 가 `noticeArchiveJob` 을 주입하고 `/notice-archive` 엔드포인트 보유,
  `AppBatchProperties` 가 `NoticeArchive` 만 가짐, `AppProperties.Assistant`(fake-delay)
- 설정: `application.yml` 의 `app.assistant`, `app.batch.notice-archive`, `application-local.yml` 의 notice mapper 로그 레벨
- DB: `notice` 테이블은 공통 `V1__init_schema.sql` 안. 시드 `db/seed/R__seed_local_data.sql`(repeatable)에 공지 INSERT
- 공통 기능 테스트가 샘플 API 사용: `SecurityIntegrationTest`(`/api/notices`, 공지 삭제 method security),
  `ApiResponseContractIntegrationTest`(공지 CRUD), SSE 동작 검증은 `sample/assistant/AssistantStream*IntegrationTest`
- 프론트: `features/notice`, `features/assistant`, `features/examples/VirtualTablePage`, `features/dashboard`(공지 통계 사용),
  `app/router.tsx`, `layouts/AppLayout.tsx` 의 `MENUS`. 공통 코드 주석·테스트에 `/api/notices`, `/api/assistant/chat` 경로 문자열
- `CLAUDE.md`·`docs/CONVENTIONS.md` 가 새 도메인은 `sample/notice`·`features/notice` 를 복사하라고 안내

## 접근 방식
| 방식 | 내용 | 판단 |
|---|---|---|
| A | 파일 목록 삭제 + 공통 파일 텍스트 치환 | 첫 도메인 작업으로 공통 파일이 바뀐 뒤 실행하면 치환이 실패하거나 엉뚱한 곳을 지움 |
| **B (선택)** | 샘플을 폴더 단위로 떼어내는 구조 정리 + 폴더·표시 블록 삭제 스크립트 | 실행 시점에 강함, 구조 정리 비용 큼 |
| C | 문서만 + 테스트 분리 | 매번 손으로 정리 |

사용자가 B 를 선택했다.

## 설계

### 1. 백엔드 구조 정리
- 샘플은 모두 `<base>/sample/` 아래: `sample/notice`(+ `sample/notice/batch` 로 `batch/notice` 이동), `sample/assistant`
- MyBatis XML: `resources/mapper/sample/notice/NoticeQueryMapper.xml` (mapper-locations `mapper/**/*.xml` 그대로)
- 배치 관리 API 일반화: `POST /api/admin/batch/{name}` (동기, 결과 반환), `POST /api/admin/batch/{name}/async` (202).
  **수동 실행은 명시적으로 등록한 Job 만** (Claude 결정): 공통 인터페이스 `ManualBatchJob`
  (`String name()`, `Job job()`, `JobParameters parameters(Map<String, String> query)`) 빈을 각 Job 이 제공하고,
  컨트롤러는 이 빈들 중 이름으로 찾는다. 없으면 404, 파라미터 검증은 각 Job 의 `parameters()` 가 하고 잘못된 값은 400
  (`BusinessException`, 기존 공지 배치의 `retentionDays` 1~3650·기본 365 유지). ADMIN 전용은 기존 `/api/admin/**` 규칙 그대로.
  → 공지 보관 배치는 `POST /api/admin/batch/notice-archive?retentionDays=365` (기존 URL 유지)
- 샘플 설정은 샘플 패키지의 자체 `@ConfigurationProperties` record 로:
  `sample/notice/batch/NoticeArchiveProperties`(`app.batch.notice-archive`), `sample/assistant/AssistantProperties`(`app.assistant`).
  공통 `AppBatchProperties`·`AppProperties.Assistant` 는 삭제
- yml 의 샘플 설정 블록은 표시 주석으로 감싼다: `# >>> sample` … `# <<< sample` (`application.yml`, `application-local.yml`)

### 2. 공통 기능 테스트를 샘플에서 분리
- 테스트 전용 컨트롤러 `src/test/java/<base>/support/TestApiController` (`/api/test/**`, test 소스에만 존재):
  인증 필요 GET, `@PreAuthorize("hasRole('ADMIN')")` 메서드, 생성(201)·페이지·BusinessException·Bean Validation 엔드포인트,
  SSE 엔드포인트(스크립트된 토큰·중간 오류·AccessDenied 를 테스트가 지정)
- `SecurityIntegrationTest`, `ApiResponseContractIntegrationTest` 는 `/api/test/**` 를 사용
- SSE 공통 동작 테스트(헤더, 보안 async dispatch, traceId·userId 전파, 오류 이벤트, 400/401 응답, 클라이언트 끊김, 타임아웃 로그)는
  `common/api/SseStreamIntegrationTest`(+ executor 테스트)로 옮겨 테스트 전용 SSE 엔드포인트로 검증.
  `sample/assistant` 테스트에는 샘플 고유 동작(프롬프트 검증·가짜 생성기)만 남긴다
- 배치 실행기: `BatchAdminController` 테스트를 테스트 전용 Job 빈으로 (존재하지 않는 job 404, USER 403, 실행 결과)
- `RequestLoggingFilterTest`·프론트 `client.test.ts`·`LoginPage.test.tsx`·공통 주석의 샘플 경로 문자열은 중립 경로(`/api/items` 등)로
- `ControllerResponseConventionTest` 가 테스트 전용 컨트롤러도 규칙(`ok()`)을 따르는지 확인

### 3. 프론트 구조 정리
- 샘플을 `src/features/sample/` 아래로: `sample/notice`, `sample/assistant`, `sample/examples`(VirtualTablePage), `sample/dashboard`
- `src/features/sample/index.ts` 가 `sampleRoutes`(RouteObject[]) 와 `sampleMenus`(MENUS 항목) 를 export
- `router.tsx`·`AppLayout.tsx` 는 표시 주석 줄로 가져와 펼친다:
  `import { sampleRoutes } from '@/features/sample' // sample` + `...sampleRoutes, // sample`
- 인덱스 화면은 공통 `features/home/HomePage.tsx` (사용자 이름 인사 + 메뉴 안내, 샘플 의존 없음). 샘플 대시보드는 `/sample/dashboard` 메뉴로
  (Claude 결정: 제거 후에도 첫 화면이 그대로 동작하게)
- 샘플 경로 URL 은 그대로 (`/notices`, `/assistant`, `/examples/virtual-table`) — 북마크·문서 유지

### 4. DB
- 시드의 공지 블록을 `-- >>> sample` … `-- <<< sample` 로 감싼다
- 제거 시 새 마이그레이션 `V{현재 최대 + 1}__drop_sample_tables.sql`: `DROP TABLE IF EXISTS notice;`
  (기존 V 파일은 손대지 않음. 이미 운영 DB 에 notice 가 있어도 다음 기동에 정리됨)
- **사용자 도메인이 `notice` 테이블을 쓰면 DROP 하지 않는다** (Claude 결정, 운영 데이터 삭제 방지):
  샘플 폴더 밖의 코드(`backend/src/main`)·마이그레이션(`V1` 제외)에 `notice` 테이블 참조
  (`@Table(name = "notice")`, 엔티티 클래스 `Notice`, SQL 의 `notice` 테이블 이름)가 있으면 V 파일을 만들지 않고
  이유를 출력한다. 시드 블록 삭제와 나머지 제거는 그대로 진행

### 5. `scripts/remove-samples.sh` (`make remove-samples`, `DRY_RUN=1`)
- 사전 검사 (파일 변경 전 모두): git 저장소 루트, 커밋하지 않은 변경 없음(dry-run 제외), 샘플이 아직 있음(이미 지웠으면 거부)
- 삭제: `backend/src/{main,test}/java/**/sample/`, `backend/src/main/resources/mapper/sample/`, `frontend/src/features/sample/`
- 표시 블록 삭제: `// sample` 표시 줄(ts/tsx), `# >>> sample`~`# <<< sample`(yml), `-- >>> sample`~`-- <<< sample`(sql)
  — 표시는 파일 전체에서 찾는다 (사용자가 공통 파일 다른 곳을 고쳐도 무관). 대상은 git 이 관리하는 파일만
- 새 V 파일 생성 (위 4)
- 문서 (Claude 결정): `CLAUDE.md`·`docs/CONVENTIONS.md`·`docs/ARCHITECTURE.md`·`README.md` 의 문장은 샘플 유무와 상관없이 맞도록
  중립적으로 고친다 (예: "새 도메인은 첫 도메인 구조를 따른다. 처음에는 샘플 `sample/notice` 가 그 구조다").
  샘플 파일·클래스를 직접 가리키는 줄(예: `NoticeService#update`, `features/notice/*.test.tsx`, `N001`)만
  `<!-- >>> sample -->` … `<!-- <<< sample -->` 로 감싸 제거 시 지운다. "샘플 있음/없음" 두 문장을 동시에 두지 않는다
  (AI 도구가 상충하는 지시를 보지 않도록). ARCHITECTURE 의 배치 API 설명은 일반화된 엔드포인트로 지금 고친다
- 실행 후 검사: 코드(`backend/src`, `frontend/src`)와 문서(`CLAUDE.md`, `README.md`, `docs/*.md`, `docs/superpowers` 제외)에
  `sample` 패키지·`features/sample` import·표시 주석이 남으면 실패 + 되돌리기 명령
- `--dry-run`: 지울 폴더·블록·만들 V 파일 목록만 출력

### 6. 검증
- `scripts/test-remove-samples.sh`(Docker 불필요, `test-init-project.sh` 와 같은 임시 git 사본 방식):
  사전 검사 거부들, dry-run 무변경, 실행 후 남은 참조 없음·새 V 파일·표시 블록 제거, 사용자가 공통 파일(router/AppLayout/yml)을
  고친 뒤에도 사용자 변경은 남고 샘플만 사라짐, `make init` 후에도 동작, 재실행 거부
- CI job `remove-samples`: 체크아웃에서 `make remove-samples` 후 백엔드 `./gradlew build`(통합 테스트 포함)와
  프론트 typecheck·lint·test·build. 초기화된 고객 프로젝트에서 샘플이 이미 없으면 건너뜀
- 기존 CI(샘플 있는 상태)는 그대로 통과
- `make smoke`(`scripts/smoke-test.sh`)는 샘플에 의존하지 않도록 지금 바꾼다 (Claude 결정): 공지 목록 대신
  `GET /api/auth/me`(토큰 검증 + DB 사용자 조회)로 "로그인 후 인증 API 가 DB 를 읽는다" 를 확인 → 샘플 제거 후에도 `stack-smoke` 통과
- 문서: `docs/FDE-CHECKLIST.md` "샘플 도메인 삭제 시 함께 지울 것" → `make remove-samples` 안내로, README 디렉터리 설명, init 완료 안내 문구

## 구현자에게 맡기는 것
- 테스트 전용 컨트롤러·Job 의 구체 엔드포인트 이름과 모양, HomePage 의 문구·배치
- 표시 주석의 정확한 문자열 (스크립트·테스트·문서가 같은 값을 쓰기만 하면 됨)
- 스크립트 출력 형식
