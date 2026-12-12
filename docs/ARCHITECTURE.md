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
- 도메인이 분리돼야 하면 `CORS_ALLOWED_ORIGINS` + 프론트 `API_BASE_URL` 설정 (cookie SameSite 정책 재검토 필요)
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

고객사 SSO 연동 시
- **OIDC** (Keycloak, Entra ID, Okta): `SecurityConfig.jwtDecoder` → `NimbusJwtDecoder.withIssuerLocation(issuer)`, 로그인 API 제거, 프론트는 OIDC 라이브러리로 교체. `roles` claim 이름만 맞추면 나머지(권한, SecurityUtils, MDC)는 그대로
- **SAML**: `spring-boot-starter-security-saml2` 추가 후 로그인 성공 시 자체 JWT 발급 (현재 구조 재사용)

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
