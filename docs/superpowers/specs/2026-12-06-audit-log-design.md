# 감사 로그 · 개인정보 접속기록 설계 (로드맵 P1 "감사 로그 및 개인정보 열람 이력")

## 의도
고객사 보안 심의는 "누가 언제 어디서 어떤 개인정보를 처리했는가" 를 DB 에 남기고 점검할 수 있는지 묻는다.
지금 템플릿은 관리자 행위(`[User] ... by=`)와 요청(`[REQ]`)을 애플리케이션 로그 파일에만 남긴다 — 보관 기간·위변조 방지·조회 화면이 없다.
사용자 결정: **개인정보 안전성 확보조치 기준의 "접속기록" 요건을 기준**으로 만든다 (질문 대신 이 기준으로 진행 요청).

접속기록 요건 (개인정보의 안전성 확보조치 기준 제2조·제8조 요지 — 고객사 내부 관리계획으로 최종 확인):
- 항목: **계정**(식별자), **접속일시**, **접속지 정보**(IP), **처리한 정보주체 정보**, **수행업무**(조회·변경·삭제·다운로드 등)
- 보관: 1년 이상, 정보주체 5만 명 이상·고유식별정보·민감정보 처리 시스템은 2년 이상
- 점검: 월 1회 이상, 개인정보 다운로드는 사유 확인 (내부 관리계획에 정한 경우)
- 위·변조 및 도난·분실 방지를 위해 안전하게 보관

## 목표
- 감사 기록 `audit_log` 테이블: 행위자(아이디·역할), 일시, IP, traceId, 행위 코드, 대상(정보주체 식별자·건수), 사유, 결과
- 선언형 기록: 컨트롤러 메서드에 `@AuditLog(action = ..., target = ...)` — 고객사 도메인이 한 줄로 붙인다
- 개인정보 다운로드 사유: `@AuditLog(requireReason = true)` 이면 `X-Access-Reason` 헤더가 없을 때 400 (핸들러 실행 전)
- 템플릿 핵심 행위 기록: 로그인 성공·실패, 로그아웃, 본인 비밀번호 변경, 관리자 사용자 변경 6종, 배치 실행·정리, 첨부 다운로드,
  관리자 사용자 목록 조회(개인정보 조회), 사용자 목록 엑셀(개인정보 다운로드, 사유 필수), 감사 로그 조회·무결성 확인, 운영 명령(create-admin 등)
- 위·변조 방지: DB 트리거로 UPDATE·DELETE·TRUNCATE 거부 + 행마다 HMAC 체인 → 관리자 화면 "무결성 확인"
- 관리자 화면 '감사 로그': 기간·아이디·행위·결과·대상 검색(서버 페이징), 사유·대상 표시, 무결성 확인

## 비목표
- 보관 기간이 지난 기록 자동 삭제 (요건은 최소 보관 기간. 삭제는 DBA 가 트리거를 끄고 하는 운영 절차로 문서화)
- 외부 저장소(WORM·SIEM) 전송, 별도 감사 DB — 문서에 권장 구성으로만
- 감사 전용 역할(AUDITOR) — 역할은 USER/ADMIN 그대로
- 감사 로그 엑셀 내보내기, 월간 점검 보고서 생성
- 데이터 변경 전·후 값(diff) 저장, 모든 GET 요청 기록 (선언한 곳만 기록)

## 반(反)목표
- 감사 기록에 비밀번호·토큰·주민번호 같은 값이 남는 것 (대상은 식별자, 상세는 마스킹)
- 감사 기록 실패가 업무 요청을 깨뜨리는 것 (기록 실패는 ERROR 로그, 요청은 그대로)
- 업무 트랜잭션이 롤백됐는데 "성공" 으로 남거나, 실패한 요청(로그인 실패 등)이 기록되지 않는 것
- 사유가 필요한 다운로드가 사유 없이 실행된 뒤에 거부되는 것 (거부는 파일 생성 전)
- 샘플 제거(`make remove-samples`)·기존 테스트·로컬 흐름이 바뀌는 것

## 현재 상태 (확인한 사실)
- 요청마다 MDC `traceId`(TraceIdFilter), `userId`=loginId(UserMdcFilter). `server.request.header.forwarded.strategy: framework` → `request.getRemoteAddr()` 가 실제 접속 IP
- AOP 의존성 없음 (spring-boot-starter-aspectj 미포함). 서비스는 `@Transactional`, 컨트롤러는 트랜잭션 밖
- 개인정보: `users.phone`(암호화)·`email`·`name`. 관리자 사용자 목록(`GET /api/admin/users`)이 이름·이메일을 보여준다 — 템플릿 안의 실제 개인정보 조회 지점
- 엑셀: `ExcelExporter` + 샘플 공지 엑셀(개인정보 없음). 프론트 `downloadFile(url, params, name)` (axios blob)
- 첨부 다운로드 `GET /api/files/{id}` (`AttachmentAccessPolicy`)
- 마이그레이션 최신 V5. 운영 명령(`create-admin`·`reset-admin-password`)은 웹 없이 `AdminAccountService` 로 실행

## 접근 방식
**기록 방식**
- **A. MVC 인터셉터 + `@AuditLog` + 요청 단위 `AuditContext` (선택)** — 새 의존성 없음. 응답 상태·예외를 보고 성공/실패를 정하고,
  사유 검사를 핸들러 전에 한다. 경로 변수로 대상을 잡고, 목록처럼 결과에서 대상이 나오면 코드에서 `AuditContext` 에 넣는다
- B. AOP(`@Around`) + SpEL — aspectj 스타터 추가, 대상 식을 문자열(SpEL)로 써야 해 오타가 런타임에야 드러남
- C. Hibernate Envers·DB 트리거로 데이터 변경 이력 — 조회·다운로드(접속기록의 핵심)를 못 남김

**위·변조 방지**
- **a. 트리거(추가만 허용) + HMAC 체인 (선택)** — 앱·실수로 고칠 수 없고, DB 권한으로 트리거를 끄고 고쳐도 키 없이는 체인을 다시 만들 수 없어 무결성 확인에서 드러남
- b. 트리거만 — DB 권한자가 트리거를 끄고 고치면 흔적이 없음
- c. 외부 WORM 저장소 전송 — 고객사 인프라 의존, 문서 권장으로만

## 설계

### 1. 테이블 (`V6__create_audit_log.sql`)
```sql
CREATE TABLE audit_log (
    id             BIGSERIAL PRIMARY KEY,
    occurred_at    TIMESTAMP    NOT NULL,           -- KST LocalDateTime
    actor_id       BIGINT,                          -- 로그인 실패·운영 명령은 null
    actor_login_id VARCHAR(100) NOT NULL,           -- 로그인 실패는 입력한 아이디, 운영 명령은 'command'
    actor_role     VARCHAR(20),
    client_ip      VARCHAR(45),                     -- 운영 명령은 null
    trace_id       VARCHAR(64),
    action         VARCHAR(50)  NOT NULL,           -- AuditActions 코드
    target_type    VARCHAR(50),                     -- USER, ATTACHMENT, BATCH_JOB, BATCH_EXECUTION, AUDIT_LOG ...
    target_ids     VARCHAR(2000),                   -- 정보주체·대상 식별자 (쉼표, 최대 100개, 넘으면 '...')
    target_count   INTEGER,                         -- 목록·다운로드 건수
    reason         VARCHAR(500),                    -- 개인정보 다운로드 사유
    result         VARCHAR(10)  NOT NULL,           -- SUCCESS / FAILURE
    error_code     VARCHAR(20),                     -- 실패 시 ErrorCode (A001, C001 ...)
    detail         VARCHAR(1000),                   -- 검색 조건 등 (마스킹 후)
    prev_hash      VARCHAR(64)  NOT NULL,
    hash           VARCHAR(64)  NOT NULL
);
CREATE INDEX idx_audit_log_occurred_at ON audit_log (occurred_at);
CREATE INDEX idx_audit_log_actor ON audit_log (actor_login_id, occurred_at);
CREATE INDEX idx_audit_log_action ON audit_log (action, occurred_at);
-- UPDATE/DELETE 행 트리거 + TRUNCATE 문장 트리거: 예외 'audit_log 는 추가만 할 수 있습니다'
```

### 2. 기록 (`common/audit` 패키지 — 샘플에 의존하지 않음)
- `@AuditLog(action = String, targetType = "", target = "" /* 경로 변수 이름 */, requireReason = false)` — 컨트롤러 메서드에 붙인다
- `AuditActions` 상수 (문자열 코드, 고객사가 자기 코드 추가 가능):
  `LOGIN, LOGOUT, PASSWORD_CHANGE, USER_CREATE, USER_PASSWORD_RESET, USER_DISABLE, USER_ENABLE, USER_UNLOCK, USER_ROLE_CHANGE,
  PERSONAL_DATA_VIEW, PERSONAL_DATA_DOWNLOAD, FILE_DOWNLOAD, BATCH_RUN, BATCH_RECOVER, AUDIT_LOG_VIEW, AUDIT_LOG_VERIFY, ADMIN_COMMAND, ACCESS_DENIED`
- `AuditContext` (요청 단위, 인터셉터가 만들고 지운다): `targets(type, Collection<?> ids)`, `count(int)`, `detail(String)`, `actor(loginId)`(로그인처럼 인증 전 요청)
- `AuditLogInterceptor` (`/api/**`):
  - preHandle: `@AuditLog` 없으면 통과. `requireReason` 이면 `X-Access-Reason` 헤더(UTF-8 percent-encoding) 디코드·trim, 비면 **400 `C001` + fieldErrors `reason` "개인정보 다운로드 사유를 입력하세요."**, 500자 초과는 "사유는 500자 이하여야 합니다.".
    preHandle 이 예외를 던지면 이 인터셉터의 afterCompletion 이 불리지 않으므로, **거부 FAILURE 는 preHandle 에서 직접 기록**한 뒤 `BusinessException` 을 던진다 (GlobalExceptionHandler 가 응답)
  - afterCompletion: 결과 = 예외 없고 상태 < 400 이면 SUCCESS, 아니면 FAILURE + `error_code`. GlobalExceptionHandler 는 응답한 ErrorCode 를
    요청 속성 `AuditLogInterceptor.ERROR_CODE_ATTRIBUTE` 에 남긴다. 대상 = `AuditContext` 값, 없으면 `target` 경로 변수
  - Spring Security 가 URL 단계에서 막은 요청(인증된 사용자의 403)은 인터셉터까지 오지 않는다 → `RestAccessDeniedHandler` 가
    `ACCESS_DENIED` (detail = `METHOD URI`, FAILURE `A100`)로 기록. 401(미인증)은 기록하지 않는다 (토큰 만료마다 생기는 잡음)
  - 행위자 = `SecurityUtils` (id·loginId·role), 없으면 `AuditContext.actor`, 그것도 없으면 `anonymous`
  - 컨트롤러가 트랜잭션 밖이므로 기록 시점에 업무 트랜잭션은 이미 커밋/롤백됐다 → 결과가 실제와 같다
- `AuditLogWriter.write(AuditEvent)`: `REQUIRES_NEW` 트랜잭션, `pg_advisory_xact_lock` 으로 직렬화 → 마지막 행 hash 를 `prev_hash` 로, `hash = HMAC-SHA256(key, prev_hash | 각 컬럼 정규화 문자열)`. 첫 행의 prev_hash = 64개 '0'
  - `occurred_at` 은 마이크로초로 자른 값으로 저장·계산한다 (PostgreSQL TIMESTAMP 정밀도 — 다시 읽어 계산해도 같은 값)
  - 키: `app.crypto.aes-key` 에서 파생 (`HMAC(aesKey, "audit-log-chain")`) — 새 환경변수 없이 운영 키 관리에 따라간다. 키를 바꾸면 그 이전 체인은 옛 키로만 확인된다 (문서화)
  - 쓰기 실패는 `log.error("[Audit] write failed action={} ...")` 후 삼킨다 (요청은 이미 끝남) — 이 한 곳만 예외를 삼키는 이유를 주석으로
- 마스킹: `detail` 은 `MaskingUtils.maskAll` 후 1000자, `target_ids` 는 식별자(loginId·id)만

### 3. 템플릿 핵심 적용
| 엔드포인트 | action | 대상 |
|---|---|---|
| `POST /api/auth/login` | LOGIN | 행위자 = 입력 아이디(`AuditContext.actor`), 실패 시 FAILURE `A001` 등 |
| `POST /api/auth/logout` | LOGOUT | — |
| `POST /api/auth/password` | PASSWORD_CHANGE | USER 본인 |
| `POST /api/admin/users`, `.../reset-password`, `disable`, `enable`, `unlock`, `PATCH .../role` | USER_* | USER `loginId` (role 은 detail `role=ADMIN`) |
| `GET /api/admin/users` | PERSONAL_DATA_VIEW | USER, 이 페이지 loginId 들 + 건수, detail = 검색 조건 |
| `GET /api/admin/users/excel` (신규) | PERSONAL_DATA_DOWNLOAD, 사유 필수 | USER, 건수(대상 id 는 남기지 않고 detail = 검색 조건) |
| `GET /api/files/{id}` | FILE_DOWNLOAD | ATTACHMENT `id` |
| `POST /api/admin/batch/{name}[/async]`, `.../recover` | BATCH_RUN / BATCH_RECOVER | BATCH_JOB `name` / BATCH_EXECUTION `id` |
| `GET /api/admin/audit-logs`, `.../verify` | AUDIT_LOG_VIEW / AUDIT_LOG_VERIFY | detail = 검색 조건·범위 |
| 운영 명령 create-admin / reset-admin-password | ADMIN_COMMAND | USER `loginId`, 행위자 `command`, detail = 명령 이름 |
- 사용자 목록 엑셀: 목록과 같은 검색 조건, 열 = 아이디·이름·이메일·역할·상태·등록일시 (전화번호 제외), MyBatis cursor + `ExcelExporter`
- `/api/auth/refresh`·`/me` 는 기록하지 않는다 (30분마다 생기는 잡음, 접속은 로그인으로 남는다)

### 4. 조회·무결성 API (ADMIN)
- `GET /api/admin/audit-logs?from=&toExclusive=&actor=&action=&result=&target=&page=&size=` → `PageResponse<AuditLogRow>` (MyBatis, 최신순, 기간 `[from, toExclusive)` 날짜, `from` 없으면 최근 7일)
  - `actor` 는 아이디 정확히 일치, `target` 은 `target_ids` 부분 일치(LIKE, `%`·`_` 이스케이프)
- `GET /api/admin/audit-logs/verify?from=&toExclusive=` → `AuditVerifyResult(checked, valid, firstBrokenId)` — 범위 첫 행의 prev_hash 를 바로 앞 행 hash 와 대조하고, 범위 행을 cursor 로 다시 계산. 범위 최대 31일 (넘으면 400)

### 5. 프론트
- **감사 로그 (`features/audit-log`, 라우트 `/admin/audit-logs`, 메뉴 '감사 로그' `roles: ['ADMIN']`)**: 검색(기간 기본 최근 7일·아이디·행위 Select·결과·대상) + `DataTable`(일시·아이디·역할·IP·행위·대상·건수·사유·결과) + [무결성 확인] (같은 기간, 31일 초과 시 버튼 비활성 안내) → 결과 표시 ("n건 확인, 이상 없음" / "#id 부터 기록이 맞지 않습니다")
- 행위 라벨 `AUDIT_ACTION_LABEL` (모르는 코드는 코드 그대로)
- **다운로드 사유**: `AccessReasonDialog` (사유 필수, 500자) + `downloadFile(url, params, name, { reason })` → 헤더 `X-Access-Reason: encodeURIComponent(reason)`
- 사용자 관리 화면에 [엑셀 다운로드] → 사유 입력 → 현재 검색 조건으로 다운로드

### 6. 문서
- `CONVENTIONS.md`: 감사 로그 절 (`@AuditLog` 붙이는 기준: 개인정보를 보여주거나 내려주는 API·관리자 변경 API, `AuditContext` 사용 예, 사유 필수 다운로드)
- `DEPLOY.md`: 보관(최소 2년, 백업은 별도 매체), 무결성 확인, 키 교체 영향, 삭제는 DBA 절차(트리거 비활성 → 삭제 → 활성, 그 자체를 기록)
- `FDE-CHECKLIST.md`: 접속기록 항목 체크 갱신 (월 1회 점검 담당, 보관 기간 1년/2년 판단)

## 테스트
- 백엔드 단위: HMAC 체인 계산·검증 (변조·삭제 감지), 사유 헤더 디코드(한글·공백·500자)
- 백엔드 통합 (`ApiIntegrationTestBase` + JdbcTemplate):
  - 로그인 성공·실패(입력 아이디·A001)·로그아웃·비밀번호 변경 기록, 관리자 변경 6종·배치 실행/정리·첨부 다운로드 기록 (대상·결과·IP·traceId)
  - 업무 실패(409 U003 등) → FAILURE + error_code, DB 확인 403(`ActiveAdminGuard`) → FAILURE `A100`, USER 가 관리자 URL 호출 → ACCESS_DENIED
  - 사용자 목록 조회 → PERSONAL_DATA_VIEW 대상 loginId·건수, 엑셀: 사유 없으면 400 + FAILURE 기록 + 파일 미생성, 사유 있으면 xlsx + 사유·건수 기록
  - UPDATE·DELETE·TRUNCATE 거부, 체인 검증 정상 → 트리거를 잠시 끄고 한 행 변조 → `firstBrokenId` (테스트 끝에 원복)
  - 감사 로그 검색(기간 경계·아이디·행위·결과·대상 LIKE 이스케이프)·USER 403·31일 초과 검증 400, 조회 자체가 AUDIT_LOG_VIEW 로 기록
  - 운영 명령 create-admin 이 ADMIN_COMMAND 로 기록
- 프론트: api 훅(MSW) · 감사 로그 페이지(검색·무결성 확인 결과) · `AccessReasonDialog`(필수·500자) · `downloadFile` 사유 헤더 · 사용자 엑셀 흐름 · 메뉴 ADMIN 전용
- 스크립트: `test-remove-samples.sh`, 샘플 제거 worktree 빌드

## 빌더에게 남긴 것
- 정규화 문자열 형식(구분자·null 표기), DTO·컴포넌트 분할, 문구 세부, 행위 라벨 문구
