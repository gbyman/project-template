# 배포 가이드 (docker compose)

VM 한 대에 `docker compose` 로 배포하는 경로. 로컬 개발용 `docker-compose.yml` 과 별개로 `docker-compose.prod.yml` 을 쓴다.
K8s 로 배포한다면 같은 환경변수·헬스체크를 옮기면 된다 ([K8s 로 옮길 때](#k8s-로-옮길-때)).

## 요구 사항
- Docker Engine + **Docker Compose v2.20 이상** (`depends_on.required`, `up --wait-timeout` 사용)
- 사용자는 HTTPS 로 접속하는 것이 기본. TLS 는 앞단 LB/리버스 프록시(또는 고객 인프라)가 종단한다
- 폐쇄망이면 [AIRGAP.md](AIRGAP.md) 대로 이미지·의존성 준비

## 구성

```
[Browser] ──HTTPS──▶ [LB / 사내 프록시 (TLS 종단)] ──HTTP──▶ [frontend: nginx :80]  ← 공개 포트는 이것 하나
                                                               └─ /api/** → [backend :8080] ─▶ [DB]
                                                                  (내부 네트워크, 공개 안 함)   (외부 DB 또는 COMPOSE_PROFILES=db)
```

## 빠른 배포

```bash
cp .env.prod.example .env.prod
./scripts/gen-secrets.sh            # JWT_SECRET / AES_KEY 를 .env.prod 에 붙여넣기 (AES_KEY 는 별도 백업)
vi .env.prod                        # 필수값 채우기 (아래 표). 같은 VM 에 DB 도 띄우면 COMPOSE_PROFILES=db
make prod-config                    # 빠진 필수값이 있으면 여기서 실패 (비밀값은 출력하지 않음)
make prod-up                        # 빌드 + 기동, 모두 healthy 가 될 때까지 대기 (최대 5분)
```

- 업데이트: 새 코드를 받은 뒤 `make prod-up` 을 다시 실행 (이미지 재빌드 후 바뀐 컨테이너만 교체, 볼륨 유지)
- 사내 registry 이미지로 배포/업데이트: `.env.prod` 에 `BACKEND_IMAGE`/`FRONTEND_IMAGE` 지정 →
  `docker compose -f docker-compose.prod.yml --env-file .env.prod pull` → `make prod-up PROD_BUILD=` (VM 에서 빌드하지 않음)
- 중지: `make prod-down` (데이터 볼륨은 남는다). 내장 DB 여부는 `.env.prod` 의 `COMPOSE_PROFILES` 를 따르므로 따로 지정하지 않는다
- 로그: `docker compose -f docker-compose.prod.yml --env-file .env.prod logs backend` (`--env-file` 이 없으면 필수 변수 오류)
- `docker compose ... config` 를 직접 실행하면 비밀값이 그대로 출력된다. 확인은 `make prod-config` 로

## 환경변수

**필수** — 비어 있으면 compose 가 컨테이너를 만들기 전에 실패한다.

| 변수 | 설명 |
|---|---|
| `DB_URL` | JDBC URL. 내장 DB 면 `jdbc:postgresql://postgres:5432/app` |
| `DB_USERNAME` / `DB_PASSWORD` | DB 계정 (내장 DB 면 이 값으로 생성됨) |
| `JWT_SECRET` | 토큰 서명 키 (`./scripts/gen-secrets.sh`) |
| `AES_KEY` | 개인정보 컬럼 암호화 키. **잃어버리면 복호화 불가** → 고객사 Secret 저장소에 백업 |
| `JWT_COOKIE_SECURE` | `true`(HTTPS) / `false`(HTTP). 기본값 없음 — 아래 쿠키 정책 참고 |

**선택** — `.env.prod.example` 에 기본값과 함께 있다.

| 변수 | 기본값 | 설명 |
|---|---|---|
| `FRONTEND_BIND` / `FRONTEND_PORT` | `0.0.0.0` / `80` | 공개 주소·포트. 앞단 프록시가 같은 VM 이면 `127.0.0.1` |
| `SWAGGER_ENABLED` | `false` | API 문서. 운영은 끄는 것이 기본 |
| `TRUSTED_PROXIES` | (없음) | 앞단 LB/프록시 대역. 지정해야 요청 제한이 실제 사용자 IP 기준 |
| `RATE_LIMIT_LOGIN` / `RATE_LIMIT_API` | `10r/m` / `30r/s` | nginx IP 당 요청 제한 |
| `LOGIN_MAX_FAILURES` / `LOGIN_LOCK_DURATION` | `5` / `15m` | 계정 잠금 |
| `CORS_ALLOWED_ORIGINS` | (없음) | 다른 도메인에서 API 를 부를 때만 |
| `COMPOSE_PROFILES` | (없음) | `db` 면 같은 VM 에 postgres 도 띄운다 (`DB_URL=jdbc:postgresql://postgres:5432/<DB_NAME>`) |
| `DB_NAME` | `app` | 내장 DB 이름 (바꾸면 `DB_URL` 도 같이) |
| `APP_TITLE` | 프로젝트 이름 | 화면 타이틀 |
| `BACKEND_IMAGE` / `FRONTEND_IMAGE` | `fde-template-prod-*:latest` (VM 에서 빌드) | 사내 registry 이미지. 로컬 개발 스택의 이미지 이름과 겹치지 않게 기본값을 분리했다 |

값에 `$` 가 들어가면 작은따옴표로 감싼다(`DB_PASSWORD='ab$cd'`). 셸에 같은 이름의 환경변수가 export 돼 있으면 `.env.prod` 보다 우선한다.

## 정책

**쿠키 Secure (`JWT_COOKIE_SECURE`)** — refresh token 쿠키에 Secure 를 붙일지.
- 사용자가 **HTTPS** 로 접속(앞단에서 TLS 종단 포함) → `true`
- **HTTP** 사내망 → `false`. `true` 로 두면 브라우저가 쿠키를 보내지 않아, 로그인은 되지만 access token 만료(30분) 후 재발급이 실패해 다시 로그인해야 한다
- 일부러 기본값을 두지 않았다: 배포하는 사람이 접속 방식을 확인하고 정하게 하려는 것

**Swagger** — `SWAGGER_ENABLED=false` 가 기본. 켜면 `/swagger-ui.html`, `/v3/api-docs` 가 인증 없이 열린다 (prod 에서는 nginx 가 `/api/` 만 프록시하므로 backend 에 직접 접근할 수 있는 곳에서만 보인다).

**포트** — 공개는 frontend(nginx) 하나. backend·DB 는 compose 내부 네트워크에서만 접근한다.
로컬 개발용 `docker-compose.yml` 은 반대로 DB·백엔드도 열지만 기본 `127.0.0.1` 에만 연다 (`.env` 의 `BIND_ADDRESS`).

**로그** — 컨테이너 stdout(JSON, prod 프로필)을 docker json-file 로 남기고 서비스마다 10MB × 5 개로 회전한다.
`docker compose -f docker-compose.prod.yml --env-file .env.prod logs backend`. 고객 수집기로 보낼 때는 logging driver 를 바꾼다.

## DB

- **외부 DB (권장)**: 고객 DB 에 스키마/계정을 만든 뒤 `DB_URL` 등을 지정. Flyway 가 기동 시 스키마를 만든다
- **내장 DB** (`.env.prod` 의 `COMPOSE_PROFILES=db`): PoC·소규모용. 데이터는 `pgdata` 볼륨. 포트는 공개하지 않는다
- 운영에는 local 시드(로컬 계정·데이터)가 들어가지 않는다

## 백업 대상
- `AES_KEY` (잃으면 암호화된 개인정보 복구 불가), `JWT_SECRET`
- DB (내장이면 `pgdata` 볼륨 → `pg_dump` 권장)
- 첨부파일 볼륨 `backend-files`

## 최초 관리자 계정
운영(prod)에는 시드 계정이 없고, 아직 관리자 생성 도구도 없다 (후속 과제). 그동안은 DB 에 직접 넣는다.
비밀번호는 bcrypt 해시(`{bcrypt}` 접두사)로 저장한다. 해시에는 `$` 가 들어 있으므로 **붙여넣지 말고 변수로** 넘긴다
(큰따옴표 안에 붙여넣으면 셸이 `$2y`, `$10` 을 변수로 풀어 깨진 해시가 저장되고 로그인이 실패한다).

```bash
# bcrypt 해시 만들기 (httpd 이미지의 htpasswd. 폐쇄망이면 AIRGAP.md 대로 이미지를 반입하거나 apache2-utils 의 htpasswd 사용)
HASH=$(docker run --rm httpd:2.4-alpine htpasswd -bnBC 10 "" '새비밀번호' | tr -d ':\n')
# 내장 DB 예시 (<DB_USERNAME>, <DB_NAME> 은 .env.prod 의 값. 외부 DB 면 그 DB 에서 같은 SQL 실행)
docker compose -f docker-compose.prod.yml --env-file .env.prod exec -T postgres \
  psql -U <DB_USERNAME> -d <DB_NAME> -c "INSERT INTO users (login_id, password, name, role) VALUES ('admin', '{bcrypt}$HASH', '관리자', 'ADMIN');"
```
(`scripts/test-prod-compose.sh` 가 같은 명령으로 등록한 계정의 로그인을 확인한다)

## K8s 로 옮길 때
- 환경변수 이름은 그대로: 필수값은 Secret, 나머지는 ConfigMap
- backend `livenessProbe: /actuator/health/liveness`, `readinessProbe: /actuator/health/readiness` (이미지의 Docker HEALTHCHECK 는 K8s 가 무시)
- frontend 는 `/healthz` 로 probe, Ingress 가 TLS 종단 → `JWT_COOKIE_SECURE=true`
- 첨부파일 `/app/data` 는 PV(또는 Blob/S3 구현으로 교체), 로그는 stdout 수집

## 확인
- `./scripts/test-compose-config.sh` — 필수 변수·포트·Swagger 설정 검사 (컨테이너 없이)
- `./scripts/test-prod-compose.sh` — `make prod-up/prod-down` 으로 실제 기동해 확인 (CI `prod-compose`):
  외부 DB 연결 실패 시 안내한 로그 명령, nginx 경유 응답, Swagger 꺼짐, 포트 비공개, 최초 관리자 등록, 재빌드 없는 갱신, prod-down 이 내장 DB 까지 정리
