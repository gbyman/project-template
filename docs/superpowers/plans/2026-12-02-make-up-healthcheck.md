# make up 헬스체크 + 전체 스택 스모크 테스트 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `make up` 이 백엔드 준비(readiness)와 프론트 응답까지 기다린 뒤 끝나고, `make smoke` 와 CI 가 nginx 를 거친 로그인·공지 조회까지 확인한다.

**Architecture:** 백엔드 이미지에 bash `/dev/tcp` 로 `/actuator/health/readiness` 상태줄만 확인하는 `healthcheck.sh` 를 넣어 Docker `HEALTHCHECK` 로 쓴다. nginx 는 `/healthz` 를 직접 응답하고 busybox wget 으로 점검한다. Compose 는 프론트가 백엔드 healthy 를 기다리고, `make up` 은 `--wait` 로 전체가 healthy 될 때까지 기다린다. `scripts/smoke-test.sh`(curl + grep) 가 화면·로그인·공지 목록을 확인하고, CI job 이 `make init` → `make up` → `make smoke` 를 실행한다.

**Tech Stack:** bash, Docker / Docker Compose v2 (`--wait`, `--wait-timeout`), nginx, JUnit 5 (스크립트 테스트), GitHub Actions

**Spec:** `docs/superpowers/specs/2026-12-02-make-up-healthcheck-design.md`

## Global Constraints

- 이미지에 도구를 설치하지 않는다 (apt/apk 금지, 폐쇄망 빌드 유지). 백엔드 런타임 이미지에는 bash 만 있다는 전제
- Dockerfile 에 Docker 25+ 전용 옵션(`--start-interval`) 금지
- 백엔드 HEALTHCHECK: `--interval=5s --timeout=3s --start-period=240s --retries=3` (최종 리뷰에서 60s → 240s), `make up` 대기 한도 `--wait-timeout 300`
- 백엔드 점검 경로 기본값 `/actuator/health/readiness`, 포트 `${SERVER_PORT:-8080}`, 상태줄 `HTTP/1.x 200` 만 성공
- 스모크 기본 계정 `admin / Admin1234!` (local 시드), 로그인은 1회만 (nginx 로그인 제한 분당 10회)
- 초기화된 고객 프로젝트에서 CI 가 실패하면 안 된다: `make init` 은 `backend/src/main/java/com/project/template/ProjectTemplateApplication.java` 가 있을 때만
- 사용자 메시지·주석은 한국어 (기존 스크립트와 같은 톤)
- 커밋은 로컬 feature 브랜치에 task 별로. push/merge 는 사용자 요청 시

## Review Focus

- 백엔드가 아예 뜨지 못하는 경우(예: `SPRING_PROFILES_ACTIVE=prod` + 키 없음) → `make up` 이 5분을 다 기다리지 않고 0 이 아닌 종료 + 로그 보는 법 안내 → Task 2 의 실패 경로 확인 단계
- 백엔드가 연결은 받지만 응답하지 않는 경우 → 점검이 걸려 있지 않고 시간 제한 안에 실패 → Task 1 테스트 `noResponse_exitsNonZeroWithinTimeout`
- `.env` 에서 `FRONTEND_PORT` 를 바꾼 경우 → `make smoke` 가 3000 을 고집하지 않고 `docker compose port` 로 실제 포트를 찾는다 → Task 2 스모크 구현 + 확인 단계
- 백엔드는 떠 있지만 nginx → 백엔드 경로가 끊긴 경우 → 스모크가 로그인 단계에서 실패 → Task 2 "백엔드 정지 후 smoke 실패" 단계
- 초기화된 고객 프로젝트의 CI → `make init` 건너뛰고 기동·스모크만 → Task 3 job 조건 + 로컬 시뮬레이션

---

### Task 1: 백엔드 헬스체크 스크립트

**Files:**
- Create: `backend/healthcheck.sh` (실행 권한)
- Create: `backend/src/test/java/com/project/template/HealthcheckScriptTest.java`
- Modify: `backend/Dockerfile` (스크립트 복사, `HEALTHCHECK`, "헬스체크는 K8s probe 로" 주석 갱신)

**Interfaces:**
- Produces: `healthcheck.sh [path]` — 이미지 내 `/usr/local/bin/healthcheck.sh`. 환경변수 `SERVER_PORT`(기본 8080). 200 → exit 0, 그 외(503·연결 거부·무응답) → exit 1. 이미지 `HEALTHCHECK CMD ["healthcheck.sh"]`

- [ ] **Step 1: 실패하는 테스트 작성** — `DockerEntrypointTest` 와 같은 방식(`@DisabledOnOs(WINDOWS)`, `Path.of("healthcheck.sh")`, `ProcessBuilder("bash", script, args...)`, 환경 `SERVER_PORT`). 서버는 `com.sun.net.httpserver.HttpServer`(포트 0) 와 `ServerSocket`.

```java
@Test void ready_exitsZero()                         // 서버 /actuator/health/readiness → 200 : exit 0
@Test void notReady503_exitsNonZero()                // 503 : exit != 0
@Test void connectionRefused_exitsNonZero()          // 열었다 닫은 빈 포트 : exit != 0
@Test void noResponse_exitsNonZeroWithinTimeout()    // ServerSocket accept 후 무응답 : exit != 0, 소요 < 5초
@Test void customPath_isRequested()                  // 인자 /actuator/health/liveness → 서버가 받은 경로가 그 값, exit 0
```

- [ ] **Step 2: 실패 확인**
Run: `cd backend && ./gradlew test -PexcludeIntegration --tests '*HealthcheckScriptTest'`
Expected: 5개 FAIL (스크립트 없음)

- [ ] **Step 3: `backend/healthcheck.sh` 구현** — `#!/usr/bin/env bash`, `exec 3<>/dev/tcp/127.0.0.1/$PORT` 실패 시 exit 1, `GET <path> HTTP/1.0` + `Host: localhost` + `Connection: close` 전송, `read -r -t 2` 로 상태줄 읽기(실패 시 exit 1), 상태줄이 `HTTP/1.[01] 200 ` 로 시작하면 0. 머리말에 이유(이미지에 curl/wget 없음, 폐쇄망) 한 줄

- [ ] **Step 4: 통과 확인**
Run: 위 명령 → 5개 PASS. 이어서 `cd backend && ./gradlew build -PexcludeIntegration` → BUILD SUCCESSFUL

- [ ] **Step 5: Dockerfile** — `COPY --chmod=755 healthcheck.sh /usr/local/bin/healthcheck.sh`, `HEALTHCHECK --interval=5s --timeout=3s --start-period=60s --retries=3 CMD ["healthcheck.sh"]`. 주석: K8s 는 이 HEALTHCHECK 를 무시하고 actuator probe 사용
Run: `docker build -t fde-backend-hc-check backend && docker inspect --format '{{json .Config.Healthcheck}}' fde-backend-hc-check`
Expected: `"Test":["CMD","healthcheck.sh"]`, Interval 5s 등 값 표시. 확인 후 이미지 삭제

- [ ] **Step 6: Commit** — `Add backend container healthcheck via actuator readiness`

---

### Task 2: 프론트 헬스체크, compose 대기, make up/smoke

**Files:**
- Modify: `frontend/nginx/default.conf.template` (`/healthz`)
- Modify: `frontend/nginx/test-nginx.sh` (`/healthz` 검사)
- Modify: `frontend/Dockerfile` (`HEALTHCHECK`)
- Modify: `docker-compose.yml` (frontend `depends_on` → backend `service_healthy`, 머리말 주석)
- Modify: `Makefile` (`up` 대기·실패 안내, `smoke` 추가, `.PHONY`)
- Create: `scripts/smoke-test.sh` (실행 권한)

**Interfaces:**
- Consumes: Task 1 의 이미지 HEALTHCHECK (compose 가 backend healthy 판단에 사용)
- Produces: `GET /healthz` → 200, 본문 `ok`, access log 없음. `scripts/smoke-test.sh [base_url]` → 단계별 `PASS`/`FAIL` 출력, 전부 통과 시 exit 0, 첫 실패에서 exit 1. `make up`, `make smoke`

- [ ] **Step 1: nginx 실패 테스트** — `test-nginx.sh` 첫 블록에 `check "/healthz 는 200 ok" "ok 200" "$(curl -s -w ' %{http_code}' "http://127.0.0.1:$PORT/healthz")"`
Run: `cd frontend && ./nginx/test-nginx.sh`
Expected: 이 항목 ✗ (SPA fallback 이 HTML 을 돌려줌), FAILED

- [ ] **Step 2: `/healthz` 구현** — `location = /healthz { access_log off; default_type text/plain; return 200 'ok'; }`
Run: 위 명령 → `OK`

- [ ] **Step 3: 프론트 HEALTHCHECK, compose, Makefile**
  - `frontend/Dockerfile`: `HEALTHCHECK --interval=5s --timeout=3s --start-period=10s --retries=3 CMD wget -q -O /dev/null http://127.0.0.1/healthz || exit 1`
  - compose frontend: `depends_on: backend: condition: service_healthy`. 머리말에 `make up` 은 준비될 때까지 대기, `make smoke` 로 확인
  - `make up`: `docker compose --profile app up -d --build --wait --wait-timeout 300` 실패 시 `docker compose --profile app ps` 출력 + "로그: docker compose --profile app logs backend" 안내 후 exit 1, 성공 시 "✔ 준비 완료" + `make smoke` 안내
  - `make smoke`: `./scripts/smoke-test.sh`

- [ ] **Step 4: `scripts/smoke-test.sh` 작성** — `set -uo pipefail`, curl `--max-time 10`. base_url: 인자 > `docker compose --profile app port frontend 80` 의 포트(`http://localhost:<port>`) > `http://localhost:3000`. 계정은 `SMOKE_LOGIN_ID`/`SMOKE_PASSWORD`(기본 admin / Admin1234!). 단계:
  1. `GET /` → 200 이고 본문에 `<div id="root"`
  2. `GET /healthz` → 200
  3. `POST /api/auth/login` JSON `{"loginId":..,"password":..}` → 200, 본문에서 `"accessToken":"…"` 추출 (sed)
  4. `GET /api/notices?page=0&size=5` + `Authorization: Bearer` → 200 이고 `"success":true`
  실패 시 상태코드와 본문 앞 300자 출력

- [ ] **Step 5: 스택 없을 때 실패 확인**
Run: `docker compose --profile app ps -q | wc -l` (0 이어야 함; 아니면 `make down`) → `./scripts/smoke-test.sh; echo "exit=$?"`
Expected: 1단계 FAIL, `exit=1`

- [ ] **Step 6: 실제 기동 확인** (출력은 워크스페이스 로그 파일로)
Run: `make up; echo "exit=$?"` → `docker compose --profile app ps`
Expected: `make up` 이 backend·frontend `(healthy)` 이후 exit 0. 이어서 `make smoke` → 4단계 PASS, exit 0

- [ ] **Step 7: 실패 경로 확인**
  - `docker compose --profile app stop backend && make smoke; echo "exit=$?"` → 로그인 단계 FAIL(502 등), `exit=1`
  - `make down && SPRING_PROFILES_ACTIVE=prod make up; echo "exit=$?"` → 5분 이전에 non-zero 종료 + 로그 안내 출력. `make down`

- [ ] **Step 8: Commit** — `Wait for healthy stack in make up and add make smoke`

---

### Task 3: CI job 과 문서

**Files:**
- Modify: `.github/workflows/ci.yml` (job `stack-smoke`)
- Modify: `README.md` (빠른 시작: `make up` 이 준비될 때까지 기다림, `make smoke`)
- Modify: `docs/FDE-CHECKLIST.md` (Day 1 에 `make up && make smoke` 언급)

**Interfaces:**
- Consumes: Task 2 의 `make up`, `make smoke`

- [ ] **Step 1: CI job** — 다른 job 과 독립, `ubuntu-latest`, `actions/checkout@v7`:
  1. 템플릿일 때만 `make init GROUP=com.acme PROJECT=portal TITLE="ACME 포털"` (Global Constraints 의 파일 존재 조건)
  2. `make up`
  3. `make smoke`
  4. `if: failure()` → `docker compose --profile app logs --no-color --tail=200`
  5. `if: always()` → `docker compose --profile app down -v`

- [ ] **Step 2: 문서** — README 빠른 시작과 39행 근처 "전체 스택을 컨테이너로", FDE-CHECKLIST Day 1

- [ ] **Step 3: CI 단계를 로컬 사본에서 재현** — 스크래치 디렉터리에 `git ls-files -co --exclude-standard` 사본 → `git init` + 커밋 → job 의 1~3단계 → `docker compose --profile app down -v`
Expected: init 성공, `make up` exit 0 (compose 이름 `portal`), `make smoke` 4단계 PASS. 이어서 같은 사본(초기화·커밋 후)에서 1단계 조건이 init 을 건너뛰는지 확인
Run 추가: `ruby -e 'require "yaml"; YAML.load_file(".github/workflows/ci.yml")'`, `git diff --check` → 출력 없음

- [ ] **Step 4: Commit** — `Run full-stack smoke test in CI and document make smoke`
