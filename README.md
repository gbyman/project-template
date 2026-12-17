# Project Template

Java + React(TypeScript) 기반 **FDE(Forward Deployed Engineer) 투입용 프로젝트 템플릿**.
프로젝트별로 PostgreSQL 17, MySQL 8.4, Oracle Database Free 23 중 하나를 선택한다. [DB 선택 안내](docs/DATABASES.md)
고객사 투입 첫날 `make init` → `make up` 으로 로그인·CRUD·엑셀·배치가 동작하는 상태에서 시작하는 것이 목표.

## 기술 스택

| 영역 | 스택 |
|---|---|
| Backend | Java 25 (LTS), Spring Boot 4.2, Gradle 9 (Kotlin DSL) |
| 동시성 | Virtual Thread (Tomcat / `@Async` / 배치 병렬 처리), `ParallelUtils` |
| Persistence | **JPA(Hibernate 7) + MyBatis 동시 사용** (트랜잭션 공유), Flyway |
| Batch | Spring Batch 6 + `@Scheduled` + ShedLock (멀티 Pod 중복 실행 방지) |
| Security | Spring Security 7.1, JWT(HS256, OAuth2 Resource Server) + Refresh Token Rotation (HttpOnly cookie) |
| Frontend | React 19, Vite 8, TypeScript, React Router 8 |
| UI | Tailwind CSS v4 + shadcn 방식 컴포넌트(Radix UI) — UI 라이브러리 의존 없음 |
| Data | TanStack Query, TanStack Table(+Virtual), react-hook-form + zod, zustand |
| Infra | Docker (multi-stage), docker compose, nginx(reverse proxy), GitHub Actions |

## 빠른 시작

요구 사항: Docker(Compose v2.20+), Java 25(백엔드 로컬 실행 시), Node.js 22.12+(프론트 로컬 실행 시)

### 0) 고객사 프로젝트로 초기화

```bash
make init GROUP=com.acme PROJECT=portal TITLE="ACME 포털" DRY_RUN=1   # 바뀔 내용만 미리보기
make init GROUP=com.acme PROJECT=portal TITLE="ACME 포털"             # 커밋된 깨끗한 git 작업 트리에서 한 번만 (재실행은 거부)
```

### 1-A) 전체 스택 한 번에 실행 (Docker Compose)

`.env`가 없으면 `cp .env.example .env`로 만든다. PostgreSQL 17이 기본이다. Oracle을 쓰는 프로젝트는 `.env`에 아래 두 값을 지정한다.

```dotenv
COMPOSE_FILE=docker-compose.yml:docker-compose.oracle.yml
DB_PORT=1521
```

Oracle Compose는 `FREEPDB1`에 연결하고 로컬 프로필에서 샘플 계정과 데이터를 등록한다. MySQL 설정과 외부 Oracle 운영 연결은 DB별 안내를 따른다. [프로젝트별 DB 설정](docs/DATABASES.md)

```bash
make doctor      # Docker Compose 버전과 데몬 연결 확인
make up          # 선택한 DB와 백엔드·프런트엔드가 준비될 때까지 대기 (최대 5분)
make smoke       # nginx 경유 화면 · /healthz · 로그인 · 사용자 조회(DB) 확인
make down        # 전체 중지
```

- 접속: http://localhost:3000 (로컬 계정 `admin / Admin1234!`, `user / User1234!`)
- `make up` 은 백엔드 준비(`/actuator/health/readiness`)와 프론트 응답(`/healthz`)까지 기다린 뒤 종료한다
- 로컬 compose 는 포트를 `127.0.0.1` 에만 연다 (다른 PC 에서 접속하려면 `.env` 의 `BIND_ADDRESS=0.0.0.0`)
- 운영 배포는 `docker-compose.prod.yml` + `.env.prod` → `make prod-config` → `make prod-up` ([docs/DEPLOY.md](docs/DEPLOY.md))

### 1-B) 서비스별 로컬 실행 (개발용)

```bash
make doctor MODE=local      # Docker, Java/JDK, Node.js/npm과 로컬 TCP 포트 확인

# 1) DB
make db                     # .env에서 선택한 DB만 기동

# 2) Backend  → http://localhost:8080/swagger-ui.html
make be                     # PostgreSQL 기본 설정
# Oracle을 선택한 경우: SPRING_PROFILES_ACTIVE=local,oracle make be

# IDE에서는 PostgreSQL이면 local, Oracle이면 local,oracle 프로필을 지정한다.

# 3) Frontend → http://localhost:5173
npm --prefix frontend ci && make fe   # 별도 터미널에서 실행. 설치 후에는 make fe

# 4) API 타입 생성 (별도 터미널에서 실행) → frontend/src/shared/api/schema.d.ts
make gen-api
make check-api              # 백엔드 계약과 저장된 타입 비교
```

- `make doctor MODE=local`은 Gradle 실행용 Java 17 이상과 백엔드용 JDK 25를 확인한다. Gradle이 이미 내려받은 JDK 25도 사용할 수 있다.
- 포트 점검은 Compose에 적용된 DB 공개 포트(PostgreSQL 5432, MySQL 3306, Oracle 1521), `SERVER_PORT`(기본 8080), Vite의 5173을 확인한다. 선택한 DB가 같은 Compose 프로젝트에서 해당 포트로 실행 중이면 통과한다.
- 호스트에서 실행하는 Oracle 백엔드의 기본 주소는 `jdbc:oracle:thin:@//localhost:1521/FREEPDB1`이다. 개발 DB의 포트나 계정을 바꾼 경우 백엔드 실행 환경에 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`를 전달한다.
- 점검에 실패하면 해결 방법과 함께 0이 아닌 종료 코드를 반환한다.
- 운영용 `JWT_SECRET` / `AES_KEY` 는 `make secrets` 로 만든다
- `make help` 로 전체 명령 목록을 본다

## 디렉터리

```
├── backend/                 Spring Boot
│   └── src/main/java/com/project/template
│       ├── common/          공통 (api 응답·페이징·SSE, 감사 로그, entity, 예외, logging, masking, crypto, excel, file, util)
│       ├── config/          JPA / Async(Virtual Thread) / Scheduling(ShedLock) / OpenAPI / AppProperties(app.*)
│       ├── security/        JWT, 401/403 처리, SecurityUtils
│       ├── auth/ user/      로그인 · 토큰 재발급 · 사용자 관리 · 운영 관리자 명령
│       └── batch/           Spring Batch 공통 실행기 (ManualBatchJob = 관리자 수동 실행)
├── frontend/                React + Vite
│   └── src
│       ├── app/             App, router, queryClient
│       ├── shared/          api client(axios/SSE), auth(store), ui(shadcn 방식), components(DataTable·검색폼), lib, hooks, config(env)
│       ├── features/        auth / home / user-admin / batch-admin / audit-log / 업무 도메인
│       └── layouts/
├── docs/                    아키텍처 · 컨벤션 · 배포 · 폐쇄망 · FDE 체크리스트
├── scripts/                 init-project.sh, smoke-test.sh, gen-secrets.sh 및 검증 스크립트
├── docker-compose.yml       로컬 개발 / 데모용
├── docker-compose.prod.yml  운영 배포용 (docs/DEPLOY.md)
├── Makefile
└── CLAUDE.md                AI 코딩 도구용 프로젝트 규칙
```

<!-- >>> sample -->
**샘플** (첫 도메인을 만들 때 복사할 구조):
- backend `.../sample/notice` (공지: JPA + MyBatis + 엑셀 + 배치 `sample/notice/batch`), `.../sample/assistant` (SSE 스트림)
- frontend `src/features/sample/` (공지 · AI 어시스턴트 · 대용량 그리드 · 샘플 대시보드)
- 첫 도메인을 만든 뒤 `make remove-samples` (미리보기 `DRY_RUN=1`) 로 한 번에 지운다
<!-- <<< sample -->

## 포함된 공통 기능

**Backend**
- `ApiResponse<T>` 공통 응답 + `GlobalExceptionHandler` (Security 401/403 포함 동일 포맷), SSE 스트림 응답(`SseStream`)
- `ErrorCode` 인터페이스 + 도메인별 enum
- 로그: traceId(FE→BE→로그→응답) · userId MDC, 요청/응답 access 로그, slow request 경고, **개인정보 자동 마스킹**(텍스트/JSON 로그 모두), prod JSON 로그
- Virtual Thread executor + MDC 전파(`MdcTaskDecorator`), `ParallelUtils.mapConcurrently` (동시성 제한 + 실패 전파)
- JPA Auditing(`BaseEntity`: created/updated at/by), MyBatis 동적 SQL · 정렬 whitelist · Cursor 스트리밍
- 목록 `PageResponse.of(rows, page, count)` (마지막 페이지면 COUNT 쿼리 생략), 기간 검색 `DateRangeCondition` (`[from, toExclusive)`)
- 인증: Refresh Token 회전 + 동시 요청용 재사용 유예(`JWT_REFRESH_REUSE_GRACE`, 기본 10초), 로그인 실패 잠금, 없는 계정도 bcrypt 비교를 한 번 수행(응답 시간으로 계정 존재를 추측하기 어렵게), 공개 API 는 Bearer 헤더를 읽지 않음
- 세션 무효화: 비밀번호 초기화·사용 중지·역할 변경·본인 비밀번호 변경 시 이미 발급된 access token 을 만료 전에 바로 거부(세션 버전 `sv` claim). 회전된 refresh token 이 유예 뒤에 다시 쓰이면(탈취 의심) 그 사용자의 세션을 모두 폐기
- 엑셀 다운로드 `ExcelExporter` (SXSSF 스트리밍, 수십만 건), 엑셀 일괄 업로드 `ExcelImporter` (헤더 검증, 행별 오류 모음, Zip Bomb 방어·최대 행 수 제한)
- 파일 업로드/다운로드 `FileStorage` (로컬 구현, Blob/S3 교체 가능, 확장자 whitelist, 실제 파일 시그니처 검증, path traversal 차단)
  - 업로드 첨부는 임시(TEMP)로 저장하고 업무 저장 때 확정한다. 보관 기간이 지난 임시 첨부는 정기 작업이 삭제한다. 저장소 삭제에 실패한 첨부는 삭제 대기 상태로 남겨 다음 정리에서 재시도한다 (`AttachmentCleanupService`).
- 외부 API 연동 `RestClientFactory` (timeout 강제, traceId 전파, 호출 로깅, 일시 오류만 재시도), 클라이언트 IP `ClientIpUtils`
- 기간 검색 검증 `@ValidDateRange` (시작 < 끝, 최대 일수), JPA `@Version` 동시 수정 충돌은 409
- 개인정보 컬럼 암호화 `AesGcmCipher` + JPA `EncryptedStringConverter`, `MaskingUtils`, `MaskingSerializers`
- 배치: `BatchJobRunner`, 스케줄러 + ShedLock, 관리자 수동 실행 API (입력값 선언 `ManualBatchJob.parameterSpecs()`, 중복 실행 409, 실행 이력·멈춘 실행 정리 API)
- 사용자 관리 API (목록·등록·권한 변경·비밀번호 초기화·사용 중지/재사용·잠금 해제), 첫 로그인 비밀번호 변경 강제(`pwc` claim), 공통 비밀번호 규칙
- 운영 최초 관리자 명령 `make prod-create-admin` / 분실 복구 `make prod-reset-admin-password` (비밀번호는 입력으로만)
- 감사 로그(개인정보 접속기록): `@AuditLog` 선언으로 행위자·IP·대상·결과 기록, 개인정보 다운로드 사유 필수, 추가 전용 테이블 + HMAC 체인 무결성 확인
- 감사 로그 외부 보관: 예약·수동 배치로 JSONL을 증분 내보낸다. 다음 실행에서 최신 보관 파일의 본문과 HMAC 체인을 검증하고 마지막 행을 DB와 대조한다. [배포 가이드](docs/DEPLOY.md#감사-로그-외부-보관)
- Flyway (local 전용 seed 분리), Actuator health probes(K8s/Docker), Swagger(prod 기본 off)

**Frontend**
- axios client: traceId 헤더, Bearer 토큰, 401 시 refresh 1회(single-flight) 후 재시도, `ApiError` 정규화; SSE 스트림 클라이언트(`streamSse` / `useSseStream`)
- 세션: 무활동 자동 로그아웃(`useIdleTimeout` + `IdleTimeoutDialog`, 만료 전 경고·연장), 여러 탭의 로그인·로그아웃 동기화(`authSync`)
- 감사 로그 화면(`/admin/audit-logs`: 검색·무결성 확인), 개인정보 다운로드 사유 입력(`AccessReasonDialog`)
- 사용자 관리 화면(`/admin/users`, ADMIN 메뉴, 사유 입력 후 엑셀), 배치 관리 화면(`/admin/batch`: 실행 폼·이력·상세·다시 실행·멈춘 실행 정리), 비밀번호 변경 화면(`/password`, 변경 필요 시 자동 이동)
- 런타임 env 주입(`env.js`) → 이미지 1개로 모든 환경 배포
- `DataTable` (서버 페이징/정렬, 번호형 페이지네이션), `VirtualTable` (5만 행 가상 스크롤)
- 목록 화면 부품: `useListSearch` (검색폼·페이지 상태, URL 복원 `enumParam` · `booleanParam` · `dateParam`), 검색폼 `FormField` · `FilterSelect`("전체" 포함) · `DateRangeFields`(기간 프리셋·시작>끝 검증) · `SearchActions`, 쿼리 파라미터 `cleanParams` · `rangeParams`(to → toExclusive), 변경 후 갱신 `useInvalidatingMutation`, 조회 실패 표시 `QueryError` · 빈 상태 `EmptyState`
- 업로드: `FileUploadField` (드래그&드롭, 확장자·용량 사전 검증, 진행률), 엑셀 일괄 업로드 `ExcelImportDialog` (양식 다운로드, 행별 오류 표)
- 기타: 역할별 표시 `Can`(실제 권한은 백엔드), 작성 중 이탈 확인 `useUnsavedChanges` + `UnsavedChangesDialog`, 복사 `useCopyToClipboard`, 표시 포맷(`formatFileSize` 등)
- shadcn 방식 UI: Button, Input, Label, Select, Dialog, AlertDialog(확인창), Checkbox, Badge, Card, Table, Tabs, Tooltip, Skeleton (색상은 token class 만 - 컨벤션 테스트로 강제)
- 폼: react-hook-form + zod, 서버 fieldErrors → 폼 필드 매핑(`applyFieldErrors`)
- 전역 에러 토스트(문의코드=traceId), ErrorBoundary, 인증 라우트 가드, lazy route, 로그인 사용자가 바뀌면 쿼리 캐시 비움
- 엑셀 다운로드(blob + `Content-Disposition` 한글 파일명)

## 검증 및 CI

로컬 검증 명령:
- Backend: `make be-test` (단위 + Testcontainers PostgreSQL 통합 테스트, Docker 없으면 `make be-test-unit`)
- Frontend: `make fe-check` (`typecheck` · `lint` · `vitest`) 및 `cd frontend && npm run build`

CI([.github/workflows/ci.yml](.github/workflows/ci.yml)) 검증 범위:
- `backend`: `./gradlew build` (단위 테스트 + Testcontainers PostgreSQL 통합 테스트)
- `mysql`: MySQL 8.4 통합 테스트와 내장 DB·첨부파일 백업 복원을 검증한다.
- `oracle`: Oracle Database Free 23에서 인증, 검색, 배치 및 감사 로그 통합 테스트를 실행한다.
- `frontend`: `typecheck` · `lint` · `vitest` · `build` + nginx 요청 제한/실제 IP 테스트(`frontend/nginx/test-nginx.sh`)
- `init-script`: `scripts/test-init-project.sh` (초기화 안전장치·결과)
<!-- >>> sample -->
- `init-script` / `remove-samples`: `scripts/test-remove-samples.sh` 및 `make remove-samples` 적용 후 백엔드·프론트 전체 빌드·테스트
<!-- <<< sample -->
- `stack-smoke`: `make init` → `make doctor` → `make up` → `make smoke` (nginx 경유 화면·로그인·사용자 조회), 사전 점검 회귀 테스트, `make check-api` (OpenAPI 계약 비교)
- `prod-compose`: 배포 설정, 내장 DB 기동·관리자 복구, DB·첨부파일 백업과 복원 점검을 검증한다. [배포 가이드](docs/DEPLOY.md#내장-postgresql과-첨부파일-볼륨-복원-점검)
- `https-browser`: Chromium으로 임시 TLS 프록시를 경유해 관리자 로그인, 보호 화면 새로고침 후 세션 복원, 로그아웃을 검증한다.

HTTPS 브라우저 테스트를 로컬에서 실행하려면 Docker와 OpenSSL이 필요하다.

```bash
(cd frontend && npm ci && npx playwright install chromium)
./scripts/test-https-browser.sh
```

백엔드 API를 변경하면 실행 중인 백엔드에서 `make gen-api`를 돌려 `schema.d.ts`를 갱신하고, 관련 화면과 함께 타입 검사를 실행한다. 기본 생성 경로는 `/v3/api-docs/contract`다. 백엔드 포트가 다르면 `API_DOCS_URL=http://127.0.0.1:<포트>/v3/api-docs/contract`를 지정한다.

## 문서

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 구조, 요청 흐름, 인증 흐름
- [docs/CONVENTIONS.md](docs/CONVENTIONS.md) — 코딩/DB/API/로그 규칙 (JPA vs MyBatis 기준 포함)
- [docs/DEPLOY.md](docs/DEPLOY.md) — 배포 (`docker-compose.prod.yml`, 필수 환경변수, 쿠키 Secure · Swagger · 포트 정책)
- [docs/AIRGAP.md](docs/AIRGAP.md) — 폐쇄망 반입 가이드
- [docs/FDE-CHECKLIST.md](docs/FDE-CHECKLIST.md) — 투입 첫 주 체크리스트
- [README·소스 점검 결과](docs/SOURCE-REVIEW.md) — 확인된 문제, 재현 결과와 수정 기준
- [추가 기능 제안](docs/FEATURE-PROPOSALS.md) — 도입 우선순위와 기능별 완료 기준
