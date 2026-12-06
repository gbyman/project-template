# 로컬 · 배포 설정 정리 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 로컬 compose 는 기본으로 `127.0.0.1` 에만 포트를 열고, VM 배포용 `docker-compose.prod.yml` 이 운영 정책(Swagger off, DB·백엔드 비공개, 필수 변수·쿠키 Secure 명시)을 강제하며, 이를 CI 가 실제 기동으로 검증한다.

**Architecture:** 설정 수준 검사(`docker compose config` 결과)는 `scripts/test-compose-config.sh` 가 컨테이너 없이 빠르게, 실제 기동 검사는 `scripts/test-prod-compose.sh` 가 별도 compose 프로젝트 이름으로 띄워서 한다. 배포 compose 는 로컬 compose 와 독립 파일이고, DB 는 외부가 기본이며 `db` profile 로만 내장 postgres 를 띄운다.

**Tech Stack:** Docker Compose v2 (`${VAR:?}`, `profiles`, `depends_on.required`), bash, GitHub Actions

**Spec:** `docs/superpowers/specs/2026-12-03-deploy-config-design.md`

## Global Constraints

- 로컬 compose 공개 포트: `"${BIND_ADDRESS:-127.0.0.1}:<port>:<target>"` (postgres, backend, frontend 모두)
- 배포 compose 필수 변수(`${VAR:?…}`): `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, `AES_KEY`, `JWT_COOKIE_SECURE` — 기본값 금지
- 배포 compose: `SPRING_PROFILES_ACTIVE: prod` 고정, `SWAGGER_ENABLED: ${SWAGGER_ENABLED:-false}`, backend·postgres 에 `ports` 없음, compose 이름 `project-template-prod`
- 배포 compose 에 샘플 키·기본 비밀번호 금지. `.env.prod` 는 git 에 커밋하지 않는다(`.gitignore`)
- 로컬 흐름 유지: `make up` / `make smoke` / `make be` / `stack-smoke` CI 그대로 통과
- 테스트는 사용자의 `.env`·실행 중인 스택에 영향받지 않게: config 검사는 `--env-file <임시 파일>`, 기동 검사는 고유 프로젝트 이름(`-p`) + 고유 포트, 끝나면 `down -v`
- 셸 스크립트는 macOS 기본 bash 3.2 호환, jq 없이 (grep/sed)
- 커밋은 로컬 feature 브랜치(`feature/deploy-config`)에 task 별로. push/merge 는 사용자 요청 시

## Review Focus

- 외부 DB 로 배포(`db` profile 없이)할 때 backend 의 postgres 의존이 compose 오류를 내지 않아야 한다 → Task 2 config 테스트 `prod config works without the db profile` (`depends_on.required: false`)
- 같은 VM 에서 로컬 스택과 배포 스택이 이름·볼륨으로 충돌하지 않아야 한다 → Task 2 config 테스트가 `name: project-template-prod` 확인
- 개발자 PC 의 `.env` 에 `BIND_ADDRESS=0.0.0.0` 등이 있어도 테스트 결과가 달라지지 않아야 한다 → Task 1/2 테스트가 임시 env 파일만 사용
- 필수 변수 중 **하나만** 빠진 경우에도 그 변수 이름으로 실패해야 한다 → Task 2 테스트가 변수마다 하나씩 빼고 확인
- `make init` 이 새 파일(`docker-compose.prod.yml`, `.env.prod.example`, `DEPLOY.md`)의 옛 이름도 치환하고 실행 후 검사를 통과해야 한다 → Task 3 에서 `scripts/test-init-project.sh` 실행

---

### Task 1: 로컬 compose 포트 바인딩과 Swagger 기본값

**Files:**
- Create: `scripts/test-compose-config.sh` (실행 권한)
- Modify: `docker-compose.yml` (포트 3곳, `SWAGGER_ENABLED`)
- Modify: `.env.example` (`BIND_ADDRESS` 설명)

**Interfaces:**
- Produces: `scripts/test-compose-config.sh` — `PASS`/`FAIL` 한 줄씩, 끝에 `passed: N, failed: M`, 실패 있으면 exit 1. 헬퍼 `local_config [VAR=값...]` (임시 env 파일로 `docker compose --env-file <tmp> --profile app config` 출력). Task 2 가 같은 파일에 prod 검사를 추가한다

- [ ] **Step 1: 실패하는 테스트 작성** — 로컬 검사 3개:
  - `local ports bind to 127.0.0.1 by default`: 출력의 `published:` 줄 수(3) == `host_ip: 127.0.0.1` 줄 수
  - `BIND_ADDRESS opens local ports`: `BIND_ADDRESS=0.0.0.0` 이면 `host_ip: 0.0.0.0` 3개
  - `swagger is off by default under the prod profile`: backend environment 에 `SWAGGER_ENABLED: "false"`

- [ ] **Step 2: 실패 확인**
Run: `./scripts/test-compose-config.sh`
Expected: 3개 FAIL (현재 host_ip 없음, `SWAGGER_ENABLED: "true"`)

- [ ] **Step 3: 구현** — compose 포트 3곳에 `${BIND_ADDRESS:-127.0.0.1}:` 접두, `SWAGGER_ENABLED: ${SWAGGER_ENABLED:-false}` (주석: local 프로필은 항상 켜짐, prod 로 바꿔 시험할 때 운영과 같은 기본값). `.env.example` 에 `BIND_ADDRESS=127.0.0.1` + "같은 네트워크의 다른 PC 에서 접속하려면 0.0.0.0 (DB 도 열림 주의)"

- [ ] **Step 4: 통과 확인**
Run: `./scripts/test-compose-config.sh` → 3 PASS. 이어서 `make up && make smoke && make down` → 모두 성공 (127.0.0.1 바인딩에서 localhost 접속)

- [ ] **Step 5: Commit** — `Bind local compose ports to 127.0.0.1 by default`

---

### Task 2: 배포 compose 와 make 명령

**Files:**
- Create: `docker-compose.prod.yml`
- Create: `.env.prod.example`
- Modify: `.gitignore` (`.env.prod`)
- Modify: `Makefile` (`prod-config`, `prod-up`, `prod-down`, `.PHONY`)
- Modify: `scripts/test-compose-config.sh` (prod 검사)

**Interfaces:**
- Consumes: Task 1 의 `test-compose-config.sh` 구조
- Produces: `docker-compose.prod.yml` (서비스 `backend`, `frontend`, `postgres`[profile `db`]). 헬퍼 `prod_config <env 파일> [compose 옵션...]`. Make: `prod-config` / `prod-up` / `prod-down` 은 `docker compose -f docker-compose.prod.yml --env-file $(PROD_ENV)` (기본 `PROD_ENV=.env.prod`), `PROD_PROFILES` 로 `--profile db` 전달 가능

- [ ] **Step 1: 실패하는 테스트 작성** — 유효한 테스트 env(필수 6개 + `DB_URL=jdbc:postgresql://postgres:5432/app`) 기준:
  - `prod config is valid with all required variables` (exit 0, `name: project-template-prod`)
  - `prod config fails without <VAR>`: 필수 6개 각각 하나씩 뺀 env → exit != 0, 출력에 그 변수 이름
  - `.env.prod.example as-is is rejected` (빈 필수값)
  - `prod backend and postgres publish no ports` (`--profile db` 출력에서 published 는 frontend 1개뿐)
  - `prod runs the prod profile with swagger off` (`SPRING_PROFILES_ACTIVE: prod`, `SWAGGER_ENABLED: "false"`)
  - `prod config works without the db profile` (프로필 없이 exit 0, postgres 서비스 없음)

- [ ] **Step 2: 실패 확인**
Run: `./scripts/test-compose-config.sh` → prod 검사 FAIL (파일 없음), 로컬 3개 PASS

- [ ] **Step 3: 구현**
  - `docker-compose.prod.yml`: 머리말(용도, `make prod-up`, 문서 링크). backend: build `./backend` + `image: ${BACKEND_IMAGE:-project-template-backend:latest}`, 필수 변수 `${VAR:?.env.prod 에 VAR 를 지정하세요 (docs/DEPLOY.md)}`, `LOGIN_*`·`CORS_ALLOWED_ORIGINS` 선택 전달, volumes `backend-files`/`backend-logs`, `depends_on: postgres: {condition: service_healthy, required: false}`, `restart: unless-stopped`. frontend: build `./frontend` + `image: ${FRONTEND_IMAGE:-project-template-frontend:latest}`, `${FRONTEND_BIND:-0.0.0.0}:${FRONTEND_PORT:-80}:80`, `APP_TITLE`·`RATE_LIMIT_*`·`TRUSTED_PROXIES` 전달, backend `service_healthy`. postgres: `profiles: ["db"]`, `POSTGRES_DB: ${DB_NAME:-app}`, 사용자·비밀번호는 필수 변수 재사용, `pgdata` volume, healthcheck(로컬과 동일). 모든 서비스 `logging: {driver: json-file, options: {max-size: 10m, max-file: "5"}}`
  - `.env.prod.example`: 필수(빈 값)/선택(기본값) 구분, `./scripts/gen-secrets.sh` 안내, 쿠키 Secure 선택 기준(HTTPS → true, HTTP 사내망 → false: Secure 쿠키는 HTTP 로 전송되지 않아 30분 뒤 재로그인), 내장 DB 쓸 때 `DB_URL=jdbc:postgresql://postgres:5432/app` + `PROD_PROFILES=--profile db`
  - `.gitignore`: `.env.prod`
  - Makefile: `prod-config` (설정 출력), `prod-up` (`up -d --build --wait --wait-timeout 300`, 실패 시 `ps -a` + 로그 안내, `.env.prod` 없으면 "cp .env.prod.example .env.prod" 안내 후 실패), `prod-down`

- [ ] **Step 4: 통과 확인**
Run: `./scripts/test-compose-config.sh` → 전부 PASS

- [ ] **Step 5: Commit** — `Add docker-compose.prod.yml for VM deployments`

---

### Task 3: 배포 스택 기동 테스트, CI, 문서

**Files:**
- Create: `scripts/test-prod-compose.sh` (실행 권한)
- Create: `docs/DEPLOY.md`
- Modify: `.github/workflows/ci.yml` (job `prod-compose`)
- Modify: `README.md` (문서 목록·빠른 시작에서 배포 안내), `docs/FDE-CHECKLIST.md` (Week 1 배포 항목), `backend/src/main/resources/application-prod.yml` (머리말: 필수 목록 정정 — CORS 는 선택, DEPLOY.md 링크), `docs/ARCHITECTURE.md` (배포 절에서 DEPLOY.md 링크)

**Interfaces:**
- Consumes: Task 2 의 `docker-compose.prod.yml`, `prod-*` make 명령의 변수 이름
- Produces: `scripts/test-prod-compose.sh` — 프로젝트 이름 `fde-prod-test-$$`, frontend `127.0.0.1:18080`, `--profile db`, 키는 `scripts/gen-secrets.sh` 로 생성, `JWT_COOKIE_SECURE=false`. `PASS`/`FAIL`, 실패 시 exit 1, `trap` 으로 항상 `down -v`

- [ ] **Step 1: 기동 테스트 작성** — 검사:
  - `prod stack becomes healthy` (`up -d --build --wait --wait-timeout 300` exit 0)
  - `page and healthz through nginx` (`/` 200 + `<div id="root"`, `/healthz` 200)
  - `wrong login reaches the backend` (`POST /api/auth/login` 없는 계정 → 401, 본문 `"code":"A003"`)
  - `swagger is disabled` (`exec -T backend healthcheck.sh /v3/api-docs` exit != 0)
  - `backend and db ports are not published` (`port backend 8080`, `port postgres 5432` 결과 없음)
  실패 시 `logs --tail=100` 출력

- [ ] **Step 2: 실패를 보여 테스트가 살아 있음을 확인** — 임시로 `SWAGGER_ENABLED=true` 를 env 에 넣고 실행 → `swagger is disabled` FAIL 확인 후 원복 (테스트 파일에는 남기지 않음)
Run: `./scripts/test-prod-compose.sh` (원복 후) → 전부 PASS, 끝나고 `docker compose -p` 잔여 컨테이너·볼륨 없음

- [ ] **Step 3: CI job `prod-compose`** — 독립, `ubuntu-latest`, `timeout-minutes: 30`, checkout → `./scripts/test-compose-config.sh` → `./scripts/test-prod-compose.sh`

- [ ] **Step 4: 문서** — `docs/DEPLOY.md`: 요구 사항(Docker Compose v2.20 이상 — `depends_on.required`, `--wait-timeout`), 구성도(앞단 TLS → frontend nginx → backend → DB), 빠른 배포(`cp .env.prod.example .env.prod` → 값 채우기 → `make prod-up`), 필수/선택 변수 표, 쿠키 Secure·Swagger·포트 정책, 내장/외부 DB, 업데이트(`make prod-up` 재실행)·백업(`AES_KEY`, `pgdata`, `backend-files`), 최초 관리자(현재 운영용 생성 도구 없음 → DB 에 직접 등록 필요, 후속 과제), K8s 로 옮길 때(같은 변수명 → Secret/ConfigMap, probe 경로, HEALTHCHECK 무시). 나머지 문서는 링크·정정만

- [ ] **Step 5: 전체 확인**
Run: `./scripts/test-compose-config.sh`, `./scripts/test-init-project.sh` (24+ PASS, 새 파일 옛 이름 치환 포함), `make up && make smoke && make down`, `ruby -e 'require "yaml"; YAML.load_file(".github/workflows/ci.yml")'`, `git diff --check`
Expected: 모두 통과

- [ ] **Step 6: Commit** — `Test the prod compose stack in CI and add DEPLOY.md`
