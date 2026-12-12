# 아키텍처

## 배포 구성

```
[Browser] ──HTTPS──▶ [frontend: nginx]
                        ├─ /            → SPA 정적 파일 (env.js 런타임 주입)
                        └─ /api/**      → [backend: Spring Boot :8080] ──▶ [PostgreSQL]
                                                    ├─ 파일: FileStorage (PV/NAS/Blob)
                                                    └─ 로그: stdout JSON → 수집기
```

- FE/BE 가 **same-origin** (nginx 프록시) → CORS 불필요, refresh cookie(SameSite=Strict) 정상 동작
- 출처가 분리돼야 하면 `.env.prod` 에 브라우저용 `API_BASE_URL` 과 프런트 출처를 허용하는 `CORS_ALLOWED_ORIGINS` 를 설정한다. 갱신 쿠키를 쓰려면 두 출처를 같은 사이트에 둔다. [배포 가이드](DEPLOY.md)
- K8s: backend `livenessProbe: /actuator/health/liveness`, `readinessProbe: /actuator/health/readiness`
- 배포 설정(환경변수, 쿠키 Secure, Swagger, 포트, VM 용 `docker-compose.prod.yml`): [DEPLOY.md](DEPLOY.md)

## 요청 처리 흐름 (Backend)

```
TraceIdFilter          X-Trace-Id 수신/생성 → MDC.traceId, 응답 헤더
RequestLoggingFilter   [REQ] METHOD URI | status | ms  (+ body, local)
Spring Security        BearerTokenAuthenticationFilter (JWT 검증)
                       (공개 API 는 Bearer 헤더를 읽지 않는다 - 만료 토큰이 붙어 와도 401 아님)
  UserMdcFilter        MDC.userId
  PasswordChangeRequiredFilter  pwc 토큰은 /api/auth/me · /api/auth/password 외 403 A103
  실패 → RestAuthenticationEntryPoint / RestAccessDeniedHandler → HandlerExceptionResolver
AuditLogInterceptor    @AuditLog 붙은 핸들러: 사유 확인(requireReason) → 응답 후 audit_log 기록
Controller             @Valid 검증 → Service
Service                @Transactional (JpaTransactionManager) ─┬─ JPA Repository
                                                              └─ MyBatis Mapper (같은 커넥션)
GlobalExceptionHandler 모든 예외 → ApiResponse.fail(code, message, fieldErrors) + traceId
```

## 인증 흐름

```
[로그인]   POST /api/auth/login
           ← body: accessToken(30m), user
           ← Set-Cookie: refresh_token (HttpOnly, SameSite=Strict, Path=/api/auth, 14d)
             DB: refresh_token.token_hash = sha256(refresh)

[API 호출] Authorization: Bearer {accessToken}

[만료]     401 → axios interceptor 가 POST /api/auth/refresh (cookie 자동 전송)
           → 새 refresh 발급(rotation) → 원요청 재시도
             기존 refresh 는 JWT_REFRESH_REUSE_GRACE(10s) 뒤 만료 - 그 사이 다른 탭의 동시 refresh 는 허용,
             이후 재사용은 401
           (동시 401 이 여러 개여도 refresh 요청은 1번 - single-flight. SSE streamSse 도 시작 전 401 이면 같은 refresh 후 1회 재시도)

[pwc]      관리자가 등록·초기화한 계정 → 403 A103 → 프론트가 /password 로 이동 (axios · SSE 공통)

[새로고침] 메모리의 accessToken 소실 → 앱 시작 시 /api/auth/refresh 로 복구

[로그아웃] POST /api/auth/logout → DB refresh 삭제 + cookie 만료 → 프론트 쿼리 캐시 비움 (로그인 사용자가 바뀌면 항상)
```

## SSO 연동 (OIDC · SAML)

자체 토큰은 아래 클레임으로 내부 사용자를 가리킨다. 외부 IdP 토큰에는 이 값이 없으므로 **디코더만 바꾸면 동작하지 않는다**.

| 클레임 | 값 | 쓰는 곳 |
|---|---|---|
| `sub` | 로그인 ID (`users.login_id`) | `created_by`(JPA Auditing) · `SecurityUtils.isOwnerOrAdmin`(작성자 확인, 첨부 다운로드) · 로그 MDC `userId` · 감사 로그 행위자 |
| `uid` | 내부 사용자 ID (`users.id`) | `GET /api/auth/me` · 비밀번호 변경 · `ActiveAdminGuard`(관리자 재확인) · 사용자 관리 |
| `roles` | `["ADMIN"]` 등 | `ROLE_xxx` 권한 (`/api/admin/**`, `@PreAuthorize`) |
| `pwc` | 비밀번호 변경 필요 | `PasswordChangeRequiredFilter` (SSO 면 쓰지 않음) |

**외부 계정 ↔ 내부 사용자 연결** — 두 방식 모두 먼저 정한다
- 연결 키는 IdP 에서 **바뀌지 않는 값**: Entra ID `oid`, Keycloak `sub`, 사번 클레임. 이메일·표시 이름은 바뀔 수 있어 쓰지 않는다
- 저장 위치: 연결 키를 `login_id` 로 그대로 쓰면 스키마 변경이 없다. 기존 로그인 ID 를 유지해야 하면 새 V 파일로 `users.external_id`(UNIQUE) 를 추가한다
- 등록 방식: 기본은 **관리자가 미리 등록한 사용자만 허용**(없는 계정 401 + 감사 기록). 첫 로그인 자동 생성(JIT)은 기본 역할 `USER` 로만, 고객사 승인 후에
- 역할: 고객사가 IdP 그룹/역할로 관리하면 로그인할 때마다 IdP 값으로 `users.role` 을 맞추고, 앱에서 관리하면 사용자 관리 화면 값을 쓴다 (한쪽만 기준으로)

**방식 A (권장): IdP 로그인 → 자체 토큰 발급**
1. 프론트가 OIDC Authorization Code + PKCE 로 IdP 로그인 → ID 토큰(또는 access token) 획득
2. 새 공개 API (예: `POST /api/auth/oidc`) 가 IdP 토큰을 그 issuer 의 `JwtDecoder`(`NimbusJwtDecoder.withIssuerLocation`, `aud` = 이 앱의 client id 검증 추가)로 검증
3. 연결 키로 내부 사용자를 찾아 사용 중지·잠금을 확인한 뒤 기존 `issueTokens(user)` 로 자체 access token + refresh cookie 발급 (감사 기록 `LOGIN`)
4. 그 뒤로는 지금 구조 그대로: `sub`·`uid`·`roles`, refresh 회전, 로그아웃, 사용 중지 시 refresh 폐기, 감사 로그
- `PUBLIC_ENDPOINTS` 에 새 API 추가, 로그인 화면은 IdP 로 보내는 버튼으로 교체. `/login`·`/password`·로그인 잠금은 쓰지 않으면 제거
- SAML 도 같은 방식: `spring-boot-starter-security-saml2` 로그인 성공 처리에서 3번부터 동일

**방식 B: IdP access token 을 API 에서 직접 검증** (게이트웨이가 토큰을 붙여 주는 등 자체 토큰을 둘 수 없을 때)
- `SecurityConfig.jwtDecoder` → `NimbusJwtDecoder.withIssuerLocation(issuer)` + `aud` 검증, 자체 로그인·refresh API 와 `JwtEncoder` 제거
- `jwtAuthenticationConverter` 를 바꿔, 요청마다 연결 키로 내부 사용자를 찾아(캐시 권장) `sub` = 로그인 ID, `uid` = 내부 ID, `roles` 를 담은 인증 객체를 만든다. 없거나 사용 중지면 401
  - 그대로 두면 `sub` 가 IdP 값이 되어 `created_by`·작성자 확인이 IdP ID 기준이 되고, `uid` 가 없어 `/api/auth/me` 등이 401 이 된다
- IdP 마다 역할 클레임이 다르다: Keycloak `realm_access.roles`, Entra ID `roles`, Okta `groups`
- 사용 중지해도 이미 발급된 IdP 토큰은 만료까지 유효하다 (위 사용자 확인이 그 차단 지점). 로그아웃은 IdP 세션 종료(end_session) 로

**연동 후 확인**
- `GET /api/auth/me` 가 내부 사용자 정보를 돌려준다
- 업무 데이터 등록 후 `created_by` 가 내부 로그인 ID 이고, 작성자 본인은 수정 가능·다른 사용자는 403 (권한 테스트는 `ApiIntegrationTestBase` 로)
- 관리자 메뉴·`/api/admin/**` 가 IdP 역할대로 열리고 막힌다, 등록되지 않은 IdP 계정은 401
- 사용 중지한 사용자의 다음 요청(방식 A 는 refresh)이 거부된다, 감사 로그 행위자가 내부 로그인 ID 로 남는다

## 배치 흐름

```
@Scheduled(cron, zone=Asia/Seoul) + @SchedulerLock      ← 여러 Pod 중 1곳만 실행 (shedlock 테이블)
   └─ MdcUtils.runWithNewTraceId("batch")
        └─ BatchJobRunner.run(job, params)                ← JobOperator.start
             └─ Step: chunk(100)
                  Reader(JdbcCursor) → Processor(virtual thread 병렬) → Writer(JDBC batch)
관리자 API: POST /api/admin/batch/{name}[/async]     ← ManualBatchJob 빈으로 등록한 Job 만 (없는 이름 404)
이력: BATCH_JOB_EXECUTION / BATCH_STEP_EXECUTION 테이블
```

## 프론트엔드 구조

```
src/
├── app/            App(Provider), router(lazy), queryClient(전역 에러 정책)
├── shared/
│   ├── api/        client(axios + interceptors), stream(SSE), query(useInvalidatingMutation),
│   │               types(ApiResponse/ApiError), schema.d.ts(생성)
│   ├── auth/       authStore (access token · 사용자, zustand)
│   ├── ui/         shadcn 방식 원자 컴포넌트 (코드 소유)
│   ├── components/ DataTable, VirtualTable, ErrorBoundary, FormField, FilterSelect, SearchActions, PageHeader,
│   │               AccessReasonDialog
│   ├── hooks/      useListSearch, useSseStream, useDebounce
│   ├── lib/        utils(cn, cleanParams), date(dayjs, rangeParams), download, form(applyFieldErrors), password
│   └── config/     env (window.__ENV__ 런타임 값)
├── features/       auth, home, user-admin, batch-admin, audit-log, 업무 도메인 ...
└── layouts/        AppLayout(사이드바 + 헤더)
```

그리드 교체 전략: 화면은 `DataTable` props 계약(`columns` · `data` · `totalElements` · `pageIndex`/`pageSize` · `onPageChange` · `sorting`/`onSortingChange`)에만 의존한다.
고객사가 AG Grid·상용 그리드(RealGrid, IBSheet 등)를 지정하면 `DataTable` 내부 구현만 바꾼다.
