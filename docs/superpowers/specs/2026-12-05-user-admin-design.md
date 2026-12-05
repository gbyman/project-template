# 운영 첫 관리자 · 사용자 관리 설계 (리뷰 "추가하면 좋은 항목")

## 의도
자체 로그인으로 배포한 운영 환경에서 계정을 만들 방법이 없다. 지금은 bcrypt 해시를 만들어 `psql` 로 직접 INSERT 해야 하고
(셸이 `$` 를 풀어 해시가 깨지는 실수가 실제로 있었다), 그 뒤 관리자가 다른 사용자를 만들 화면·API 도 없다.
고객사 프로젝트에서는 **관리자가 화면에서 사용자를 직접 등록**하므로(사용자 답변), 최초 관리자 1명을 안전하게 만드는 명령과
관리자 사용자 관리 화면, 관리자가 정한 비밀번호를 사용자가 첫 로그인 때 바꾸게 하는 흐름을 템플릿에 둔다.

## 목표
- `make prod-create-admin` 한 번으로 운영 DB 에 최초 관리자 생성 (비밀번호는 입력으로만 받고 어디에도 남지 않음)
- 관리자가 비밀번호를 잊어도 `make prod-reset-admin-password` 로 복구 (같은 명령 모드)
- 관리자 화면: 사용자 목록·검색, 등록, 비밀번호 초기화, 사용 중지·재사용 (ADMIN 전용, 백엔드가 강제)
- 관리자가 등록·초기화한 계정은 첫 로그인 때 비밀번호 변경을 강제 (변경 전에는 다른 API 를 백엔드가 거부)
- 본인 비밀번호 변경 화면 (강제 변경과 자발적 변경 공용)
- 비밀번호 규칙 하나를 백엔드(Bean Validation)·명령·프론트(zod)가 같이 쓴다

## 비목표
- SSO 연동과 외부 식별자 매핑 (템플릿에 SSO 예제가 없다)
- 사용자 정보 수정(이름·이메일·역할 변경), 삭제, 일괄 등록(엑셀 업로드)
- 비밀번호 만료 주기, 재사용 금지 이력, 비밀번호 찾기(메일 발송)
- K8s Job 매니페스트 (문서에 실행 방법만)

## 반(反)목표
- 초기 비밀번호가 env 파일·명령 인자·셸 히스토리·로그·`docker inspect` 에 남는 것
- 관리자가 자기 자신을 사용 중지하거나, 마지막 사용 가능 관리자를 잃어 아무도 관리할 수 없게 되는 것
- 비밀번호 변경이 필요한 사용자가 토큰만으로 업무 API 를 쓰는 것 (프론트 우회 포함)
- 로컬 개발 흐름(`make up`, 시드 계정 로그인, 기존 테스트)이 바뀌는 것

## 현재 상태 (확인한 사실)
- `users` 테이블(V1 + V3 잠금 컬럼), `User` 엔티티에 `changePassword()`·`disable()` 있으나 호출하는 곳 없음, `enable()` 없음
- 관리자 API 는 `POST /api/admin/users/{loginId}/unlock` 하나. `/api/admin/**` 는 SecurityConfig 에서 ADMIN 전용
- 로그인 응답 `TokenResponse(accessToken, expiresIn, user: UserInfo(id, loginId, name, role))`, refresh 는 HttpOnly 쿠키 + 회전
- access token claim: `uid`, `name`, `roles`. `/api/auth/me` 는 DB 에서 사용자 조회
- 이미지 ENTRYPOINT `docker-entrypoint.sh` → `java $JAVA_OPTS -jar app.jar "$@"` (인자 전달 가능)
- 프론트: `ProtectedRoute(requireAdmin)`, `authStore.user`, 메뉴 `MENUS: MenuItem[]` (roles 필드 없음)
- `docs/DEPLOY.md` "최초 관리자 계정" 절이 psql 방식, `scripts/test-prod-compose.sh` 가 같은 방식으로 등록·로그인 확인

## 접근 방식 (사용자 선택)
| 결정 | 선택지 | 선택 |
|---|---|---|
| 최초 관리자 생성 | **A 명령**(일회성 실행) / B 환경변수 자동 생성 / C 첫 접속 설정 화면 | A — 비밀값이 남지 않고 psql 절차를 그대로 대체 |
| 임시 비밀번호 | **첫 로그인 때 변경 강제** / 강제 없음 | 강제 — 관리자가 사용자 비밀번호를 계속 아는 상태를 없앤다 |
| 강제 방식 | **A 토큰 claim** / B 요청마다 DB 확인 | A — 요청당 DB 조회 없음 |
| 관리자 비밀번호 분실 | **a 복구 명령** / b psql 비상 절차 / c 범위 밖 | a — 유일한 관리자 분실은 흔하고, 같은 명령 모드에 하나 추가 |
| 명령 구현 (Claude) | **같은 이미지의 명령 모드** / 셸+psql / 토큰 보호 API | 명령 모드 — 외부 DB·K8s 에서도 같은 방법, 해시 도구 불필요 |

## 설계

### 1. 비밀번호 규칙 (Claude 결정)
- 10~100자, 영문·숫자·특수문자 중 2종류 이상, 아이디와 같으면 안 됨 (KISA 권고의 "2종 10자" 기준)
- 백엔드: `@Password` Bean Validation 제약 + `PasswordPolicy` (명령 모드에서도 같은 검사, 아이디 비교는 서비스에서)
- 프론트: `shared/lib/password.ts` 의 zod 스키마가 같은 규칙. 서버 `fieldErrors` 는 폼 필드로 매핑
- 위반: 400 `C001` + `fieldErrors` (명령 모드는 메시지 출력 후 종료 코드 1)

### 2. DB
- 새 마이그레이션 `V4__add_password_change_required_to_users.sql`: `password_change_required BOOLEAN NOT NULL DEFAULT FALSE`
  (기존 사용자·시드·명령으로 만든 관리자는 false)
- 기존 V 파일 수정 금지. local 시드는 그대로

### 3. 최초 관리자 명령 (`create-admin` 명령 모드)
- 실행: `java -jar app.jar create-admin --login-id=<id> --name=<이름>`, 비밀번호는 **표준입력 첫 줄**
- 동작: 웹 서버 없이 기동(`web-application-type=none`, 스케줄러·배치 자동 실행 없음) → Flyway 적용 → 검사 → 생성 → 종료 코드 0
- 거부(종료 코드 1, 이유 출력, 아무것도 만들지 않음): 사용 가능한(enabled) ADMIN 이 이미 있음 / 같은 아이디 존재 / 규칙 위반 / 표준입력 비어 있음
- 생성된 관리자는 `password_change_required = false` (본인이 정한 비밀번호)
- 비밀번호·해시는 로그에 남기지 않는다. 생성 로그는 loginId 만
- `make prod-create-admin LOGIN_ID=admin NAME=관리자`:
  - 터미널이면 비밀번호를 화면에 보이지 않게 두 번 입력받아 일치 확인, 터미널이 아니면 표준입력 첫 줄 (자동화·테스트용)
  - `$(PROD_COMPOSE) run --rm -T --no-deps backend create-admin ...` 의 표준입력으로 전달 (인자·환경변수 사용 안 함)
  - 내장 DB(`db` profile)는 실행 중이어야 함 → 안내 문구 (`make prod-up` 후 실행)
  - `prod-env-check` 선행
- K8s: 같은 이미지·인자의 일회성 Job (DEPLOY.md 에 예시 명령, 매니페스트는 비목표)

### 3-1. 관리자 비밀번호 복구 명령 (`reset-admin-password` 명령 모드, 사용자 선택 a)
- 실행: `java -jar app.jar reset-admin-password --login-id=<id>`, 새 비밀번호는 표준입력 첫 줄
- 대상은 **ADMIN 역할인 기존 계정만** (USER 계정은 거부 — 일반 사용자 초기화는 관리자 화면에서)
- 동작: 규칙 검사 → 비밀번호 변경, 잠금·실패 횟수 초기화, 사용 재개(enabled = true), `password_change_required = false`
  (서버에 접속한 운영자가 정한 비밀번호), 그 계정의 refresh token 모두 폐기
- 거부(종료 코드 1, 아무것도 바꾸지 않음): 없는 아이디 / ADMIN 아님 / 규칙 위반 / 표준입력 비어 있음
- `make prod-reset-admin-password LOGIN_ID=admin` (입력 방식·전달 방식은 `prod-create-admin` 과 같음)

### 4. 비밀번호 변경 강제
- access token 에 claim `pwc: true` (변경 필요일 때만)
- 이 claim 이 있는 토큰으로 허용하는 API: `GET /api/auth/me`, `POST /api/auth/password`, `POST /api/auth/logout`, `POST /api/auth/refresh`
  그 외 인증 API 는 403 + 새 코드 `A103` "비밀번호를 변경해야 합니다." (Security 필터 단계, 기존 403 JSON 형식)
- 로그인·refresh 응답 `UserInfo` 에 `passwordChangeRequired` 추가 (`/me` 도)
- 관리자가 비밀번호를 초기화하거나 사용 중지하면 그 사용자의 refresh token 을 모두 폐기 (이미 발급된 access token 은 만료(기본 30분)까지 유효 — 문서화)

### 5. 본인 비밀번호 변경
- `POST /api/auth/password` `{ currentPassword, newPassword }` → 현재 비밀번호 확인(틀리면 400 새 코드 `A104`), 규칙 검사,
  현재와 같으면 400 (`fieldErrors.newPassword`), 성공 시 flag 해제 + 그 사용자의 다른 refresh token 폐기 + **새 토큰 발급**(쿠키 포함, 로그인 응답과 같은 형태)
- 현재 비밀번호 확인 실패도 로그인 실패 횟수에 넣지 않는다 (이미 인증된 세션) — Claude 결정

### 6. 관리자 사용자 관리 API (`/api/admin/users`, ADMIN)
- `GET /api/admin/users?keyword=&role=&enabled=&page=&size=&sort=` → `PageResponse<UserRow>` (MyBatis, 아이디·이름 부분 검색)
  `UserRow(id, loginId, name, email, role, enabled, locked, passwordChangeRequired, createdAt)` — 전화번호(암호화 컬럼)는 목록에 없음
- `POST /api/admin/users` `{ loginId, name, email?, role, password }` → 201 + id. 아이디 중복 409 새 코드 `U001`. flag = true
- `POST /api/admin/users/{loginId}/reset-password` `{ password }` → flag = true, 잠금·실패 횟수 초기화, refresh token 폐기
- `POST /api/admin/users/{loginId}/disable` / `enable` → disable 시 refresh token 폐기.
  자기 자신 사용 중지 거부, 마지막 사용 가능 ADMIN 사용 중지 거부 → 409 새 코드 `U002`
- 요청한 관리자 확인 (Claude 결정, builder check): 변경 API(등록·초기화·사용 중지·재사용·잠금 해제)는 요청자를 DB 에서 읽어
  사용 가능한 ADMIN 이 아니면 403 `A100`. 사용 중지된 관리자가 남은 토큰(최대 access TTL)으로 관리자를 새로 만들거나
  다른 관리자를 사용 중지하는 것을 막는다. 관리자 변경은 드물어 비용이 작고, 일반 요청에는 DB 조회를 더하지 않는다
- 기존 `unlock` 유지. 모든 변경은 `[User] ... by=<관리자 loginId>` 로그 (비밀번호 제외)
- 없는 loginId → 404 `C404`

### 7. 프론트
- `features/user-admin/` (공통 기능, 샘플 아님): `types.ts`·`api.ts`(`userAdminKeys`)·`UserAdminPage.tsx`(DataTable, 검색·필터)·
  `UserCreateDialog.tsx`·`ResetPasswordDialog.tsx`, 사용 중지·재사용·잠금 해제는 확인 다이얼로그
- 라우트 `/admin/users` (`ProtectedRoute requireAdmin`), 메뉴 '사용자 관리' 는 ADMIN 에게만 (`MenuItem.roles` 추가해 필터)
- `features/auth/PasswordChangePage.tsx` (`/password`): 현재·새·확인 비밀번호. 성공 시 새 토큰으로 세션 갱신 후 원래 가려던 곳 또는 `/`
- `ProtectedRoute`: `user.passwordChangeRequired` 면 `/password` 외 모든 경로를 `/password` 로 보낸다. 헤더에 '비밀번호 변경' 링크
- API 가 `A103` 을 주면(다른 탭 등) 전역 처리로 `/password` 이동

### 8. 문서·검증
- DEPLOY.md "최초 관리자 계정": psql 절차 → `make prod-create-admin`, 분실 시 `make prod-reset-admin-password`, K8s Job 예시, 이후 사용자는 화면에서 등록 · 첫 로그인 변경
- CONVENTIONS(보안 절)·README 공통 기능 목록·FDE-CHECKLIST(배포 단계)에 반영
- 테스트:
  - 백엔드 통합: 관리자 API 권한(USER 403), 등록·중복·규칙 위반, 초기화 후 refresh 폐기, 자기·마지막 관리자 사용 중지 거부,
    `pwc` 토큰의 허용/거부 API, 비밀번호 변경 후 새 토큰으로 업무 API 통과, 현재 비밀번호 오류
  - 명령 모드: 생성 성공, 관리자 존재 시 거부, 규칙 위반·빈 입력 거부, 출력·로그에 비밀번호 없음
  - 복구 명령: 잠기고 사용 중지된 관리자 복구 후 로그인, USER 계정·없는 아이디 거부, refresh token 폐기
  - 사용 중지된 관리자의 남은 토큰으로 관리자 변경 API → 403
  - 프론트: api 훅, 등록·초기화 Dialog(검증·fieldErrors), PasswordChangePage, ProtectedRoute 강제 이동, ADMIN 메뉴 노출
  - `scripts/test-prod-compose.sh` 의 최초 관리자 단계를 `make prod-create-admin`(표준입력)으로 교체, 두 번째 실행 거부,
    `make prod-reset-admin-password` 후 새 비밀번호로 로그인 확인
- `make remove-samples` 이후에도 동작 (샘플 비의존). `make init` 테스트 통과

## 구현자에게 맡기는 것
- 명령 모드의 Spring 구성 방법(ApplicationRunner + 프로필/인자 판별 등), Security 필터 위치, 화면 배치·문구
- `UserRow.locked` 계산 위치(SQL vs 서비스), 정렬 허용 컬럼
