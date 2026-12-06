# 운영 첫 관리자 · 사용자 관리 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `make prod-create-admin` 으로 운영 최초 관리자를 만들고(분실 시 `make prod-reset-admin-password`), 관리자가 화면에서 사용자를 등록·초기화·사용 중지하며, 관리자가 정한 비밀번호는 첫 로그인 때 바꾸도록 백엔드가 강제한다.

**Architecture:** 비밀번호 규칙은 `PasswordPolicy`(백엔드·명령 공용)와 `shared/lib/password.ts`(프론트) 두 곳에 같은 값으로 둔다. 강제 변경은 access token claim `pwc` 를 Security 필터가 보고 허용 목록 밖 요청을 403 `A103` 으로 막는다. 명령 모드는 `main()` 이 첫 인자로 판별해 웹 서버 없는(`NONE`) 컨텍스트를 `command` 프로필로 띄우고, 입력 검사는 기동 전에, DB 검사는 `AdminAccountService` 에서 한다.

**Tech Stack:** Spring Boot 4.2 / Spring Security 7 (OAuth2 Resource Server, Nimbus HS256) / JPA + MyBatis / Flyway, React 19 + React Router + TanStack Query/Table + react-hook-form/zod + Vitest/MSW, GNU make + bash, Docker Compose

**Spec:** `docs/superpowers/specs/2026-12-05-user-admin-design.md`

## Global Constraints

- 비밀번호 규칙: 길이 10~100자, 영문(`[A-Za-z]`)·숫자(`[0-9]`)·특수문자(영문·숫자·공백이 아닌 문자) 중 **2종류 이상**, 아이디와 같으면 안 됨
- 규칙 문구 (백엔드·명령·프론트 동일):
  - `비밀번호는 10~100자, 영문·숫자·특수문자 중 2종류 이상이어야 합니다.`
  - `비밀번호는 아이디와 같을 수 없습니다.`
  - `새 비밀번호가 현재 비밀번호와 같습니다.`
- 규칙 위반 응답: 400 `C001` + `fieldErrors[].field` = 요청 필드 이름 (`password` / `newPassword`)
- 새 에러 코드 (한 번 정하면 바꾸지 않음):
  - `A103` 403 `비밀번호를 변경해야 합니다.`
  - `A104` 400 `현재 비밀번호가 올바르지 않습니다.` (`fieldErrors` 에 `currentPassword`)
  - `U001` 409 `이미 사용 중인 아이디입니다.` (`fieldErrors` 에 `loginId`)
  - `U002` 409 `자기 자신이나 마지막 관리자는 사용 중지할 수 없습니다.`
- 아이디 형식 (Claude 결정): `^[A-Za-z0-9._-]{3,50}$`, 문구 `아이디는 영문·숫자·._- 3~50자입니다.`
- 마이그레이션: 새 파일 `V4__add_password_change_required_to_users.sql` → `ALTER TABLE users ADD COLUMN password_change_required BOOLEAN NOT NULL DEFAULT FALSE;`. 기존 V 파일 수정 금지
- JWT claim 이름 `pwc`, 값 `true`. 변경이 필요할 때만 넣는다
- `pwc` 토큰으로 허용: SecurityConfig `PUBLIC_ENDPOINTS` 전부 + `GET /api/auth/me` + `POST /api/auth/password`. 나머지는 403 `A103`
- 명령: `create-admin --login-id=<id> --name=<이름>` / `reset-admin-password --login-id=<id>`, 비밀번호는 **표준입력 첫 줄** (끝의 `\r` 제거). 성공 종료 코드 0, 모든 거부·사용법 오류 1
- 명령 출력 문구:
  - 성공: `✔ 관리자 생성 완료: <id>` / `✔ 관리자 비밀번호 재설정 완료: <id>` (stdout)
  - 거부 (stderr): `이미 사용 가능한 관리자가 있습니다. 비밀번호를 잊었다면 reset-admin-password 를 사용하세요.` / `이미 사용 중인 아이디입니다: <id>` / `없는 아이디입니다: <id>` / `관리자(ADMIN) 계정이 아닙니다: <id>` / `표준입력 첫 줄에서 비밀번호를 읽지 못했습니다.` / 규칙 문구 / 사용법 `사용법: create-admin --login-id=<id> --name=<이름> | reset-admin-password --login-id=<id> (비밀번호는 표준입력 첫 줄)`
- 비밀번호·해시는 로그·출력·명령 인자·환경변수 어디에도 남기지 않는다. 로그는 `[User] ... loginId=<id> by=<관리자 loginId 또는 command>`
- 관리자 변경 API(등록·초기화·사용 중지·재사용·잠금 해제)는 요청자를 DB 에서 읽어 사용 가능한 ADMIN 이 아니면 403 `A100`
- 명령 모드 코드는 기본 패키지·클래스 이름을 하드코딩하지 않는다 (`make init` 이 이름을 바꾼다). 샘플에 의존하지 않는다 (`make remove-samples` 후 동작)
- 프론트 색상은 token class 만, API 는 `@/shared/api/client` 의 `api` 만, 테스트는 MSW `ok`/`fail` + `renderWithProviders`
- 커밋은 로컬 `feature/user-admin` 브랜치에 task 별로. push/merge 는 사용자 요청 시

## Review Focus

- 표준입력이 Windows 줄끝(`Admin1234!\r\n`)으로 들어옴 → `\r` 을 떼고 저장해 같은 비밀번호로 로그인된다 → Task 4 `stripsCarriageReturnFromStdin`
- 강제 변경 대상 사용자가 새로고침(refresh)해 새 access token 을 받음 → 새 토큰에도 `pwc` 가 있어 여전히 업무 API 403 `A103` → Task 2 `refreshKeepsPwcClaimUntilChanged`
- 잠금 시간이 이미 지난 사용자(`locked_until` 이 과거) → 목록의 `locked` 는 false (로그인 판정과 같음) → Task 3 `lockedIsFalseAfterLockExpires`
- `NAME` 에 공백·한글이 있는 `make prod-create-admin NAME='운영 관리자'` → 이름이 잘리지 않고 그대로 저장 → Task 5 test-prod-compose `admin name with space is stored intact`
- 강제 변경 화면에서 변경 성공 → 원래 가려던 경로로 가고 다시 `/password` 로 튕기지 않음 → Task 6 `returns to the original path after changing`

---

### Task 1: 비밀번호 규칙 (백엔드·프론트)

**Files:**
- Create: `backend/src/main/java/com/project/template/user/PasswordPolicy.java`
- Create: `backend/src/main/java/com/project/template/user/Password.java` (제약 어노테이션), `backend/src/main/java/com/project/template/user/PasswordValidator.java`
- Create: `frontend/src/shared/lib/password.ts`
- Test: `backend/src/test/java/com/project/template/user/PasswordPolicyTest.java`, `frontend/src/shared/lib/password.test.ts`

**Interfaces:**
- Produces (Java):
  - `PasswordPolicy.RULE_MESSAGE`, `PasswordPolicy.SAME_AS_LOGIN_ID_MESSAGE`, `PasswordPolicy.SAME_AS_CURRENT_MESSAGE` (Global Constraints 문구)
  - `static Optional<String> PasswordPolicy.violation(String password)` (형식만), `static Optional<String> PasswordPolicy.violation(String password, String loginId)` (형식 + 아이디 비교)
  - `@Password` — `String` 필드용, null 은 통과(`@NotBlank` 와 같이 씀), 메시지 `RULE_MESSAGE`
- Produces (TS): `PASSWORD_RULE_MESSAGE`, `PASSWORD_SAME_AS_LOGIN_ID_MESSAGE`, `PASSWORD_SAME_AS_CURRENT_MESSAGE`, `passwordSchema: z.ZodString` (형식 규칙)

- [ ] **Step 1: 실패하는 테스트 작성**

`PasswordPolicyTest` (순수 단위 테스트, `@Password` 는 `Validation.buildDefaultValidatorFactory()` 로 검증):
```java
@ParameterizedTest @ValueSource(strings = {"abcdefghij1", "1234567890!", "abcdefghi!", "Admin1234!"})
void acceptsTwoKinds(String pw) { assertThat(PasswordPolicy.violation(pw)).isEmpty(); }

@ParameterizedTest @ValueSource(strings = {"abcdefghijk", "12345678901", "!!!!!!!!!!!", "Abc123!", "a1         "})
void rejectsShortOrSingleKind(String pw) { assertThat(PasswordPolicy.violation(pw)).contains(PasswordPolicy.RULE_MESSAGE); }

void rejects101Chars()            // "a1".repeat(50) + "b" → RULE_MESSAGE; "a1".repeat(50) (100자) → empty
void rejectsSameAsLoginId()       // violation("admin12345", "admin12345") → SAME_AS_LOGIN_ID_MESSAGE
void annotationUsesSameRule()     // record R(@Password String p): new R("abc") → 1 violation, 메시지 RULE_MESSAGE; new R(null) → 0
```
`password.test.ts`: 같은 표(허용 4개·거부 5개·100/101자)를 `passwordSchema.safeParse` 로 검증하고, 실패 메시지가 `PASSWORD_RULE_MESSAGE` 인지 확인.

- [ ] **Step 2: 실패 확인**

Run: `cd backend && ./gradlew test --tests '*PasswordPolicyTest'` → 컴파일 실패 (`PasswordPolicy` 없음)
Run: `cd frontend && npx vitest run src/shared/lib/password.test.ts` → FAIL (모듈 없음)

- [ ] **Step 3: 구현**

`PasswordPolicy` — 종류 수는 `[A-Za-z]`, `[0-9]`, `[^A-Za-z0-9\s]` 각각 존재 여부로 센다 (공백은 길이에만 포함). `@Password` 는 `@Constraint(validatedBy = PasswordValidator.class)`. `password.ts` 는 같은 세 정규식으로 `z.string().min(10).max(100).refine(...)`, 모든 실패 메시지는 `PASSWORD_RULE_MESSAGE`.

- [ ] **Step 4: 통과 확인**

같은 두 명령 → PASS

- [ ] **Step 5: 커밋**

```bash
git add backend/src/main/java/com/project/template/user/Password*.java backend/src/test/java/com/project/template/user/PasswordPolicyTest.java frontend/src/shared/lib/password*.ts
git commit -m "feat: add shared password policy for backend and frontend"
```

---

### Task 2: 비밀번호 변경 강제(`pwc`)와 본인 비밀번호 변경

**Files:**
- Create: `backend/src/main/resources/db/migration/V4__add_password_change_required_to_users.sql`
- Modify: `backend/src/main/java/com/project/template/user/User.java` (필드·메서드)
- Modify: `backend/src/main/java/com/project/template/security/JwtTokenProvider.java` (`pwc`)
- Create: `backend/src/main/java/com/project/template/security/PasswordChangeRequiredFilter.java`, `PasswordChangeRequiredException.java`
- Modify: `backend/src/main/java/com/project/template/security/SecurityConfig.java` (필터 등록, `PUBLIC_ENDPOINTS` 를 필터와 공유)
- Modify: `backend/src/main/java/com/project/template/common/exception/CommonErrorCode.java` (`A103`, `A104`), `BusinessException.java` (필드 오류), `GlobalExceptionHandler.java`
- Modify: `backend/src/main/java/com/project/template/auth/dto/AuthDtos.java`, `AuthService.java`, `AuthController.java`
- Test: `backend/src/test/java/com/project/template/auth/PasswordChangeIntegrationTest.java`

**Interfaces:**
- Consumes: Task 1 `PasswordPolicy.violation(pw, loginId)`, `PasswordPolicy.SAME_AS_CURRENT_MESSAGE`, `@Password`
- Produces:
  - `User`: `boolean isPasswordChangeRequired()`; `void requirePasswordChange()`; `void resetPasswordByAdmin(String encoded)` (비밀번호, flag=true, 실패·잠금 초기화); `void changeOwnPassword(String encoded)` (비밀번호, flag=false); `void recoverAdmin(String encoded)` (비밀번호, flag=false, enabled=true, 실패·잠금 초기화); `void enable()`
  - `JwtTokenProvider.CLAIM_PASSWORD_CHANGE_REQUIRED = "pwc"`
  - `CommonErrorCode.PASSWORD_CHANGE_REQUIRED` (`A103`), `CommonErrorCode.INVALID_CURRENT_PASSWORD` (`A104`)
  - `BusinessException(ErrorCode code, String field, String reason)` — `getFieldErrors(): List<FieldErrorDetail>` (다른 생성자는 빈 목록). 핸들러는 비어 있지 않으면 `fieldErrors` 로 응답, 메시지는 `code.message()`
  - `AuthDtos.UserInfo(Long id, String loginId, String name, String role, boolean passwordChangeRequired)`
  - `AuthDtos.PasswordChangeRequest(@NotBlank @Size(max = 100) String currentPassword, @NotBlank @Password String newPassword)`
  - `AuthService.changePassword(Long userId, String currentPassword, String newPassword): TokenResult`
  - `POST /api/auth/password` → 200 `ApiResponse<TokenResponse>` + `refresh_token` 쿠키 (로그인과 같은 형태)

- [ ] **Step 1: 실패하는 테스트 작성**

`PasswordChangeIntegrationTest extends ApiIntegrationTestBase`. 준비 헬퍼 `forcedUser()` = `createUser(USER)` 후 `requirePasswordChange()` 저장, `userWithPassword(String raw)` = 비밀번호를 규칙에 맞는 값으로 바꿔 저장 (`DEFAULT_PASSWORD` "Test1234!" 는 9자라 새 규칙의 새 비밀번호로는 못 쓴다).
```java
void pwcTokenIsRejectedOnBusinessApi()     // GET /api/test/items, bearer(forced) → 403, $.error.code "A103"
void pwcTokenIsRejectedOnAdminApi()        // forced ADMIN → POST /api/admin/users/x/unlock → 403 "A103"
void pwcTokenCanReadMe()                   // GET /api/auth/me → 200, $.data.passwordChangeRequired true
void loginResponseCarriesFlag()            // POST login(forced) → $.data.user.passwordChangeRequired true; 일반 사용자는 false
void refreshKeepsPwcClaimUntilChanged()    // forced 로그인 → refresh_token 쿠키로 POST /api/auth/refresh → 새 accessToken 으로 GET /api/test/items → 403 "A103"
void changePasswordClearsFlagAndIssuesWorkingToken()
    // forced 로 POST /api/auth/password {currentPassword: DEFAULT_PASSWORD, newPassword: "NewPass1234!"}
    // → 200, $.data.user.passwordChangeRequired false, Set-Cookie 에 refresh_token
    // → 응답 accessToken 으로 GET /api/test/items 200 → 새 비밀번호로 로그인 200
void changePasswordRevokesOtherRefreshTokens()   // 같은 사용자 로그인 2회(쿠키 a, b) → 변경 → 쿠키 a 로 refresh → 401 "A004"
void wrongCurrentPasswordIs400A104()       // → 400 "A104", $.error.fieldErrors[0].field "currentPassword"; DB failedLoginCount == 0
void newPasswordSameAsCurrentIs400()       // userWithPassword("Current1234!") → new "Current1234!" → 400 "C001", fieldErrors[0].field "newPassword", reason SAME_AS_CURRENT_MESSAGE
void newPasswordRuleViolationIs400()       // new "short1!" → 400 "C001", fieldErrors[0].field "newPassword"
void newPasswordEqualToLoginIdIs400()      // loginId 가 규칙을 만족하는 고유 값("login1" + UUID 8자)인 사용자, new = loginId → 400 "C001", reason SAME_AS_LOGIN_ID_MESSAGE
```

- [ ] **Step 2: 실패 확인**

Run: `cd backend && ./gradlew test --tests '*PasswordChangeIntegrationTest'`
Expected: 컴파일 실패 (`requirePasswordChange` 없음)

- [ ] **Step 3: V4 마이그레이션 + `User` 필드(`@Column(name = "password_change_required", nullable = false)`)·메서드 구현**

- [ ] **Step 4: `pwc` claim, `UserInfo.passwordChangeRequired`, 필터 구현**

`createAccessToken` 은 `user.isPasswordChangeRequired()` 일 때만 `pwc: true`. `PasswordChangeRequiredFilter extends OncePerRequestFilter` 는 생성자로 `AccessDeniedHandler` 를 받고, 현재 인증이 `JwtAuthenticationToken` 이며 `pwc == true` 이고 요청이 허용 목록(Global Constraints)에 없으면 `handler.handle(req, res, new PasswordChangeRequiredException())` 후 체인을 멈춘다. 허용 목록 판별은 `PathPatternRequestMatcher`. SecurityConfig 에서 `addFilterAfter(..., BearerTokenAuthenticationFilter.class)`. `GlobalExceptionHandler` 에 `PasswordChangeRequiredException` 전용 핸들러 → `A103` (기존 `AccessDeniedException` 핸들러보다 구체적이라 우선).

- [ ] **Step 5: `POST /api/auth/password` 구현**

`AuthService.changePassword`(`@Transactional`): 현재 비밀번호 불일치 → `BusinessException(INVALID_CURRENT_PASSWORD, "currentPassword", 메시지)` (실패 횟수 기록 안 함) → `PasswordPolicy.violation(new, loginId)` 이면 `BusinessException(INVALID_INPUT, "newPassword", 사유)` → 현재와 같으면 `SAME_AS_CURRENT_MESSAGE` 로 같은 방식 → `changeOwnPassword` → `refreshTokenRepository.deleteAllByUserId` → `issueTokens`. 로그 `[User] password changed loginId={}`. 컨트롤러는 `SecurityUtils.currentUserId()` 로 사용자, `setRefreshCookie` 재사용.

- [ ] **Step 6: 통과 확인**

Run: `cd backend && ./gradlew test --tests '*PasswordChangeIntegrationTest' --tests '*LoginLockIntegrationTest' --tests '*SecurityIntegrationTest'`
Expected: PASS

- [ ] **Step 7: 커밋**

```bash
git add backend/src
git commit -m "feat: force password change via pwc claim and add self password change API"
```

---

### Task 3: 관리자 사용자 관리 API

**Files:**
- Create: `backend/src/main/java/com/project/template/user/UserErrorCode.java`
- Create: `backend/src/main/java/com/project/template/user/dto/UserAdminDtos.java`
- Create: `backend/src/main/java/com/project/template/user/mapper/UserQueryMapper.java`, `backend/src/main/resources/mapper/user/UserQueryMapper.xml`
- Modify: `backend/src/main/java/com/project/template/user/UserRepository.java`, `UserAdminService.java`, `UserAdminController.java`
- Test: `backend/src/test/java/com/project/template/user/UserAdminIntegrationTest.java` (기존 파일에 추가)

**Interfaces:**
- Consumes: Task 1 `@Password`, `PasswordPolicy`; Task 2 `User.requirePasswordChange/resetPasswordByAdmin/enable`, `BusinessException(code, field, reason)`, `RefreshTokenRepository.deleteAllByUserId` (기존)
- Produces:
  - `UserErrorCode.DUPLICATE_LOGIN_ID` (`U001`), `UserErrorCode.CANNOT_DISABLE_ADMIN` (`U002`)
  - `User.LOGIN_ID_REGEX = "^[A-Za-z0-9._-]{3,50}$"` (Task 4 가 사용)
  - `UserAdminDtos.UserSearchCondition(@Size(max = 100) String keyword, UserRole role, Boolean enabled)`
  - `UserAdminDtos.UserRow(Long id, String loginId, String name, String email, String role, boolean enabled, boolean locked, boolean passwordChangeRequired, LocalDateTime createdAt)`
  - `UserAdminDtos.UserCreateRequest(@NotBlank @Pattern(LOGIN_ID_REGEX) loginId, @NotBlank @Size(max = 50) name, @Email @Size(max = 100) email, @NotNull UserRole role, @NotBlank @Password password)`
  - `UserAdminDtos.PasswordResetRequest(@NotBlank @Password String password)`
  - `UserRepository.findEnabledAdminsForUpdate(): List<User>` (`@Lock(PESSIMISTIC_WRITE)`, role=ADMIN·enabled=true), `boolean existsByLoginId(String)`, `boolean existsByRoleAndEnabledTrue(UserRole)` (Task 4 가 사용)
  - API: `GET /api/admin/users` → `PageResponse<UserRow>`; `POST /api/admin/users` → 201 `Long`; `POST /api/admin/users/{loginId}/reset-password`, `/disable`, `/enable` → 200 (기존 `/unlock` 유지)

- [ ] **Step 1: 실패하는 테스트 작성** (기존 `UserAdminIntegrationTest` 에 추가)
```java
void userCannotListOrCreate()              // USER → GET /api/admin/users 403 "A100", POST 403 "A100"
void listSearchesByKeywordAndRole()        // 고유 접두사 사용자 USER 2·ADMIN 1 → ?keyword=<접두사>&role=USER → totalElements 2,
                                           //   content[0] 에 loginId,name,role,enabled,locked,passwordChangeRequired,createdAt 있고 phone 없음
void lockedIsFalseAfterLockExpires()       // recordLoginFailure(id, 1, now-1분) → locked false; (id, 1, now+10분) 인 다른 사용자 → locked true
void createsUserWithForcedChange()         // POST {loginId, name, role USER, password "Welcome1234!"} → 201, $.data 숫자
                                           //   → 그 비밀번호로 로그인 → $.data.user.passwordChangeRequired true
void duplicateLoginIdIs409U001()           // → 409 "U001", fieldErrors[0].field "loginId"
void weakPasswordIs400WithFieldError()     // password "abc" → 400 "C001", fieldErrors[0].field "password"
void passwordEqualToLoginIdIs400()         // loginId "newuser12345", password "newuser12345" → 400 "C001", reason SAME_AS_LOGIN_ID_MESSAGE
void invalidLoginIdIs400()                 // loginId "a b" → 400 "C001", fieldErrors[0].field "loginId"
void resetPasswordForcesChangeUnlocksAndRevokesRefresh()
    // 대상 로그인(쿠키 보관) + 잠금 → POST /{loginId}/reset-password {password "Reset1234!"} → 200
    // → 옛 쿠키 refresh 401 "A004" → 새 비밀번호 로그인 200 + passwordChangeRequired true
void resetUnknownLoginIdIs404()            // → 404 "C404"
void disableRevokesRefreshAndBlocksLogin() // 대상 로그인 → disable 200 → 옛 쿠키 refresh 401 → 로그인 403 "A101"
void enableRestoresLogin()                 // disable → enable → 로그인 200
void cannotDisableSelfIs409U002()          // 자기 loginId disable → 409 "U002"
void disabledAdminTokenCannotMutate()      // 관리자 A 토큰 발급 → DB 에서 A 사용 중지 → A 토큰으로 POST 등록 → 403 "A100"
void disableWaitsForConcurrentAdminLock()
    // TransactionTemplate 안에서 findEnabledAdminsForUpdate() 후 latch 대기 → 다른 스레드에서 disable 요청
    // → 500ms 안에 끝나지 않음 → latch 해제(커밋) → 요청 200 으로 끝남
```

- [ ] **Step 2: 실패 확인**

Run: `cd backend && ./gradlew test --tests '*UserAdminIntegrationTest'`
Expected: 컴파일 실패 (`findEnabledAdminsForUpdate` 없음)

- [ ] **Step 3: 목록 구현 (MyBatis)**

`UserQueryMapper.search(cond, sortColumn, asc, now, offset, limit)` / `count(cond)`. `locked` 는 SQL `(u.locked_until IS NOT NULL AND u.locked_until > #{now})`, `now` 는 서비스의 `LocalDateTime.now()`. keyword 는 `login_id`·`name` ILIKE 부분 검색. 정렬 허용 `loginId→u.login_id`, `name→u.name`, `createdAt→u.created_at`(기본, DESC), 보조 정렬 `u.id DESC`. 컨트롤러는 `@Valid @ModelAttribute UserSearchCondition`, `@ModelAttribute PageQuery`.

- [ ] **Step 4: 변경 API 구현**

`UserAdminService` 의 변경 메서드는 모두 `@Transactional` 이고 먼저 `requireActiveAdmin()` (현재 userId 로 DB 조회 → enabled ADMIN 아니면 `FORBIDDEN`). 단 `disable` 은 먼저 `findEnabledAdminsForUpdate()` 로 잠그고 그 목록에 요청자가 없으면 `FORBIDDEN`, 대상이 요청자면 `U002`, 대상이 ADMIN 이고 목록에서 대상을 뺀 나머지가 비면 `U002`.
- create: `existsByLoginId` → `BusinessException(DUPLICATE_LOGIN_ID, "loginId", 메시지)`; 아이디와 같은 비밀번호 → `INVALID_INPUT` + `password` 필드; `new User(...)` + `requirePasswordChange()`
- reset: 없으면 `NOT_FOUND`; 아이디 비교 → `password` 필드; `resetPasswordByAdmin` + `deleteAllByUserId`
- disable: `disable()` + `deleteAllByUserId`; enable: `enable()`; unlock: 기존 + `requireActiveAdmin()`
- 로그 `[User] created|password reset|disabled|enabled|unlocked loginId={} by={}`. 등록은 `@ResponseStatus(CREATED)` + `ok(id)`

- [ ] **Step 5: 통과 확인**

Run: `cd backend && ./gradlew test --tests '*UserAdminIntegrationTest' --tests '*ControllerResponseConventionTest'`
Expected: PASS

- [ ] **Step 6: 커밋**

```bash
git add backend/src
git commit -m "feat: add admin user management API (list, create, reset, disable, enable)"
```

---

### Task 4: 명령 모드 `create-admin` / `reset-admin-password`

**Files:**
- Create: `backend/src/main/java/com/project/template/user/command/AdminAccountService.java`, `AdminCommandException.java`, `AdminCommandLauncher.java`
- Modify: `backend/src/main/java/com/project/template/ProjectTemplateApplication.java` (`main` 분기)
- Modify: `backend/src/main/java/com/project/template/config/SchedulingConfig.java` (`@Profile("!command")`)
- Modify: 웹 전용 빈 — 최소 `SecurityConfig#securityFilterChain`, `RestAccessDeniedHandler`, `RestAuthenticationEntryPoint` 에 `@ConditionalOnWebApplication` (Step 6 의 기동 테스트가 더 찾으면 같은 방식으로 추가하고 목록을 ledger 에 Ruling 으로)
- Test: `backend/src/test/java/com/project/template/user/command/AdminAccountServiceIntegrationTest.java`, `AdminCommandLauncherTest.java`, `backend/src/test/java/com/project/template/AdminCommandIntegrationTest.java` (`IntegrationTestBase.POSTGRES` 가 package-private 이라 이 패키지)

**Interfaces:**
- Consumes: Task 1 `PasswordPolicy.violation(pw, loginId)`; Task 2 `User.recoverAdmin`; Task 3 `User.LOGIN_ID_REGEX`, `UserRepository.existsByLoginId`, `existsByRoleAndEnabledTrue`
- Produces:
  - `AdminAccountService.createFirstAdmin(String loginId, String name, String rawPassword): void` / `resetAdminPassword(String loginId, String rawPassword): void` — 거부는 `AdminCommandException(Global Constraints 문구)`
  - `AdminCommandLauncher.isCommand(String[] args): boolean`
  - `AdminCommandLauncher.run(Class<?> source, String[] args, InputStream in, PrintStream out, PrintStream err): int`
  - `AdminCommandLauncher.readPassword(InputStream in): Optional<String>` (첫 줄, 끝 `\r` 제거, 빈 줄이면 empty)

- [ ] **Step 1: 실패하는 테스트 작성**

`AdminAccountServiceIntegrationTest extends IntegrationTestBase` — `@BeforeEach` 에서 `jdbcTemplate.update("UPDATE users SET enabled = false WHERE role = 'ADMIN'")` (다른 테스트가 만든 관리자가 공유 DB 에 남아 있으므로. 다른 테스트는 매번 자기 관리자를 새로 만든다)
```java
void createsFirstAdminWithoutForcedChange()   // → role ADMIN, enabled, passwordChangeRequired false, passwordEncoder.matches
void refusesWhenEnabledAdminExists()          // 첫 생성 후 두 번째 → AdminCommandException 메시지 "이미 사용 가능한 관리자가 있습니다..."; 두 번째 아이디 없음
void refusesDuplicateLoginId()                // 같은 아이디의 USER 가 있음 → "이미 사용 중인 아이디입니다: <id>"
void resetRecoversLockedDisabledForcedAdmin() // 관리자를 잠금·사용 중지·pwc + refresh token 저장 → reset → enabled, !isLocked, flag false,
                                              //   새 비밀번호 matches, failedLoginCount 0, 그 사용자 refresh token 0건
void resetRefusesUserAccount()                // → "관리자(ADMIN) 계정이 아닙니다: <id>", 비밀번호 그대로
void resetRefusesUnknownLoginId()             // → "없는 아이디입니다: <id>"
```
`AdminCommandLauncherTest` (Spring 없음, `source` 로 `Object.class` 를 넘겨 기동 전에 끝나는지 확인):
```java
void isCommandRecognizesBothCommands()     // {"create-admin"} true, {"reset-admin-password","--login-id=a"} true, {} false, {"--spring.profiles.active=x"} false
void stripsCarriageReturnFromStdin()       // readPassword("Admin1234!\r\nnext\n") → "Admin1234!"
void emptyStdinIsRefusedBeforeBoot()       // in "" 와 "\n" → 1, err 에 "표준입력 첫 줄에서 비밀번호를 읽지 못했습니다."
void ruleViolationIsRefusedBeforeBoot()    // {"create-admin","--login-id=admin","--name=x"}, in "short\n" → 1, err 에 RULE_MESSAGE; err·out 어디에도 "short" 없음
void missingOptionsPrintUsage()            // {"create-admin","--login-id=admin"} (name 없음) → 1, err 에 "사용법:"
void invalidLoginIdIsRefused()             // --login-id="a b" → 1, err 에 "아이디는 영문"
```
`AdminCommandIntegrationTest extends IntegrationTestBase`, `@ExtendWith(OutputCaptureExtension.class)`, 같은 `@BeforeEach` 관리자 사용 중지. 인자에 `--spring.profiles.active=test`, `--spring.datasource.url/username/password=<POSTGRES 값>` 를 붙여 `AdminCommandLauncher.run(ProjectTemplateApplication.class, ...)` 호출:
```java
void createAdminCommandCreatesAdminAndHidesPassword(CapturedOutput output)
    // stdin "Boot1234!x\n" → 0, out 에 "✔ 관리자 생성 완료: <id>", DB 에 ADMIN; output.getAll() 에 "Boot1234!x" 와 "{bcrypt}" 없음
void secondCreateAdminIsRefused()           // 생성 후 다른 아이디로 다시 → 1
void resetAdminPasswordCommandSetsPassword() // reset → 0, passwordEncoder.matches(새 비밀번호)
```

- [ ] **Step 2: 실패 확인**

Run: `cd backend && ./gradlew test --tests '*AdminAccountServiceIntegrationTest' --tests '*AdminCommandLauncherTest' --tests '*AdminCommandIntegrationTest'`
Expected: 컴파일 실패 (`AdminAccountService` 없음)

- [ ] **Step 3: `AdminAccountService` 구현**

`@Service @Transactional`. create: `existsByRoleAndEnabledTrue(ADMIN)` → 거부, `existsByLoginId` → 거부, `new User(loginId, encode(pw), name, null, null, ADMIN)` (flag false). reset: 없음/ADMIN 아님 → 거부, `recoverAdmin(encode(pw))` + `refreshTokenRepository.deleteAllByUserId`. 로그 `[User] admin created|admin password reset loginId={} by=command`.

- [ ] **Step 4: `AdminCommandLauncher` 구현**

순서: `DefaultApplicationArguments` 로 명령·`login-id`·`name` 파싱 (빠지면 사용법) → 아이디 형식 → `readPassword` → `PasswordPolicy.violation(pw, loginId)` → 여기까지 실패면 Spring 을 띄우지 않고 1. 통과하면 `new SpringApplicationBuilder(source).web(WebApplicationType.NONE).profiles("command").properties("spring.main.banner-mode=off", "logging.level.root=WARN", "logging.level." + source.getPackageName() + "=INFO").run(args)` 를 try-with-resources 로 열고 `AdminAccountService` 호출 → 성공 문구 0 / `AdminCommandException` 은 err 에 메시지 1. `main` 은 시간대 설정 뒤 `if (AdminCommandLauncher.isCommand(args)) System.exit(AdminCommandLauncher.run(ProjectTemplateApplication.class, args, System.in, System.out, System.err));`.

- [ ] **Step 5: 명령 프로필에서 웹 전용 빈 끄기**

`SchedulingConfig` 에 `@Profile("!command")`, 웹 전용 빈에 `@ConditionalOnWebApplication`. 웹 컨텍스트의 동작은 바뀌지 않는다.

- [ ] **Step 6: 통과 확인**

Run: Step 2 명령 → PASS. 이어서 `cd backend && ./gradlew test` (전체, Docker 필요) → PASS

- [ ] **Step 7: 커밋**

```bash
git add backend/src
git commit -m "feat: add create-admin and reset-admin-password command modes"
```

---

### Task 5: make 명령 · 배포 검증 · 문서

**Files:**
- Create: `scripts/read-password.sh`
- Modify: `Makefile` (`prod-create-admin`, `prod-reset-admin-password`, `.PHONY`)
- Modify: `scripts/test-prod-compose.sh` (psql 단계 교체)
- Modify: `docs/DEPLOY.md` ("최초 관리자 계정"), `docs/CONVENTIONS.md` (보안 절), `README.md` (공통 기능 목록), `docs/FDE-CHECKLIST.md` (배포 단계)

**Interfaces:**
- Consumes: Task 4 명령 인자·출력 문구·종료 코드
- Produces:
  - `scripts/read-password.sh` — 터미널(`[ -t 0 ]`)이면 stderr 에 `비밀번호: ` / `비밀번호 확인: ` 을 띄우고 `read -rs` 로 두 번 받아 다르면 stderr `비밀번호가 일치하지 않습니다.` + 종료 1, 비면 종료 1. 아니면 표준입력 첫 줄. 결과를 stdout 에 한 줄로 출력
  - `make prod-create-admin LOGIN_ID= NAME=` / `make prod-reset-admin-password LOGIN_ID=` — `prod-env-check` 선행, 빠진 변수면 사용법 + 종료 2, stderr 안내 `※ 내장 DB(COMPOSE_PROFILES=db)를 쓰면 make prod-up 으로 먼저 기동해 두어야 합니다.`, 레시피 형태:
    ```make
    @pw="$$(scripts/read-password.sh)" || exit 1; \
    printf '%s\n' "$$pw" | $(PROD_COMPOSE) run --rm -T --no-deps backend create-admin --login-id="$(LOGIN_ID)" --name="$(NAME)"
    ```
    (비밀번호는 셸 변수 → 내장 `printf` → 컨테이너 표준입력. 인자·환경변수에 넣지 않는다)

- [ ] **Step 1: 실패하는 검증 작성 (`scripts/test-prod-compose.sh`)**

기존 psql INSERT 단계(HASH 변수 포함)를 지우고 아래로 바꾼다:
```bash
run_make prod-create-admin "$ENV_FILE" LOGIN_ID=admin "NAME=운영 관리자" <<<'Admin1234!'
# pass: STATUS 0, OUT 에 "✔ 관리자 생성 완료: admin", OUT 에 "Admin1234!" 없음 → "prod-create-admin creates the first admin"
# pass: 로그인 200 → "first admin can log in"
# pass: psql 로 SELECT name FROM users WHERE login_id='admin' → "운영 관리자" → "admin name with space is stored intact"
run_make prod-create-admin "$ENV_FILE" LOGIN_ID=admin2 NAME=x <<<'Admin1234!'
# pass: STATUS ≠ 0, OUT 에 "이미 사용 가능한 관리자가 있습니다" → "second prod-create-admin is refused"
run_make prod-reset-admin-password "$ENV_FILE" LOGIN_ID=admin <<<'Reset5678!'
# pass: STATUS 0 이고 새 비밀번호 로그인 200, 옛 비밀번호 401 → "prod-reset-admin-password sets a new password"
```
터미널이 아닌 입력 경로 (Docker 불필요, 스크립트 앞부분에 둔다): `printf 'Secret12345\nnext\n' | scripts/read-password.sh` → 출력 `Secret12345` → `"read-password takes the first stdin line"`. (`\r` 제거는 백엔드 몫 — Task 4)

- [ ] **Step 2: 실패 확인**

Run: `./scripts/test-prod-compose.sh`
Expected: `prod-create-admin creates the first admin` FAIL (`No rule to make target`)

- [ ] **Step 3: `read-password.sh` (bash 3.2 호환, 실행 권한) 와 Makefile 타깃 구현**

- [ ] **Step 4: 통과 확인**

Run: `./scripts/test-prod-compose.sh`
Expected: 모든 항목 PASS

- [ ] **Step 5: 문서**

- DEPLOY.md "최초 관리자 계정": psql·htpasswd 절차를 지우고 `make prod-up` → `make prod-create-admin LOGIN_ID=admin NAME=관리자` (화면에 보이지 않게 두 번 입력), 분실 시 `make prod-reset-admin-password LOGIN_ID=admin`, 외부 DB 도 같은 명령, K8s 예시 `kubectl run create-admin --rm -i --restart=Never --image=<backend 이미지> --env-from=secret/<시크릿> -- create-admin --login-id=admin --name=관리자` (첫 줄로 비밀번호 입력), 이후 사용자는 화면 '사용자 관리'에서 등록·첫 로그인 때 변경, 사용 중지·초기화해도 이미 발급된 access token 은 만료(기본 30분)까지 유효
- CONVENTIONS 보안 절: 비밀번호 규칙은 `@Password`/`PasswordPolicy`·`shared/lib/password.ts` 두 곳을 같이 바꾼다, `pwc` 강제와 허용 API, 관리자 변경 API 의 요청자 DB 확인
- README 공통 기능 목록: 사용자 관리·최초 관리자 명령 한 줄씩. FDE-CHECKLIST 배포 단계: "`make prod-create-admin` 으로 최초 관리자 생성" 항목

- [ ] **Step 6: 커밋**

```bash
git add scripts/read-password.sh scripts/test-prod-compose.sh Makefile docs/DEPLOY.md docs/CONVENTIONS.md docs/FDE-CHECKLIST.md README.md
git commit -m "feat: add make prod-create-admin / prod-reset-admin-password and update deploy docs"
```

---

### Task 6: 프론트 — 강제 변경 흐름과 비밀번호 변경 화면

**Files:**
- Modify: `frontend/src/features/auth/authStore.ts`, `api.ts`, `ProtectedRoute.tsx`
- Create: `frontend/src/features/auth/PasswordChangePage.tsx`
- Modify: `frontend/src/shared/api/client.ts` (`A103`)
- Modify: `frontend/src/app/router.tsx` (`/password`), `frontend/src/layouts/AppLayout.tsx` (헤더 '비밀번호 변경' 링크)
- Modify: `frontend/src/test/render.tsx` (`testUser`·`testAdmin` 에 `passwordChangeRequired: false`)
- Test: `frontend/src/features/auth/PasswordChangePage.test.tsx`, `ProtectedRoute.test.tsx`, `frontend/src/shared/api/client.test.ts`

**Interfaces:**
- Consumes: Task 1 `passwordSchema`, 문구 상수; Task 2 `POST /api/auth/password` (`TokenResponse`), `A103`, `A104`(+`fieldErrors.currentPassword`)
- Produces:
  - `AuthUser.passwordChangeRequired: boolean`
  - `authStore.requirePasswordChange(): void` (로그인 상태면 `user.passwordChangeRequired = true`)
  - `features/auth/api.ts` `changePassword(currentPassword: string, newPassword: string): Promise<AuthUser>` (성공 시 `setSession`)
  - 라우트 `/password` (ProtectedRoute 안, AppLayout 안)

- [ ] **Step 1: 실패하는 테스트 작성**
```ts
// ProtectedRoute.test.tsx
it('sends users who must change their password to /password, remembering the path')  // user.passwordChangeRequired true, route '/notices' → '/password' 렌더, state.from '/notices'
it('lets users who must change their password stay on /password')
// client.test.ts
it('marks the session as needing a password change on A103')  // MSW GET /api/x → fail(403,'A103',...) → 요청 reject 후 store user.passwordChangeRequired true
// PasswordChangePage.test.tsx
it('validates the new password with the shared rule')       // 새 비밀번호 "short" → PASSWORD_RULE_MESSAGE 표시, 요청 없음
it('rejects a confirmation that does not match')            // '비밀번호가 일치하지 않습니다.'
it('rejects a new password equal to the login id or current password')
it('shows a wrong current password next to the field')      // MSW fail(400,'A104',msg,[{field:'currentPassword',...}]) → 현재 비밀번호 칸 아래 msg
it('returns to the original path after changing')           // route state.from '/notices' → 성공 응답 ok({accessToken,expiresIn,user:{...passwordChangeRequired:false}})
                                                            // → store 갱신, '/notices' 로 이동 ('/password' 로 다시 가지 않음)
```

- [ ] **Step 2: 실패 확인**

Run: `cd frontend && npx vitest run src/features/auth src/shared/api/client.test.ts`
Expected: FAIL (`PasswordChangePage` 없음, 리다이렉트 없음)

- [ ] **Step 3: 구현**

store/`AuthUser` 필드 → client 응답 인터셉터에서 `status === 403 && code === 'A103'` 이면 `requirePasswordChange()` 후 평소처럼 reject → `ProtectedRoute` 는 authenticated 이고 `user.passwordChangeRequired` 이며 경로가 `/password` 가 아니면 `<Navigate to="/password" replace state={{ from }} />` → 페이지는 react-hook-form + zod (`currentPassword` 필수, `newPassword` = `passwordSchema`, `confirm` 일치, superRefine 으로 아이디·현재와 같음 → 문구 상수), `ApiError.fieldErrors` 를 `setError` 로 매핑, 성공 시 `navigate(state?.from ?? '/', { replace: true })`. 강제 상태면 상단에 "처음 로그인했거나 관리자가 초기화한 비밀번호입니다. 새 비밀번호로 바꿔 주세요." 안내. 헤더 링크는 `/password`.

- [ ] **Step 4: 통과 확인**

Run: `cd frontend && npm run typecheck && npx vitest run src/features/auth src/shared/api`
Expected: PASS

- [ ] **Step 5: 커밋**

```bash
git add frontend/src
git commit -m "feat(frontend): force password change and add password change page"
```

---

### Task 7: 프론트 — 사용자 관리 화면

**Files:**
- Create: `frontend/src/features/user-admin/types.ts`, `api.ts`, `UserAdminPage.tsx`, `UserCreateDialog.tsx`, `ResetPasswordDialog.tsx`
- Modify: `frontend/src/layouts/menu.ts` (`roles?: string[]`), `frontend/src/layouts/AppLayout.tsx` (메뉴 필터 + '사용자 관리'), `frontend/src/app/router.tsx` (주석 예시를 실제 `/admin/users` 라우트로)
- Test: `frontend/src/features/user-admin/api.test.tsx`, `UserCreateDialog.test.tsx`, `ResetPasswordDialog.test.tsx`, `frontend/src/layouts/AppLayout.test.tsx`

**Interfaces:**
- Consumes: Task 3 API·`UserRow` 필드·`U001`(`fieldErrors.loginId`)·`U002`; Task 1 `passwordSchema`; Task 6 `AuthUser`
- Produces:
  - `types.ts`: `UserRow` (Task 3 필드, `createdAt: string`), `UserSearch { keyword?: string; role?: 'USER' | 'ADMIN'; enabled?: boolean }`, `UserCreateForm { loginId; name; email?; role; password }`, `ROLE_LABEL`
  - `api.ts`: `userAdminKeys = { all: ['admin-users'] as const, list: (search, page) => [...all, 'list', search, page] as const }`; `useUserList(search, page)`, `useCreateUser()`, `useResetUserPassword()` (`{ loginId, password }`), `useDisableUser()`, `useEnableUser()`, `useUnlockUser()` (`loginId`) — 모든 mutation 성공 시 `userAdminKeys.all` invalidate
  - `MenuItem.roles?: string[]` — 없으면 모두에게 표시

- [ ] **Step 1: 실패하는 테스트 작성**
```ts
// api.test.tsx
it('lists users with search params and skips empty ones')    // keyword '' 는 쿼리에 없음, role=ADMIN 은 있음
it('invalidates the list after create, reset, disable, enable and unlock')
// UserCreateDialog.test.tsx
it('validates login id format and the shared password rule')  // "a b" → 아이디 문구, "short" → PASSWORD_RULE_MESSAGE, 요청 없음
it('shows a duplicate login id next to the field')            // fail(409,'U001',msg,[{field:'loginId',...}]) → 아이디 칸 아래 msg
it('posts the form and closes on success')                    // 요청 바디 {loginId,name,role,password}, 빈 email 은 보내지 않음
// ResetPasswordDialog.test.tsx
it('rejects a password equal to the target login id')
it('posts the new password and closes on success')
// AppLayout.test.tsx
it('shows the user admin menu only to admins')                // testAdmin → '사용자 관리' 링크 있음, testUser → 없음
```

- [ ] **Step 2: 실패 확인**

Run: `cd frontend && npx vitest run src/features/user-admin src/layouts`
Expected: FAIL (모듈 없음)

- [ ] **Step 3: 구현**

`NoticeListPage`·`NoticeFormDialog` 와 같은 구조: 검색(아이디·이름 keyword, 역할, 사용 여부) + `DataTable` 서버 페이징, 열은 아이디·이름·이메일·역할·상태(사용 중지/잠김/변경 필요 Badge)·등록일·작업. 작업 버튼: 비밀번호 초기화(Dialog), 사용 중지/재사용·잠금 해제(`AlertDialog` 확인). 자기 행의 사용 중지 버튼은 비활성(백엔드가 강제, UX 용). 라우트 `{ element: <ProtectedRoute requireAdmin />, children: [{ path: 'admin/users', element: page(<UserAdminPage />) }] }`, 메뉴 `{ to: '/admin/users', label: '사용자 관리', icon: Users, roles: ['ADMIN'] }`.

- [ ] **Step 4: 통과 확인**

Run: `cd frontend && npm run typecheck && npm run lint && npm test && npm run build`
Expected: 모두 PASS

- [ ] **Step 5: 전체 검증**

Run: `cd backend && ./gradlew build` → PASS; `./scripts/test-remove-samples.sh` → PASS (샘플 제거 후에도 빌드); `./scripts/test-init-project.sh` → PASS
Expected: 모두 PASS

- [ ] **Step 6: 커밋**

```bash
git add frontend/src
git commit -m "feat(frontend): add user admin page with create, reset and disable"
```
