# 배포 가이드 (docker compose)

VM 한 대에 `docker compose` 로 배포하는 경로. 로컬 개발용 `docker-compose.yml` 과 별개로 `docker-compose.prod.yml` 을 쓴다.
K8s 로 배포한다면 같은 환경변수·헬스체크를 옮기면 된다 ([K8s 로 옮길 때](#k8s-로-옮길-때)).

## 요구 사항
- Docker Engine + **Docker Compose v2.20 이상** (`depends_on.required`, `up --wait-timeout` 사용)
- `make prod-config` 및 백업·복원 점검에는 Python 3이 필요하다.
- 사용자는 HTTPS 로 접속하는 것이 기본. TLS 는 앞단 LB/리버스 프록시(또는 고객 인프라)가 종단한다
- TLS 를 종단하는 앞단은 브라우저의 `Host`(비표준 포트 포함)를 유지하고 `X-Forwarded-Proto` 를 실제 외부 스킴으로 덮어쓴다. nginx 에 연결하는 앞단의 IP/CIDR 은 `TRUSTED_PROXIES` 에 지정한다
- backend(:8080)는 외부에 열지 않는다. backend 는 `X-Forwarded-For` 를 그대로 믿고(`server.request.header.forwarded.strategy: framework`) 그 값을 감사 기록의 접속 IP 로 남긴다 - 동봉한 nginx 는 이 헤더를 실제 사용자 IP 로 덮어쓴다. nginx 를 거치지 않는 경로(다른 ingress 등)를 만들면 그 앞단도 `X-Forwarded-For` 를 덧붙이지 말고 덮어써야 한다
- 폐쇄망이면 [AIRGAP.md](AIRGAP.md) 대로 이미지·의존성 준비

## 구성

```
[Browser] ──HTTPS──▶ [LB / 사내 프록시 (TLS 종단)] ──HTTP──▶ [frontend: nginx :8080 (non-root)]  ← 공개 포트는 호스트 FRONTEND_PORT 하나
                                                               └─ /api/** → [backend :8080] ─▶ [DB]
                                                                  (내부 네트워크, 공개 안 함)   (외부 DB 또는 COMPOSE_PROFILES=db)
```

## 빠른 배포

```bash
cp .env.prod.example .env.prod
./scripts/gen-secrets.sh            # JWT_SECRET / AES_KEY 를 .env.prod 에 붙여넣기 (AES_KEY 는 별도 백업)
vi .env.prod                        # 필수값 채우기 (아래 표). 같은 VM 에 DB 도 띄우면 COMPOSE_PROFILES=db
make prod-config                    # 필수값과 DB_VENDOR·DB_URL·COMPOSE_PROFILES 조합 확인
make prod-up                        # 빌드 + 기동, 모두 healthy 가 될 때까지 대기 (최대 5분)
```

- 업데이트: 새 코드를 받은 뒤 `make prod-up` 을 다시 실행 (이미지 재빌드 후 바뀐 컨테이너만 교체, 볼륨 유지)
- 사내 registry 이미지로 배포/업데이트: `.env.prod` 에 `BACKEND_IMAGE`/`FRONTEND_IMAGE` 지정 →
  `docker compose -f docker-compose.prod.yml --env-file .env.prod pull` → `make prod-up PROD_BUILD=` (VM 에서 빌드하지 않음)
- 중지: `make prod-down` (데이터 볼륨은 남는다). 내장 DB 여부는 `.env.prod` 의 `COMPOSE_PROFILES` 를 따르므로 따로 지정하지 않는다
- 로그: `docker compose -f docker-compose.prod.yml --env-file .env.prod logs backend` (`--env-file` 이 없으면 필수 변수 오류)
- `docker compose ... config` 를 직접 실행하면 비밀값이 그대로 출력된다. 확인은 `make prod-config` 로
- `make prod-config`는 Compose가 실제로 적용하는 값을 검사한다. 내장 DB를 선택하면 JDBC URL의 서비스 주소·포트·DB 이름을 내장 DB와 맞춘다. 외부 DB를 사용하면 내장 DB 프로필을 비워 두고 외부 호스트 주소를 지정한다. 호스트명 `postgres`와 `mysql`은 내장 서비스에서 사용한다. [DB별 설정](DATABASES.md)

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
| `TRUSTED_PROXIES` | (없음) | 앞단 LB/프록시 IP/CIDR. 해당 송신자의 외부 스킴과 실제 사용자 IP를 사용 |
| `HSTS_MAX_AGE` | `0` | HTTPS 운영 시 `31536000`(1년) 권장. HTTP 사내망이면 `0` |
| `RATE_LIMIT_LOGIN` / `RATE_LIMIT_API` | `10r/m` / `30r/s` | nginx IP 당 요청 제한 |
| `LOGIN_MAX_FAILURES` / `LOGIN_LOCK_DURATION` | `5` / `15m` | 계정 잠금 |
| `JWT_REFRESH_REUSE_GRACE` | `10s` | 회전된 refresh token 을 동시 요청(여러 탭 등)이 다시 써도 허용하는 시간. 지나면 재사용으로 보고 거부 |
| `API_BASE_URL` | (없음) | 브라우저가 별도 출처의 API 를 호출할 때 사용하는 주소. 예 `https://api.example.com` (`/api` 는 호출 경로에 포함됨) |
| `CORS_ALLOWED_ORIGINS` | (없음) | 별도 출처에서 API 를 호출할 때 허용할 프런트 주소. 예 `https://portal.example.com` |
| `COMPOSE_PROFILES` | (없음) | `db`는 PostgreSQL, `mysql`은 MySQL 내장 서비스를 기동한다. [DB별 설정](DATABASES.md) |
| `DB_VENDOR` | `postgresql` | MySQL은 `mysql`, 외부 Oracle은 `oracle`을 지정한다. [DB별 설정](DATABASES.md) |
| `DB_NAME` | `app` | 내장 DB 이름 (바꾸면 `DB_URL` 도 같이) |
| `APP_TITLE` | 프로젝트 이름 | 화면 타이틀 |
| `BACKEND_IMAGE` / `FRONTEND_IMAGE` | `project-template-prod-*:latest` (VM 에서 빌드) | 사내 registry 이미지. 로컬 개발 스택의 이미지 이름과 겹치지 않게 기본값을 분리했다 |

값에 `$` 가 들어가면 작은따옴표로 감싼다(`DB_PASSWORD='ab$cd'`). 셸에 같은 이름의 환경변수가 export 돼 있으면 `.env.prod` 보다 우선한다.

## 정책

**쿠키 Secure (`JWT_COOKIE_SECURE`)** — refresh token 쿠키에 Secure 를 붙일지.
- 사용자가 **HTTPS** 로 접속(앞단에서 TLS 종단 포함) → `true`
- **HTTP** 사내망 → `false`. `true` 로 두면 브라우저가 쿠키를 보내지 않아, 로그인은 되지만 access token 만료(30분) 후 재발급이 실패해 다시 로그인해야 한다
- 일부러 기본값을 두지 않았다: 배포하는 사람이 접속 방식을 확인하고 정하게 하려는 것
- 프런트와 API 를 서로 다른 출처에서 제공할 때는 앞단 프록시가 API 호스트를 라우팅하도록 설정한다. `SameSite=Strict` 갱신 쿠키를 쓰려면 같은 사이트에 배치한다. 예를 들어 `https://portal.example.com` 과 `https://api.example.com` 을 사용한다.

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
- `AES_KEY` (잃으면 암호화된 개인정보 복구 불가, 감사 로그 무결성 확인에도 필요 — 교체했으면 옛 키도), `JWT_SECRET`
- DB (내장이면 `pgdata` 볼륨 → `pg_dump` 권장)
- 첨부파일 볼륨 `backend-files`

### 내장 PostgreSQL과 첨부파일 볼륨 복원 점검

Docker Compose와 Python 3이 필요하다. [DB별 설정](DATABASES.md)에 따라 `COMPOSE_PROFILES=db` 또는 `mysql`을 쓰고, 앱과 첨부파일 저장소에 쓰는 모든 작업을 백업 시간 동안 중지한다. 아래 명령은 DB를 켜 둔 상태에서 실행한다. 별도 작업자나 배치가 DB를 직접 사용하면 함께 멈춘다.

```bash
docker compose -f docker-compose.prod.yml --env-file .env.prod stop frontend backend
make prod-backup BACKUP_DIR=/mnt/backup/app-2026-12-12
make prod-up PROD_BUILD=
make prod-restore-check BACKUP_DIR=/mnt/backup/app-2026-12-12
```

- `BACKUP_DIR`에는 기존에 없는 디렉터리 경로를 지정한다. 백업에는 선택한 DB의 덤프, 첨부파일 아카이브, 두 파일의 SHA-256을 담은 `manifest.json`이 들어간다. 백업 파일에는 운영 데이터가 들어가므로 접근을 제한하고 DB와 다른 매체에 보관한다. `AES_KEY`는 백업 시점의 값으로 Secret 저장소에 별도 보관한다.
- 복원 점검은 임시 Compose 프로젝트의 같은 엔진의 새 DB와 새 첨부파일 볼륨을 사용한다. 앱의 웹 서버와 스케줄러 없이 복원한 파일의 SHA-256, DB가 참조하는 첨부파일, 감사 로그 HMAC 체인 전체(동일 `AES_KEY` 검증 포함)를 확인한다. 점검이 끝나면 임시 프로젝트와 볼륨을 정리한다.
- 필요하면 `PROD_ENV=/경로/백업시점.env`로 백업 당시 `AES_KEY`와 백엔드 이미지 설정을 지정한다. 점검은 `verify-backup` 명령이 포함된 로컬 백엔드 이미지로 실행하며, 복원 DB 스키마와 호환되는 버전을 사용한다. 결과에 감사 로그 검증 건수가 0이면 해당 데이터로 키를 확인할 수 없다. 여러 키를 사용한 기간이나 보관 기간 만료로 앞부분을 삭제한 감사 체인은 아래 감사 로그 절차에 따라 구간별로 점검한다.
- 외부 관리형 DB와 외부 파일 저장소는 고객사 백업 도구로 같은 복구 시점에 복원한다. 격리된 스택의 설정이 복원한 DB·저장소만 가리키게 한 뒤 `docker compose -f docker-compose.prod.yml --env-file 복원점검.env run --rm -T --no-deps backend verify-backup`으로 앱이 데이터를 읽는지 확인한다.

## 감사 로그 (개인정보 접속기록)

`audit_log` 테이블에 로그인·개인정보 조회/다운로드·관리자 변경 등을 남긴다 (규칙은 docs/CONVENTIONS.md "감사 로그").

- **보관 기간**: 최소 1년. 정보주체 5만 명 이상·고유식별정보·민감정보를 처리하면 **2년 이상** — 고객사 내부 관리계획으로 확정
  - 자동 삭제는 없다. DB 백업은 운영 DB 와 **다른 매체**에 보관한다
- **점검**: 월 1회 이상 관리자 화면 '감사 로그'에서 개인정보 다운로드(사유)·접근 거부·실패를 확인하고, 같은 기간 [무결성 확인]을 실행한다. 서버는 1~31일의 기간을 허용한다.
- **다운로드 사유**: 서버가 제어문자와 앞뒤 공백을 제거한 후, 내용이 있는 500자 이하의 사유를 요구한다.
- **위·변조 방지**: UPDATE·DELETE는 트리거가 거부한다. TRUNCATE는 PostgreSQL 트리거 또는 MySQL 외래 키 참조로 차단한다. 행마다 HMAC-SHA256 체인이 있어 DB 권한으로 트리거를 끄고
  **중간 행을 고치거나 지우면** 무결성 확인에서 그 다음 행부터 "맞지 않음"으로 드러난다
  - 한계: **가장 최근 행들을 끝에서부터 지우면** 남은 체인은 정상으로 보인다. 월간 점검 기록에 그때의 마지막 행 번호(#id)와 일시를
    DB 밖(점검 문서)에 적어 두고, 다음 점검 때 그 번호가 그대로 있는지 확인한다. 더 강하게 지키려면 외부 WORM 저장소로 내보낸다
  - 체인 키는 `AES_KEY` 에서 파생한다. **`AES_KEY` 를 바꾸면 그 이전 기록은 옛 키로만 확인된다** → 교체 시점·옛 키를 함께 보관하고, 교체 전 기간을 미리 확인해 둔다
- **보관 기간이 지난 기록 삭제** (PostgreSQL DBA 절차, 앱으로는 불가):
  ```sql
  BEGIN;
  ALTER TABLE audit_log DISABLE TRIGGER USER;
  DELETE FROM audit_log WHERE occurred_at < '2024-01-01';
  ALTER TABLE audit_log ENABLE TRIGGER USER;
  COMMIT;
  ```
  - 삭제한 날짜·범위·작업자, 삭제 후 남은 첫 행 번호(#id)를 별도 문서(변경 관리 기록)에 남긴다.
    그 첫 행은 앞 행이 없어져 무결성 확인에서 늘 "#id 부터 맞지 않음"으로 보인다 — 기록해 둔 번호와 같으면 정상 삭제다.
    그 행이 든 기간은 이 표시가 먼저 나오므로, 삭제 직후 남은 기간을 한 번 확인해 다른 이상이 없는지 점검 문서에 함께 남긴다

### 감사 로그 외부 보관

`.env.prod`에 `AUDIT_ARCHIVE_ENABLED=true`를 지정하고 `make prod-up`으로 적용한다. 기본 대상은 DB·첨부파일과 분리된 `audit-archive` 볼륨이다. 고객사 수집기가 파일을 가져갈 때는 `AUDIT_ARCHIVE_HOST_PATH`에 백엔드 컨테이너의 앱 사용자가 쓸 수 있는 호스트 절대 경로를 지정한다. 여러 인스턴스는 같은 DB와 같은 보관 경로를 사용한다.

| 설정 | 기본값 | 동작 |
|---|---|---|
| `AUDIT_ARCHIVE_ENABLED` | `false` | 활성화하면 예약·수동 내보내기 사용 |
| `AUDIT_ARCHIVE_CRON` | `0 0 * * * *` | 매시 정각(KST). `-`는 수동 실행만 사용 |
| `AUDIT_ARCHIVE_ROWS_PER_FILE` | `1000` | 파일당 최대 행 수(1~10,000) |

- 관리자 화면 **배치 관리 → 감사 로그 외부 보관** 또는 `POST /api/admin/batch/audit-archive/async`로 즉시 실행할 수 있다. 배치는 시작 시점의 마지막 ID까지 처리하고, 이후 들어온 행은 다음 실행으로 넘긴다. 성공·실패는 배치 이력 및 백엔드 로그에서 확인한다.
- `audit-<firstId>-<lastId>.jsonl`의 첫 줄은 `firstId`, `lastId`, `lastHash`를 담은 JSON이다. 이어지는 줄은 ID 순 감사 로그 행이고, `occurredAt`은 KST 기준이다. 수집기는 게시가 끝난 `*.jsonl`만 가져가고, 첫 줄은 범위 메타데이터로 처리한다.
- 가장 최근에 게시된 파일을 다음 실행의 기준으로 삼는다. 파일 본문의 첫·마지막 ID, 행 순서, 각 행의 HMAC과 연결을 확인한 뒤 마지막 행을 DB와 대조한다. 본문이 누락되거나 손상됐거나 DB의 마지막 보관 행이 삭제·변경된 경우 배치가 실패한다. 실패 시 원본 보관 파일을 복구하고 DB의 마지막 보관 행을 대조한 뒤 재실행한다. DB 보관 기간이 지난 행을 정리할 때도 이 마지막 행을 남긴다. 최초 실행 전에 이미 지운 행은 보관 대상에 포함되지 않는다.
- 로컬 디렉터리는 외부 수집기로 전달할 경로다. 완성된 파일을 원자적으로 게시하려면 파일시스템의 하드 링크가 필요하다. 수집기는 이 경로에서 복사하고 가장 최근 파일을 남겨 둔다. 외부 WORM·SIEM에 직접 쓰려면 `AuditArchiveStore`를 구현하고 `app.audit-archive.store=custom`으로 선택한다. 대상을 바꿀 때는 이미 게시된 범위와 마지막 해시도 이어받는다.
- 다음 실행의 HMAC 대조에도 마지막 보관 행을 서명한 `AES_KEY`가 필요하다. 키를 교체할 때는 이전 키로 보관할 범위와 새 키의 시작 지점을 별도로 관리한다.

## 최초 관리자 계정
운영(prod)에는 시드 계정이 없다. 배포 후 **최초 관리자 1명**을 명령으로 만들고, 나머지 사용자는 그 관리자가 화면에서 등록한다.

```bash
make prod-up                                       # 내장 DB(COMPOSE_PROFILES=db)면 DB 가 떠 있어야 한다
make prod-create-admin LOGIN_ID=admin NAME=관리자   # 비밀번호를 화면에 보이지 않게 두 번 입력
```
- 같은 backend 이미지를 웹 서버 없이 한 번 실행한다 (`docker compose run --rm backend create-admin ...`). 외부 DB 도 같은 명령
- 비밀번호는 표준입력으로만 넘긴다 (명령 인자·환경변수·셸 히스토리·로그·`docker inspect` 에 남지 않음).
  터미널이 아니면 표준입력 첫 줄을 읽는다 (자동화: `make prod-create-admin ... <<<"$PW"`)
- 비밀번호는 10자 이상, UTF-8 기준 72바이트 이하여야 한다. 영문·숫자·특수문자 중 2종류 이상을 포함하고 아이디와 달라야 한다. 공백은 문자 종류에 포함하지 않는다.
- 사용 가능한 관리자가 이미 있으면 거부한다 (두 번 실행해도 관리자가 늘지 않음)

**관리자 비밀번호를 잊었거나 잠겼을 때** (ADMIN 계정만, 일반 사용자는 관리자 화면에서 초기화)
```bash
make prod-reset-admin-password LOGIN_ID=admin      # 새 비밀번호 입력 → 잠금·사용 중지 해제, 기존 로그인 세션 폐기
```

**K8s**: 같은 이미지·인자로 일회성 Pod 를 띄우고 첫 줄에 비밀번호를 입력한다 (매니페스트는 프로젝트에 맞게)
```bash
kubectl run create-admin --rm -i --restart=Never --image=<backend 이미지> \
  --overrides='<backend Deployment 와 같은 env/envFrom (Secret · ConfigMap)>' \
  -- create-admin --login-id=admin --name=관리자
```

**이후 사용자**: 관리자가 화면 '사용자 관리'(`/admin/users`)에서 등록 → 사용자는 첫 로그인 때 비밀번호를 바꿔야 다른 화면을 쓸 수 있다.
비밀번호 초기화·사용 중지는 그 사용자의 로그인 세션(refresh token)을 끊지만, 이미 발급된 access token 은 만료(기본 30분)까지 유효하다.
(`scripts/test-prod-compose.sh` 가 이 명령들로 생성·중복 거부·복구 후 로그인을 확인한다)

## K8s 로 옮길 때
- 환경변수 이름은 그대로: 필수값은 Secret, 나머지는 ConfigMap
- backend `livenessProbe: /actuator/health/liveness`, `readinessProbe: /actuator/health/readiness` (이미지의 Docker HEALTHCHECK 는 K8s 가 무시)
- frontend 는 `/healthz` 로 probe, Ingress 가 TLS 종단 → `JWT_COOKIE_SECURE=true`
- 첨부파일 `/app/data` 는 PV(또는 Blob/S3 구현으로 교체), 로그는 stdout 수집

## 확인
- `./scripts/test-compose-config.sh` — 필수 변수·포트·Swagger 설정 검사 (컨테이너 없이)
- `./scripts/test-prod-compose.sh` — `make prod-up/prod-down` 으로 실제 기동해 확인 (CI `prod-compose`):
  외부 DB 연결 실패 시 안내한 로그 명령, nginx 경유 응답, Swagger 꺼짐, 포트 비공개, 최초 관리자 등록, 재빌드 없는 갱신, prod-down 이 내장 DB 까지 정리
- `./scripts/test-backup-restore.sh` — 임시 내장 DB와 첨부파일 볼륨을 백업하고 격리된 환경에 복원해 점검한다 (CI `prod-compose`).
